"""Simpan data sensor MQTT (berat, posisi UWB, status troli) ke MySQL.

Semua waktu memakai jam server saat pesan tiba. Jam atau uptime perangkat tidak
pernah dipakai sebagai waktu kejadian.
"""
import logging
import math
import time

from mysql.connector import Error

from cek_mysql import app_password, connect_mysql

WEIGHT_KEEP_SECONDS = 300     # berat tidak berubah: simpan paling jarang tiap 5 menit
WEIGHT_CHANGE_G = 5.0
POSITION_KEEP_SECONDS = 30    # troli diam: simpan paling jarang tiap 30 detik
POSITION_MIN_SECONDS = 1.0    # UWB mengirim 10 kali per detik
POSITION_CHANGE_M = 0.10
HEARTBEAT_SECONDS = 60        # panel admin menganggap data > 2 menit sebagai offline
RETRY_SECONDS = 15


def number(value, limit):
    """Angka berhingga dalam batas kolom, selain itu None."""
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return None
    return float(value) if math.isfinite(value) and abs(value) < limit else None


class SensorStore:
    def __init__(self, connect=None, clock=time.monotonic):
        self._connect = connect or (lambda: connect_mysql(app_password()))
        self._clock = clock
        self._db = None
        self._retry_at = 0.0
        self._last_weight = {}
        self._last_position = {}
        self._last_heartbeat = {}

    def _execute(self, sql, values):
        """Gangguan MySQL tidak boleh menghentikan jalur keranjang."""
        if self._clock() < self._retry_at:
            return False
        try:
            if self._db is None:
                self._db = self._connect()
                cursor = self._db.cursor()
                cursor.execute("SET time_zone = '+00:00'")
                cursor.close()
            cursor = self._db.cursor()
            cursor.execute(sql, values)
            cursor.close()
            self._db.commit()
            return True
        except Error as error:
            logging.warning("Data sensor gagal disimpan: MySQL %s", error.errno)
            self.close()
            self._retry_at = self._clock() + RETRY_SECONDS
            return False

    def close(self):
        if self._db is not None:
            try:
                self._db.close()
            except Error:
                pass
            self._db = None

    def weight(self, trolley_id, device_id, data):
        weight = number(data.get("weight_g"), 1e8)
        event = data["event"]
        if event in ("TELEMETRY", "STATUS", "PONG"):
            if weight is None:
                return False
            saved = self._last_weight.get(trolley_id)
            if saved and abs(saved[0] - weight) < WEIGHT_CHANGE_G \
                    and self._clock() - saved[1] < WEIGHT_KEEP_SECONDS:
                return False
        uid = data.get("uid")
        uptime = number(data.get("uptime_ms"), 1e15)
        stable = data.get("stable")
        stored = self._execute(
            "INSERT IGNORE INTO sc_weight_events(trolley_id,session_id,device_id,boot_id,seq,event,"
            "rfid_uid,weight_g,delta_g,stable,device_uptime_ms,received_at) "
            "VALUES(%s,(SELECT active_session FROM sc_trolleys WHERE id=%s),%s,%s,%s,%s,%s,%s,%s,%s,%s,UTC_TIMESTAMP(3))",
            (trolley_id, trolley_id, device_id, data["boot_id"], data["seq"], event[:40],
             uid[:50] if isinstance(uid, str) else None, weight, number(data.get("delta_g"), 1e8),
             stable if isinstance(stable, bool) else None, int(uptime) if uptime and uptime > 0 else None))
        if stored and weight is not None:
            self._last_weight[trolley_id] = (weight, self._clock())
        return stored

    def position(self, trolley_id, x, y, quality):
        now = self._clock()
        saved = self._last_position.get(trolley_id)
        if saved:
            age = now - saved[2]
            if age < POSITION_MIN_SECONDS:
                return False
            if math.hypot(x - saved[0], y - saved[1]) < POSITION_CHANGE_M and age < POSITION_KEEP_SECONDS:
                return False
        stored = self._execute(
            "INSERT INTO sc_trolley_positions(trolley_id,x_m,y_m,quality,received_at) "
            "VALUES(%s,%s,%s,%s,UTC_TIMESTAMP(3))", (trolley_id, x, y, quality))
        if stored:
            self._last_position[trolley_id] = (x, y, now)
        return stored

    def heartbeat_due(self, key):
        now = self._clock()
        last = self._last_heartbeat.get(key)
        if last is not None and now - last < HEARTBEAT_SECONDS:
            return False
        self._last_heartbeat[key] = now
        return True

    def component(self, component, trolley_id, state, detail):
        return self._execute(
            "INSERT INTO sc_component_events(component,event_type,device_id,detail,created_at) "
            "VALUES(%s,%s,%s,%s,UTC_TIMESTAMP())",
            (component, "heartbeat." + state, trolley_id, detail[:255]))
