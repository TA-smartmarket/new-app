"""Uji bridge tanpa broker, API, atau database asli."""
import json
import unittest
from unittest import mock

import rfid_bridge as bridge
import sensor_store

EVENT = "smartmarket/trolley/TROLLEY_SENSOR_01/event"


def event(seq, name="ITEM_ADDED", uid="14C03ECE", **extra):
    # Bentuk payload sama dengan sendToServer() di firmware rfid-v1.
    return json.dumps({"device_id": "TROLLEY_SENSOR_01", "boot_id": "1A2B3C4D", "seq": seq, "uptime_ms": 305307,
                       "event": name, "uid": uid, "weight_g": 215.6, "delta_g": 85.4, "match": "scan_before",
                       "stable": True, "calibrated": True, "tared": True, "hx711_online": True,
                       "simulated": False, "transport": "mqtt", **extra}).encode()


class FakeCursor:
    def __init__(self, rows):
        self.rows = rows

    def execute(self, sql, values=None):
        if values is not None:
            self.rows.append((sql, values))

    def close(self):
        pass


class FakeDb:
    def __init__(self):
        self.rows = []

    def cursor(self):
        return FakeCursor(self.rows)

    def commit(self):
        pass

    def close(self):
        pass


class BridgeTests(unittest.TestCase):
    def setUp(self):
        bridge._seen.clear()
        self.now = 1000.0
        self.db = FakeDb()
        self.store = sensor_store.SensorStore(lambda: self.db, lambda: self.now)
        patcher = mock.patch.object(bridge, "api_post", return_value=200)
        self.api = patcher.start()
        self.addCleanup(patcher.stop)

    def scans(self):
        return [c.args[1] for c in self.api.call_args_list if c.args[0] == "/device/rfid/scan"]

    def saved(self, table):
        return [values for sql, values in self.db.rows if table in sql]

    def send(self, raw, topic=EVENT, retained=False):
        bridge.dispatch(topic, raw, retained, self.store)

    def test_items_edit_cart_and_weight_is_stored(self):
        self.send(event(1))
        self.send(event(2, "ITEM_REMOVED", delta_g=-85.4, match="weight"))
        self.assertEqual([s["action"] for s in self.scans()], ["ADD", "REMOVE"])
        self.assertEqual(self.scans()[0], {"trolley_id": "TROLLEY-01", "rfid_uid": "14C03ECE", "action": "ADD"})
        rows = self.saved("sc_weight_events")
        self.assertEqual(len(rows), 2)
        self.assertIn(215.6, rows[0])
        self.assertIn(-85.4, rows[1])

    def test_duplicate_retained_and_plain_scan_do_not_edit_cart(self):
        self.send(event(1))
        self.send(event(1))
        self.send(event(5), retained=True)
        self.send(event(6, "RFID_SCAN"))
        self.assertEqual(len(self.scans()), 1)

    def test_same_seq_after_reboot_is_new(self):
        self.send(event(1))
        self.send(event(1, boot_id="0000BEEF"))
        self.assertEqual(len(self.scans()), 2)

    def test_bad_payloads_are_ignored(self):
        for raw in (b"x", b"[]", b"null", b"{}", event(-1), event(True), event("1"), event(1, boot_id="x" * 17)):
            self.send(raw)
        self.send(event(1), topic="smartmarket/trolley/TROLLEY_SENSOR_02/event")
        self.assertEqual(self.scans(), [])
        self.assertEqual(self.db.rows, [])

    def test_telemetry_is_thinned(self):
        for seq in range(20):
            self.send(event(seq, "TELEMETRY", None, weight_g=100.0 + seq % 2))
            self.now += 5
        self.assertEqual(len(self.saved("sc_weight_events")), 1)
        self.send(event(50, "TELEMETRY", None, weight_g=300.0))
        self.assertEqual(len(self.saved("sc_weight_events")), 2)

    def test_position_is_thinned_and_validated(self):
        def position(x, y=2.0, **extra):
            return json.dumps({"trolley_id": "TROLLEY_01", "timestamp_ms": 1, "position": {"x_m": x, "y_m": y},
                               "quality": 0.9, "valid": True, **extra}).encode()
        for _ in range(20):
            self.send(position(1.0), bridge.POSITION_TOPIC)
            self.now += 0.1
        self.assertEqual(len(self.saved("sc_trolley_positions")), 1)
        self.now += 1
        self.send(position(1.5), bridge.POSITION_TOPIC)
        self.assertEqual(len(self.saved("sc_trolley_positions")), 2)
        self.now += 5
        for raw in (position(3.0, valid=False), position(float("nan")), position("a"), b"[]", position(1, trolley_id=3)):
            self.send(raw, bridge.POSITION_TOPIC)
        self.assertEqual(len(self.saved("sc_trolley_positions")), 2)
        self.assertEqual(len(self.saved("sc_component_events")), 1)

    def test_mysql_failure_does_not_stop_the_cart(self):
        def broken():
            raise sensor_store.Error("down")
        self.store = sensor_store.SensorStore(broken, lambda: self.now)
        self.send(event(1))
        self.send(event(2, "ITEM_REMOVED"))
        self.assertEqual(len(self.scans()), 2)

    def test_old_scan_topic_still_works(self):
        self.send(b'{"rfid_uid":"64F140CE","action":"REMOVE"}', "smartmarket/trolley/TROLLEY_SENSOR_01/rfid")
        self.assertEqual(self.scans()[0]["action"], "REMOVE")


class RetryTests(unittest.TestCase):
    def test_api_restart_is_retried(self):
        with mock.patch.object(bridge, "api_post_once", side_effect=[ConnectionRefusedError(), 503, 200]) as once, \
                mock.patch.object(bridge.time, "sleep"):
            self.assertEqual(bridge.api_post("/x", {}), 200)
            self.assertEqual(once.call_count, 3)


if __name__ == "__main__":
    unittest.main()
