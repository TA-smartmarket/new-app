import json
import re
from urllib.parse import urlparse

from keranjang import ApiError
from control_center import audit

MEMBER_COMPONENTS = {
    "dika": ("APP", "TROLLEY"),
    "alfaris": ("RFID",),
    "zaki": ("APP",),
    "hapis": ("UWB",),
    "yusuf": ("UWB",),
}


def valid_slug(slug):
    if slug not in MEMBER_COMPONENTS:
        raise ApiError(404, "Anggota tim tidak ditemukan.")


def workspace(db, slug, include_activity=False):
    valid_slug(slug)
    db.execute("SELECT member_slug,display_name,role_label,external_web_url,custom_params_json,updated_at FROM member_workspaces WHERE member_slug=%s", (slug,))
    row = db.fetchone()
    if not row:
        raise ApiError(503, "Konfigurasi anggota belum disiapkan.")
    result = dict(row)
    result["custom_params"] = json.loads(result.pop("custom_params_json"))
    if include_activity:
        components = MEMBER_COMPONENTS[slug]
        placeholders = ",".join(["%s"] * len(components))
        db.execute(f"SELECT component,event_type,device_id,detail,created_at FROM sc_component_events WHERE component IN ({placeholders}) ORDER BY id DESC LIMIT 8", components)
        result["activity"] = db.fetchall()
    return result


def update_workspace(db, identity, slug, data):
    valid_slug(slug)
    if set(data) != {"external_web_url", "custom_params"}:
        raise ApiError(400, "Kirim external_web_url dan custom_params.")
    url = data["external_web_url"]
    if not isinstance(url, str) or len(url) > 2048:
        raise ApiError(400, "URL web konfigurasi tidak valid.")
    url = url.strip()
    parsed = urlparse(url)
    if url and (parsed.scheme not in ("https", "http") or not parsed.hostname or parsed.username or parsed.password):
        raise ApiError(400, "Gunakan URL HTTP atau HTTPS tanpa kredensial.")
    params = data["custom_params"]
    if not isinstance(params, dict) or len(params) > 40:
        raise ApiError(400, "Parameter harus objek dengan maksimal 40 pasangan.")
    for key, value in params.items():
        if not isinstance(key, str) or not re.fullmatch(r"[A-Za-z][A-Za-z0-9_.-]{0,63}", key):
            raise ApiError(400, "Nama parameter tidak valid.")
        if re.search(r"password|passwd|secret|token|api.?key|credential|private.?key", key, re.I):
            raise ApiError(400, "Jangan simpan secret atau password di portal ini.")
        if not isinstance(value, str) or len(value) > 512:
            raise ApiError(400, "Nilai parameter harus teks maksimal 512 karakter.")
    encoded = json.dumps(params, ensure_ascii=False)
    if len(encoded.encode()) > 8192:
        raise ApiError(400, "Jumlah data parameter terlalu besar.")
    db.execute("SELECT 1 FROM member_workspaces WHERE member_slug=%s FOR UPDATE", (slug,))
    if not db.fetchone():
        raise ApiError(404, "Anggota tim tidak ditemukan.")
    db.execute("UPDATE member_workspaces SET external_web_url=%s,custom_params_json=%s,updated_at=UTC_TIMESTAMP() WHERE member_slug=%s", (url or None, encoded, slug))
    audit(db, identity, "member_workspace.update", slug, f"{len(params)} parameter")
    return workspace(db, slug, include_activity=True)
