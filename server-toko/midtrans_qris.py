import base64
import hashlib
import hmac
import json
import os
import re
import secrets
from collections import Counter
from decimal import Decimal
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

from keranjang import ApiError, release, session_for_update


API = "https://api.sandbox.midtrans.com/v2"
NOTIFICATION_URL = "https://103-155-224-184.sslip.io/api/payment/webhook"
ORDER = re.compile(r"SC-[0-9a-f]{32}")
AMOUNT = re.compile(r"[0-9]{1,19}(?:\.[0-9]{1,2})?")


def server_key():
    key = os.environ.get("MIDTRANS_SERVER_KEY", "").strip()
    if os.environ.get("MIDTRANS_IS_PRODUCTION", "false").lower() != "false" or not key:
        raise ApiError(503, "QRIS Sandbox belum dikonfigurasi pada server.")
    return key


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def gateway(path, data=None, *, override_notification=False):
    auth = base64.b64encode((server_key() + ":").encode()).decode()
    headers = {"Authorization": "Basic " + auth, "Content-Type": "application/json",
               "Accept": "application/json"}
    if override_notification:
        headers["X-Override-Notification"] = NOTIFICATION_URL
    request = Request(API + path, data=None if data is None else json.dumps(data).encode(),
                      headers=headers)
    try:
        try:
            response = build_opener(NoRedirect()).open(request, timeout=8)
        except HTTPError as error:
            response = error
        with response:
            body = json.load(response)
            if not isinstance(body, dict):
                raise ValueError()
            return str(body.get("status_code", response.status)), body
    except (OSError, URLError, ValueError) as error:
        raise ApiError(502, "Midtrans belum dapat dikonfirmasi. Coba lagi untuk order yang sama.") from error


def receipt(db, order_id):
    db.execute("""
        SELECT p.*,p.id AS order_id,p.total_idr AS gross_amount,q.qr_url
        FROM sc_payments p JOIN sc_qris_orders q ON q.payment_id=p.id WHERE p.id=%s FOR UPDATE
    """, (order_id,))
    row = db.fetchone()
    if not row:
        raise ApiError(404, "Order QRIS tidak ditemukan.")
    return row


def attempts(db, oid):
    db.execute("SELECT attempts FROM sc_qris_orders WHERE payment_id=%s FOR UPDATE", (oid,))
    return db.fetchone()["attempts"]


def check_details(remote, payment):
    amount = str(remote.get("gross_amount", ""))
    if (remote.get("order_id") != payment["id"] or remote.get("currency") != "IDR"
            or remote.get("payment_type") != "qris" or not AMOUNT.fullmatch(amount)
            or Decimal(amount) != payment["total_idr"]):
        raise ApiError(409, "Data transaksi Midtrans tidak cocok dengan order.")


def qr_image(remote):
    for action in remote.get("actions") or []:
        if action.get("name") in ("generate-qr-code-v2", "generate-qr-code"):
            url = action.get("url", "")
            parsed = urlsplit(url)
            if parsed.scheme == "https" and parsed.netloc in (
                    "api.sandbox.midtrans.com","api.midtrans.com","api.sandbox.veritrans.co.id"):
                return url
    tx = remote.get("transaction_id", "")
    if isinstance(tx, str) and re.fullmatch(r"[0-9a-fA-F-]{36}", tx):
        return f"{API}/qris/{tx}/qr-code"
    raise ApiError(502, "Gambar QRIS belum tersedia. Coba ulangi checkout.")


def reserve(db, session, expected=None):
    db.execute("SELECT id FROM sc_payments WHERE session_id=%s FOR UPDATE", (session["id"],))
    existing = db.fetchone()
    if existing:
        return receipt(db, existing["id"])["id"]
    if session["state"] != "OPEN":
        raise ApiError(409, "Sesi telah ditutup.")
    db.execute("""
        SELECT p.product_id,p.product_name,p.price,p.stock FROM sc_catalog_cart c
        LEFT JOIN PRODUCTS p ON p.product_id=c.product_id WHERE c.session_id=%s
        ORDER BY c.product_id FOR UPDATE
    """, (session["id"],))
    items = db.fetchall()
    if not items:
        raise ApiError(400, "Troli masih kosong.")
    if any(not row["stock"] or row["stock"] < 1 or not row["price"] or row["price"] <= 0
           or int(row["price"]) != row["price"] for row in items):
        raise ApiError(409, "Stok atau harga produk telah berubah. Periksa keranjang.")
    total = sum(int(row["price"]) for row in items)
    if expected and (expected.get("expected_total") != total or expected.get("expected_count") != len(items)):
        raise ApiError(409, "Isi keranjang berubah. Periksa total sebelum checkout.")
    oid = "SC-" + secrets.token_hex(16)
    db.execute("""INSERT INTO sc_payments(id,session_id,jumlah_barang,total_idr,status)
                  VALUES(%s,%s,%s,%s,'PENDING')""", (oid,session["id"],len(items),total))
    db.execute("INSERT INTO sc_qris_orders(payment_id) VALUES(%s)", (oid,))
    db.executemany("INSERT INTO sc_qris_items(payment_id,product_id,quantity) VALUES(%s,%s,1)",
                   [(oid,row["product_id"]) for row in items])
    grouped = Counter((row["product_name"],row["price"]) for row in items)
    db.executemany("INSERT INTO sc_payment_items(payment_id,name,unit_price,quantity) VALUES(%s,%s,%s,%s)",
                   [(oid,name,price,count) for (name,price),count in grouped.items()])
    return oid


def apply_status(db, session, payment, remote):
    check_details(remote, payment)
    status = remote.get("transaction_status")
    oid = payment["id"]
    if payment["status"] != "PENDING":
        return payment
    if status == "settlement":
        if remote.get("fraud_status", "accept") != "accept":
            raise ApiError(409, "Settlement sedang ditinjau oleh Midtrans.")
        db.execute("SELECT product_id,quantity FROM sc_qris_items WHERE payment_id=%s ORDER BY product_id", (oid,))
        lines = db.fetchall()
        if not lines or sum(row["quantity"] for row in lines) != payment["jumlah_barang"]:
            raise ApiError(409, "Rincian stok order tidak lengkap.")
        for line in lines:
            db.execute("UPDATE PRODUCTS SET stock=stock-%s WHERE product_id=%s AND stock>=%s",
                       (line["quantity"],line["product_id"],line["quantity"]))
            if db.rowcount != 1:
                raise ApiError(409, "Stok settlement perlu diperiksa. Transaksi akan dicoba kembali.")
        db.execute("UPDATE sc_payments SET status='PAID', paid_at=UTC_TIMESTAMP() WHERE id=%s", (oid,))
    elif status in ("cancel","expire","deny","failure"):
        db.execute("UPDATE sc_payments SET status='CANCELLED' WHERE id=%s", (oid,))
    else:
        return payment
    release(db, session)
    return receipt(db, oid)


def lookup(order_id):
    code, remote = gateway("/" + order_id + "/status")
    if not remote.get("transaction_status") or not remote.get("transaction_id"):
        raise ApiError(502, "Status order belum dapat dikonfirmasi ke Midtrans.")
    return remote


def charge(db, session, payment, first_attempt):
    if payment["status"] != "PENDING" or payment["qr_url"]:
        return payment
    oid = payment["id"]
    code, remote = gateway("/charge", {"payment_type":"qris", "qris":{"acquirer":"gopay"},
                            "transaction_details":{"order_id":oid,"gross_amount":payment["total_idr"]}},
                           override_notification=True)
    if code == "406":
        remote = lookup(oid)
    elif code not in ("200","201"):
        if first_attempt and code in ("400","401","402","403","413","422") and attempts(db, oid) == 1:
            # A definitive rejection on the only possible attempt leaves no payable QR.
            db.execute("UPDATE sc_qris_orders SET attempts=0 WHERE payment_id=%s", (oid,))
        return None
    payment = apply_status(db, session, payment, remote)
    if payment["status"] == "PENDING":
        url = qr_image(remote)
        db.execute("UPDATE sc_qris_orders SET qr_url=%s WHERE payment_id=%s", (url,oid))
        payment["qr_url"] = url
    return payment


def checkout(cursor_factory, session_id, user_id, expected=None):
    server_key()
    # Persist the same order ID before the outbound call, including across process restarts.
    with cursor_factory() as db:
        session = session_for_update(db, session_id, user_id)
        oid = reserve(db, session, expected)
        current = receipt(db, oid)
        if current["qr_url"] or current["status"] != "PENDING":
            return current
        first_attempt = attempts(db, oid) == 0
        db.execute("UPDATE sc_qris_orders SET attempts=attempts+1 WHERE payment_id=%s", (oid,))
    with cursor_factory() as db:
        session = session_for_update(db, session_id, user_id)
        result = charge(db, session, receipt(db, oid), first_attempt)
    if result is None:
        raise ApiError(502, "Midtrans belum menerbitkan QRIS. Periksa konfigurasi lalu ulangi order yang sama.")
    return result


def webhook(cursor_factory, data):
    oid, code, amount, signature = (data.get(k) for k in ("order_id","status_code","gross_amount","signature_key"))
    # The Dashboard URL probe uses a synthetic order that cannot exist locally.
    # Acknowledge it without trusting its contents or changing payment state.
    if isinstance(oid, str) and oid.startswith("payment_notif_test_") and len(oid) <= 128:
        return {"status": "TEST_OK"}
    if not all(isinstance(v,str) for v in (oid,code,amount,signature)):
        raise ApiError(400, "Notifikasi Midtrans tidak lengkap.")
    if not ORDER.fullmatch(oid) or not re.fullmatch(r"[0-9]{3}",code) or not AMOUNT.fullmatch(amount):
        raise ApiError(400, "Format notifikasi tidak valid.")
    api_key = server_key()
    signing_key = os.environ.get("MIDTRANS_SIGNATURE_SECRET_KEY", "").strip() or api_key
    expected = hashlib.sha512((oid+code+amount+signing_key).encode()).hexdigest()
    if not re.fullmatch(r"[a-fA-F0-9]{128}", signature) or not hmac.compare_digest(signature.lower(), expected):
        raise ApiError(403, "Signature Midtrans tidak valid.")
    with cursor_factory() as db:
        db.execute("SELECT session_id FROM sc_payments WHERE id=%s", (oid,))
        row = db.fetchone()
        if not row:
            if isinstance(data.get("status_message"), str) and "test notification" in data["status_message"].lower():
                return {"status": "TEST_OK"}
            raise ApiError(404, "Order tidak ditemukan.")
        session = session_for_update(db, row["session_id"])
        payment = receipt(db, oid)
        if Decimal(amount) != payment["total_idr"]:
            raise ApiError(409, "Nominal notifikasi berbeda dari order.")
        # transaction_status is not covered by signature_key. Use the authenticated status API.
        if payment["status"] == "PENDING":
            confirmed = lookup(oid)
            if confirmed["transaction_status"] == "pending" and data.get("transaction_status") in ("settlement","expire","deny","cancel"):
                raise ApiError(503, "Status akhir belum terlihat di Midtrans. Coba kembali.")
            payment = apply_status(db, session, payment, confirmed)
        return {"order_id":oid,"status":payment["status"]}

def payment_status(cursor_factory, order_id, user_id):
    if not ORDER.fullmatch(order_id):
        raise ApiError(404, "Order QRIS tidak ditemukan.")
    with cursor_factory() as db:
        db.execute("SELECT session_id FROM sc_payments WHERE id=%s", (order_id,))
        row = db.fetchone()
        if not row:
            raise ApiError(404, "Order QRIS tidak ditemukan.")
        session = session_for_update(db, row["session_id"], user_id)
        payment = receipt(db, order_id)
        if payment["status"] == "PENDING":
            payment = apply_status(db, session, payment, lookup(order_id))
        return payment

def close_order(db, session, oid):
    payment = receipt(db, oid)
    if not payment["qr_url"] and attempts(db, oid) == 0:
        db.execute("UPDATE sc_payments SET status='CANCELLED' WHERE id=%s", (oid,))
        release(db, session)
        return
    remote = lookup(oid)
    check_details(remote, payment)
    if remote["transaction_status"] == "pending":
        gateway("/" + oid + "/cancel", {})
        remote = lookup(oid)
    payment = apply_status(db, session, payment, remote)
    if payment["status"] == "PENDING":
        raise ApiError(409, "QRIS masih aktif di Midtrans. Coba kembali setelah konfirmasi.")
