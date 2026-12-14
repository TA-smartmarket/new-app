import re


class ApiError(Exception):
    def __init__(self, code, message):
        super().__init__(message)
        self.code = code


def session_for_update(db, session_id, user_id=None):
    db.execute("SELECT id,trolley_id,user_id,state FROM sc_sessions WHERE id=%s FOR UPDATE", (session_id,))
    session = db.fetchone()
    if not session or (user_id is not None and session["user_id"] != user_id):
        raise ApiError(404, "Sesi tidak ditemukan.")
    return session


def cart(db, session_id):
    db.execute("""
        SELECT c.product_id,c.rfid_uid AS epc,p.product_name AS name,p.price AS price_idr
        FROM sc_catalog_cart c LEFT JOIN PRODUCTS p ON p.product_id=c.product_id
        WHERE c.session_id=%s ORDER BY c.product_id
    """, (session_id,))
    items = db.fetchall()
    if any(row["price_idr"] is None for row in items):
        raise ApiError(409, "Produk telah dihapus dari katalog. Kembalikan troli untuk memulai ulang.")
    return {"items": items, "total_idr": sum(row["price_idr"] for row in items)}


def edit_cart(db, session_id, user_id, data):
    session = session_for_update(db, session_id, user_id)
    if session["state"] != "OPEN":
        raise ApiError(409, "Sesi sudah ditutup.")
    db.execute("SELECT id FROM sc_payments WHERE session_id=%s", (session_id,))
    if db.fetchone():
        raise ApiError(409, "Keranjang terkunci selama pembayaran.")
    action = data.get("action", "ADD")
    if action not in ("ADD", "REMOVE"):
        raise ApiError(400, "Aksi harus ADD atau REMOVE.")
    uid = data.get("rfid_uid", data.get("epc"))
    product = data.get("product_id")
    if (uid is None) == (product is None):
        raise ApiError(400, "Kirim salah satu dari rfid_uid atau product_id.")
    if uid is not None:
        if not isinstance(uid, str) or not 0 < len(uid.strip()) <= 255:
            raise ApiError(400, "rfid_uid tidak valid.")
        selector, value = "rfid_tag", uid.strip()
    else:
        if not re.fullmatch(r"[1-9][0-9]{0,17}", str(product)):
            raise ApiError(400, "product_id tidak valid.")
        selector, value = "product_id", int(product)
    db.execute(f"SELECT product_id,rfid_tag,stock,price FROM PRODUCTS WHERE {selector}=%s AND is_active=1 FOR UPDATE", (value,))
    matches = db.fetchall()
    if not matches:
        raise ApiError(404, "Produk tidak ditemukan di katalog.")
    if len(matches) != 1:
        raise ApiError(409, "Tag RFID dipakai oleh beberapa produk. Periksa katalog.")
    item = matches[0]
    pid = item["product_id"]
    if action == "REMOVE":
        db.execute("DELETE FROM sc_catalog_cart WHERE session_id=%s AND product_id=%s", (session_id,pid))
    else:
        db.execute("SELECT session_id FROM sc_catalog_cart WHERE product_id=%s FOR UPDATE", (pid,))
        holders = {row["session_id"] for row in db.fetchall()}
        if session_id not in holders:
            if item["stock"] is None or item["stock"] <= len(holders):
                raise ApiError(409, "Stok produk habis atau sedang berada di troli lain.")
            if item["rfid_tag"] and holders:
                raise ApiError(409, "Tag barang ini sedang berada di troli lain.")
            if item["price"] is None or item["price"] <= 0 or int(item["price"]) != item["price"]:
                raise ApiError(409, "Harga katalog harus bilangan rupiah positif.")
            db.execute("INSERT INTO sc_catalog_cart(session_id,product_id,rfid_uid) VALUES (%s,%s,%s)",
                       (session_id, pid, item["rfid_tag"] or None))
    return cart(db, session_id)


def release(db, session):
    sid = session["id"]
    db.execute("DELETE FROM sc_catalog_cart WHERE session_id=%s", (sid,))
    db.execute("DELETE FROM sc_cart_items WHERE session_id=%s", (sid,))
    db.execute("UPDATE sc_units SET held_by=NULL WHERE held_by=%s", (sid,))
    db.execute("UPDATE sc_sessions SET state='CLOSED' WHERE id=%s", (sid,))
    db.execute("UPDATE sc_trolleys SET active_session=NULL WHERE id=%s AND active_session=%s",
               (session["trolley_id"], sid))


def close_session(db, session, close_order=None):
    if session["state"] == "OPEN":
        db.execute("SELECT id,status FROM sc_payments WHERE session_id=%s FOR UPDATE", (session["id"],))
        payment = db.fetchone()
        if payment and payment["status"] == "PENDING":
            if payment["id"].startswith("SC-"):
                if close_order is None:
                    raise ApiError(409, "Menunggu konfirmasi QRIS.")
                close_order(db, session, payment["id"])
                return {"trolley_id": session["trolley_id"], "status":"CLOSED"}
            db.execute("UPDATE sc_payments SET status='CANCELLED' WHERE id=%s", (payment["id"],))
        release(db, session)
    return {"trolley_id": session["trolley_id"], "status":"CLOSED"}


def reset_trolley(db, trolley_id, expected=None, close_order=None):
    db.execute("SELECT active_session FROM sc_trolleys WHERE id=%s FOR UPDATE", (trolley_id,))
    trolley = db.fetchone()
    if not trolley:
        raise ApiError(404, "Troli tidak ditemukan.")
    sid = trolley["active_session"]
    if sid:
        if expected is not None and sid != expected:
            raise ApiError(409, "Sesi troli telah berganti.")
        close_session(db, session_for_update(db, sid), close_order)
    return {"trolley_id": trolley_id, "status":"available"}
