"""Forward trolley MQTT data to the Smart Trolley cart API and MySQL.

smartmarket/trolley/TROLLEY_SENSOR_01/event   sensor firmware contract (rfid-v1
    docs/mqtt.md): ITEM_ADDED / ITEM_REMOVED edit the cart, weights are stored.
smartmarket/trolley/TROLLEY_SENSOR_01/rfid    {"rfid_uid":"TAG-001","action":"ADD"}
uwb/home/navigation/position                  trolley position, stored
smart_trolley/TROLLEY_01/telemetry            trolley motor controller is alive
"""
import json
import logging
import math
import os
import secrets
import socket
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent
MQTT_CREDENTIALS = ROOT / ".mqtt_bridge_credentials"
DEVICE_TOKEN = ROOT / ".rfid_device_token"
POSITION_TOPIC = "uwb/home/navigation/position"
TOPICS = ("smartmarket/trolley/+/rfid", "smartmarket/trolley/+/scan", "smartmarket/trolley/+/status",
          "smartmarket/trolley/+/event", POSITION_TOPIC, "smart_trolley/+/telemetry")
API = os.environ.get("SMART_TROLLEY_API", "http://127.0.0.1:8002/api")
CART_ACTIONS = {"ITEM_ADDED": "ADD", "ITEM_REMOVED": "REMOVE"}
API_ATTEMPTS = 4
DEDUPE_LIMIT = 4000
_seen = {}


def mqtt_string(value):
    raw = value.encode("utf-8")
    return len(raw).to_bytes(2, "big") + raw


def packet(kind, body):
    remaining = len(body)
    encoded = bytearray()
    while True:
        value = remaining % 128
        remaining //= 128
        encoded.append(value | (128 if remaining else 0))
        if not remaining:
            return bytes([kind]) + encoded + body


def receive(sock, length):
    result = b""
    while len(result) < length:
        part = sock.recv(length - len(result))
        if not part:
            raise ConnectionError("Broker menutup koneksi")
        result += part
    return result


def message(sock):
    """Read one packet. Only waiting for its first byte may time out normally."""
    first = receive(sock, 1)[0]
    sock.settimeout(10)
    try:
        return rest_of_message(sock, first)
    except socket.timeout as error:
        raise ConnectionError("Paket MQTT terpotong") from error


def rest_of_message(sock, first):
    remaining, multiplier = 0, 1
    for _ in range(4):
        digit = receive(sock, 1)[0]
        remaining += (digit & 127) * multiplier
        if not digit & 128:
            break
        multiplier *= 128
    else:
        raise ValueError("Panjang paket MQTT tidak valid")
    if remaining > 65536:
        raise ValueError("Paket MQTT terlalu besar")
    return first, receive(sock, remaining)


def read_credentials():
    values = {}
    for line in MQTT_CREDENTIALS.read_text().splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            values[key.strip()] = value.strip().strip('"').strip("'")
    return values


def api_post(path, payload):
    """POST with retries: an item must not be lost while the API restarts."""
    for attempt in range(API_ATTEMPTS):
        try:
            status = api_post_once(path, payload)
            if status < 500:
                return status
        except OSError:
            status = None
        if attempt + 1 < API_ATTEMPTS:
            time.sleep(2)
    return status


def api_post_once(path, payload):
    request = urllib.request.Request(API + path, method="POST",
        data=json.dumps(payload).encode(),
        headers={"Content-Type": "application/json", "X-Device-Token": DEVICE_TOKEN.read_text().strip()})
    try:
        with urllib.request.urlopen(request, timeout=5) as response:
            return response.status
    except urllib.error.HTTPError as error:
        error.read()
        return error.code


def trolley_from_topic(topic):
    parts = topic.split("/")
    if len(parts) != 4 or parts[:2] != ["smartmarket", "trolley"] or parts[3] not in ("rfid", "scan"):
        return None
    device = parts[2]
    if device == "TROLLEY_SENSOR_01":
        return "TROLLEY-01"
    if device.startswith("TROLLEY-") and device[8:].isdigit():
        return device
    return None


def trolley_number(name, prefix):
    """TROLLEY_SENSOR_01 / TROLLEY_01 -> TROLLEY-01."""
    number = name[len(prefix):] if name.startswith(prefix) else ""
    return "TROLLEY-" + number if number.isdigit() and 2 <= len(number) <= 4 else None


def first_delivery(device, boot_id, seq):
    """QoS 1 and the firmware's offline queue may deliver a message twice."""
    key = (device, boot_id, seq)
    if key in _seen:
        return False
    _seen[key] = True
    if len(_seen) > DEDUPE_LIMIT:
        del _seen[next(iter(_seen))]
    return True


def process_event(topic, raw, store):
    device = topic.split("/")[2]
    trolley_id = trolley_number(device, "TROLLEY_SENSOR_")
    if trolley_id != "TROLLEY-01":
        logging.warning("Topik sensor tidak dipetakan ke troli yang diizinkan")
        return
    try:
        data = json.loads(raw)
        event, boot_id, seq = data["event"], data["boot_id"], data["seq"]
        if not isinstance(event, str) or not isinstance(boot_id, str) or not 1 <= len(boot_id) <= 16 \
                or type(seq) is not int or not 0 <= seq < 2 ** 32:
            raise ValueError("Isi event tidak valid")
    except (ValueError, TypeError, KeyError):
        logging.warning("Event sensor ditolak: format tidak valid")
        return
    if not first_delivery(device, boot_id, seq):
        return
    action = CART_ACTIONS.get(event)
    uid = data.get("uid")
    if action and isinstance(uid, str) and 0 < len(uid.strip()) <= 255:
        # The cart first: storing the weight must never delay or block it.
        status = api_post("/device/rfid/scan", {"trolley_id": trolley_id, "rfid_uid": uid.strip(), "action": action})
        note = {404: " (tag belum ada di katalog)", 409: " (belum ada sesi atau keranjang terkunci)"}.get(status, "")
        logging.info("%s %s uid=%s delta_g=%s: API HTTP %s%s", trolley_id, event, uid.strip(),
                     data.get("delta_g"), status, note)
    store.weight(trolley_id, device, data)
    if store.heartbeat_due("RFID"):
        healthy = data.get("hx711_online") is not False and event != "RFID_OFFLINE"
        api_post("/device/heartbeat", {"status": "online" if healthy else "warning",
                                       "detail": "berat_g=%s" % data.get("weight_g")})


def process_position(raw, store):
    try:
        data = json.loads(raw)
        x, y = float(data["position"]["x_m"]), float(data["position"]["y_m"])
        trolley_id = trolley_number(data["trolley_id"], "TROLLEY_")
        quality = float(data.get("quality", 0))
        if data.get("valid") is not True or not trolley_id or not 0 <= quality <= 1 \
                or not all(math.isfinite(v) and abs(v) < 1000 for v in (x, y)):
            return
    except (ValueError, TypeError, KeyError, AttributeError):
        logging.warning("Posisi UWB ditolak: format tidak valid")
        return
    store.position(trolley_id, x, y, quality)
    if store.heartbeat_due("UWB"):
        store.component("UWB", trolley_id, "online", "x=%.2f y=%.2f" % (x, y))


def process_trolley(topic, store):
    trolley_id = trolley_number(topic.split("/")[1], "TROLLEY_")
    if trolley_id and store.heartbeat_due("TROLLEY"):
        store.component("TROLLEY", trolley_id, "online", "telemetri motor diterima")


def dispatch(topic, raw, retained, store):
    if topic.startswith("smartmarket/") and topic.endswith("/status"):
        process_status(topic, raw)
    elif retained:  # Retained data is old and must never be replayed.
        return
    elif topic == POSITION_TOPIC:
        process_position(raw, store)
    elif topic.startswith("smart_trolley/"):
        process_trolley(topic, store)
    elif topic.endswith("/event"):
        process_event(topic, raw, store)
    else:
        process(topic, raw)


def process(topic, raw):
    trolley_id = trolley_from_topic(topic)
    if trolley_id != "TROLLEY-01":
        logging.warning("Topik RFID tidak dipetakan ke troli yang diizinkan")
        return
    try:
        data = json.loads(raw)
        uid = data.get("rfid_uid", data.get("epc", data.get("uid")))
        action = data.get("action", "ADD")
        if not isinstance(uid, str) or not uid.strip() or len(uid) > 255 or action not in ("ADD", "REMOVE"):
            raise ValueError("Isi scan tidak valid")
    except (ValueError, TypeError, AttributeError):
        logging.warning("Payload RFID ditolak: format tidak valid")
        return
    status = api_post("/device/rfid/scan", {"trolley_id": trolley_id, "rfid_uid": uid.strip(), "action": action})
    logging.info("RFID %s %s: API HTTP %s", trolley_id, action, status)


def process_status(topic, raw):
    if topic != "smartmarket/trolley/TROLLEY_SENSOR_01/status":
        return
    try:
        state = json.loads(raw).get("state")
    except (ValueError, AttributeError):
        return
    mapped = {"online": "online", "ready": "online", "offline": "warning", "error": "error"}.get(state)
    if mapped:
        status = api_post("/device/heartbeat", {"status": mapped, "detail": "hardware " + state})
        logging.info("RFID hardware state=%s; heartbeat HTTP %s", state, status)


def connect_broker(config):
    sock = socket.create_connection((config.get("MQTT_HOST", "127.0.0.1"), int(config.get("MQTT_PORT", "1883"))), timeout=8)
    body = mqtt_string("MQTT") + bytes([4, 0xC2, 0, 30])
    body += mqtt_string("smart-trolley-rfid-" + secrets.token_hex(4))
    body += mqtt_string(config["MQTT_USERNAME"]) + mqtt_string(config["MQTT_PASSWORD"])
    sock.sendall(packet(0x10, body))
    first, ack = message(sock)
    if first != 0x20 or ack != b"\x00\x00":
        sock.close()
        raise ConnectionError("Autentikasi MQTT ditolak")
    for index, topic in enumerate(TOPICS, start=1):
        sock.sendall(packet(0x82, index.to_bytes(2, "big") + mqtt_string(topic) +
                            (b"\x01" if topic.startswith("smartmarket/") else b"\x00")))
    return sock


def load_environment():
    """The systemd unit of the bridge has no EnvironmentFile; read .env here."""
    path = ROOT / ".env"
    if not path.is_file():
        return
    for line in path.read_text().splitlines():
        if line.startswith("SMART_TROLLEY_") and "=" in line:
            key, value = line.split("=", 1)
            os.environ.setdefault(key.strip(), value.strip().strip('"').strip("'"))


def serve():
    config = read_credentials()
    if not DEVICE_TOKEN.is_file():
        raise RuntimeError("Token perangkat RFID belum dibuat")
    load_environment()
    from sensor_store import SensorStore  # needs the MySQL settings above
    store = SensorStore()
    while True:
        try:
            with connect_broker(config) as sock:
                logging.info("Bridge RFID terhubung ke MQTT; menunggu scan")
                last_ping = time.monotonic()
                while True:
                    now = time.monotonic()
                    if now - last_ping >= 15:
                        sock.sendall(b"\xc0\x00")
                        last_ping = now
                    sock.settimeout(2)
                    try:
                        first, body = message(sock)
                    except socket.timeout:
                        continue
                    if first >> 4 != 3:
                        continue
                    if len(body) < 2:
                        continue
                    topic_length = int.from_bytes(body[:2], "big")
                    if len(body) < 2 + topic_length:
                        continue
                    topic = body[2:2 + topic_length].decode("utf-8", errors="replace")
                    qos = (first >> 1) & 3
                    offset = 2 + topic_length
                    packet_id = body[offset:offset + 2] if qos else None
                    if qos:
                        offset += 2
                    dispatch(topic, body[offset:], bool(first & 1), store)
                    if qos == 1 and packet_id and len(packet_id) == 2:
                        sock.sendall(b"\x40\x02" + packet_id)
        except (OSError, ConnectionError, ValueError, KeyError) as error:
            logging.warning("Bridge RFID terputus: %s", type(error).__name__)
            time.sleep(5)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    serve()
