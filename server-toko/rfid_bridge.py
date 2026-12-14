"""Forward RFID MQTT scans to the Smart Trolley cart API.

Expected topic: smartmarket/trolley/TROLLEY_SENSOR_01/rfid
Payload: {"rfid_uid":"TAG-001","action":"ADD"} (or REMOVE).
"""
import json
import logging
import secrets
import socket
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent
MQTT_CREDENTIALS = ROOT / ".mqtt_bridge_credentials"
DEVICE_TOKEN = ROOT / ".rfid_device_token"
TOPICS = ("smartmarket/trolley/+/rfid", "smartmarket/trolley/+/scan", "smartmarket/trolley/+/status")
API = "http://127.0.0.1:8002/api"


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
    first = receive(sock, 1)[0]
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
        sock.sendall(packet(0x82, index.to_bytes(2, "big") + mqtt_string(topic) + b"\x00"))
    return sock


def serve():
    config = read_credentials()
    if not DEVICE_TOKEN.is_file():
        raise RuntimeError("Token perangkat RFID belum dibuat")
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
                    if topic.endswith("/status"):
                        process_status(topic, body[offset:])
                    elif not first & 1:  # Retained scans must never be replayed.
                        process(topic, body[offset:])
                    if qos == 1 and packet_id and len(packet_id) == 2:
                        sock.sendall(b"\x40\x02" + packet_id)
        except (OSError, ConnectionError, ValueError, KeyError) as error:
            logging.warning("Bridge RFID terputus: %s", type(error).__name__)
            time.sleep(5)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    serve()
