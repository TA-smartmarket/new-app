import hashlib
import re
import secrets
from datetime import datetime, timedelta
from uuid import uuid4

from keranjang import ApiError


SETTING_TYPES = {
    "rfid_enabled": "boolean",
    "app_checkout_enabled": "boolean",
    "trolley_sessions_enabled": "boolean",
    "navigation_uwb_enabled": "boolean",
    "app_poll_seconds": "seconds",
    "uwb_refresh_seconds": "seconds",
}
COMPONENTS = ("RFID", "APP", "TROLLEY", "UWB")


def read_settings(db):
    db.execute("SELECT setting_key,setting_value FROM sc_system_settings")
    result = {}
    for row in db.fetchall():
        key = row["setting_key"]
        if key not in SETTING_TYPES:
            continue
        value = row["setting_value"]
        result[key] = value == "true" if SETTING_TYPES[key] == "boolean" else int(value)
    return result


def enabled(db, key):
    db.execute("SELECT setting_value FROM sc_system_settings WHERE setting_key=%s", (key,))
    row = db.fetchone()
    return row is None or row["setting_value"] == "true"


def audit(db, identity, action, target, detail=None):
    db.execute("INSERT INTO sc_audit_log(actor_account_id,action,target,detail) VALUES(%s,%s,%s,%s)",
               (identity["account_id"], action, target, detail))


def update_setting(db, identity, key, value):
    kind = SETTING_TYPES.get(key)
    if kind is None:
        raise ApiError(404, "Pengaturan tidak dikenal.")
    if kind == "boolean":
        if type(value) is not bool:
            raise ApiError(400, "Nilai pengaturan harus true atau false.")
        stored = "true" if value else "false"
    else:
        if type(value) is not int or not 1 <= value <= 60:
            raise ApiError(400, "Interval harus 1–60 detik.")
        stored = str(value)
    db.execute("SELECT 1 FROM sc_system_settings WHERE setting_key=%s FOR UPDATE", (key,))
    if db.fetchone():
        db.execute("UPDATE sc_system_settings SET setting_value=%s,updated_by=%s WHERE setting_key=%s",
                   (stored, identity["account_id"], key))
    else:
        db.execute("INSERT INTO sc_system_settings(setting_key,setting_value,updated_by) VALUES(%s,%s,%s)",
                   (key, stored, identity["account_id"]))
    audit(db, identity, "setting.update", key, stored)
    return {"key": key, "value": value}


def record_event(db, component, event_type, device_id=None, detail=None):
    db.execute("INSERT INTO sc_component_events(component,event_type,device_id,detail) VALUES(%s,%s,%s,%s)",
               (component, event_type, device_id, detail))


def issue_device_token(db, identity, component, device_id):
    if component not in COMPONENTS or not isinstance(device_id, str) or not re.fullmatch(r"[A-Za-z0-9_.:-]{2,80}", device_id):
        raise ApiError(400, "Komponen atau ID perangkat tidak valid.")
    token = secrets.token_urlsafe(32)
    token_id = str(uuid4())
    db.execute("INSERT INTO sc_device_tokens(id,component,device_id,token_hash) VALUES(%s,%s,%s,%s)",
               (token_id, component, device_id, hashlib.sha256(token.encode()).hexdigest()))
    audit(db, identity, "device_token.create", token_id, component + ":" + device_id)
    return {"id": token_id, "component": component, "device_id": device_id, "token": token}


def device_identity(db, token):
    if not isinstance(token, str) or not 32 <= len(token) <= 256:
        return None
    db.execute("SELECT id,component,device_id FROM sc_device_tokens WHERE token_hash=%s AND revoked_at IS NULL",
               (hashlib.sha256(token.encode()).hexdigest(),))
    return db.fetchone()


def heartbeat(db, token, data):
    device = device_identity(db, token)
    if not device:
        raise ApiError(401, "Token perangkat tidak valid.")
    state = data.get("status", "online")
    detail = data.get("detail", "")
    if state not in ("online", "warning", "error") or not isinstance(detail, str) or len(detail) > 255:
        raise ApiError(400, "Status atau detail perangkat tidak valid.")
    record_event(db, device["component"], "heartbeat." + state, device["device_id"], detail)
    return {"status": "received", "component": device["component"], "config": read_settings(db)}


def overview(db):
    db.execute("SELECT COUNT(*) AS total,COALESCE(SUM(active_session IS NULL),0) AS available FROM sc_trolleys WHERE is_active=1")
    trolleys = dict(db.fetchone())
    db.execute("SELECT COUNT(*) AS total FROM sc_sessions WHERE state='OPEN'")
    active_sessions = db.fetchone()["total"]
    db.execute("SELECT component,event_type,device_id,detail,created_at FROM sc_component_events ORDER BY id DESC LIMIT 200")
    latest = {}
    for event in db.fetchall():
        latest.setdefault(event["component"], dict(event))
    components = []
    now = datetime.utcnow()
    for component in COMPONENTS:
        event = latest.get(component)
        last_seen = event["created_at"] if event else None
        fresh = bool(last_seen and now - last_seen <= timedelta(minutes=2))
        if component == "RFID":
            state = (event["event_type"].removeprefix("heartbeat.") if fresh and event["event_type"].startswith("heartbeat.")
                     else "online" if fresh and event["event_type"] == "scan" else "offline")
        else:
            state = "online" if fresh else "offline"
        components.append({"component": component, "state": state, "last_event": event})
    return {"settings": read_settings(db), "trolleys": trolleys,
            "active_sessions": active_sessions, "components": components}


def list_device_tokens(db):
    db.execute("SELECT id,component,device_id,created_at,revoked_at FROM sc_device_tokens ORDER BY created_at DESC LIMIT 100")
    return db.fetchall()


def revoke_device_token(db, identity, token_id):
    if not re.fullmatch(r"[0-9a-f-]{36}", token_id):
        raise ApiError(400, "ID token tidak valid.")
    db.execute("UPDATE sc_device_tokens SET revoked_at=UTC_TIMESTAMP() WHERE id=%s AND revoked_at IS NULL", (token_id,))
    if db.rowcount != 1:
        raise ApiError(404, "Token perangkat tidak ditemukan.")
    audit(db, identity, "device_token.revoke", token_id)
    return {"id": token_id, "revoked": True}
