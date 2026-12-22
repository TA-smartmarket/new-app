import argparse
import base64
import binascii
import json
import os
import re
import secrets
import tempfile
import time
from contextlib import contextmanager
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from functools import wraps
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlparse, parse_qs

from mysql.connector import Error, IntegrityError
from mysql.connector.errorcode import ER_DUP_ENTRY, ER_NO_SUCH_TABLE
from akun_mysql import SCHEMA, authenticate, contact_details, credentials, insert_account, password_hash, prompt_admin, verify_password
import midtrans_qris
import control_center
import member_workspaces
from pairing import PairingStore, PairingError
from keranjang import ApiError, cart, close_session, edit_cart, reset_trolley, session_for_update
from cek_mysql import app_password, connect_mysql

ROOT = Path(__file__).resolve().parent
IMAGE_DIR = ROOT / "product_images"
TOKENS = {}
TOKEN_LIFETIME = 12 * 60 * 60
LOGIN_FAILURES = {}
LOGIN_WINDOW = 15 * 60
LOGIN_LIMIT = 10
PAIRINGS = PairingStore()


@contextmanager
def shopping_cursor(password):
    with connect_mysql(password) as connection:
        with connection.cursor(dictionary=True, buffered=True) as cursor:
            cursor.execute("SET time_zone = '+00:00'")
            try:
                yield cursor
                connection.commit()
            except Exception:
                connection.rollback()
                raise


def handle_database_errors(method):
    @wraps(method)
    def handler(self):
        try:
            return method(self)
        except ApiError as error:
            self.send_json(error.code, {"error": str(error)})
        except Error as error:
            print("Kesalahan MySQL pada API:", error.errno)
            if error.errno in (1205, 1213):
                self.send_json(409, {"error": "Transaksi bersamaan. Muat ulang keranjang lalu coba lagi."})
            else:
                self.send_json(503, {"error": "Penyimpanan MySQL tidak tersedia. Periksa log backend."})
    return handler


def json_value(value):
    if isinstance(value, datetime):
        return value.isoformat(sep=" ")
    if isinstance(value, date):
        return value.isoformat()
    if isinstance(value, Decimal) and value == value.to_integral_value():
        return int(value)
    raise TypeError(f"Tipe JSON tidak didukung: {type(value).__name__}")


def product_image_url(product_id):
    image = IMAGE_DIR / f"{int(product_id)}.jpg"
    return f"/api/product-images/{int(product_id)}?v={image.stat().st_mtime_ns}" if image.is_file() else None


def valid_jpeg(raw):
    if not raw.startswith(b"\xff\xd8\xff") or not raw.endswith(b"\xff\xd9"):
        return False
    index = 2
    has_dimensions = False
    sof_markers = {0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF}
    while index < len(raw) - 2:
        if raw[index] != 0xFF:
            return False
        while index < len(raw) and raw[index] == 0xFF:
            index += 1
        if index >= len(raw):
            return False
        marker = raw[index]
        index += 1
        if marker in (0x01, *range(0xD0, 0xD8)):
            continue
        if index + 2 > len(raw):
            return False
        length = int.from_bytes(raw[index:index + 2], "big")
        if length < 2 or index + length > len(raw):
            return False
        if marker in sof_markers:
            if length < 7:
                return False
            height = int.from_bytes(raw[index + 3:index + 5], "big")
            width = int.from_bytes(raw[index + 5:index + 7], "big")
            has_dimensions = 0 < width <= 4096 and 0 < height <= 4096 and width * height <= 16_000_000
        if marker == 0xDA:
            return has_dimensions
        index += length
    return False


def payment_filter(query):
    limit_text = query.get("limit", ["25"])[0]
    page_text = query.get("page", ["1"])[0]
    date_text = query.get("date", [""])[0]
    if not limit_text.isdigit() or not 1 <= int(limit_text) <= 100:
        raise ApiError(400, "Jumlah data per halaman harus 1–100.")
    if not page_text.isdigit() or not 1 <= int(page_text) <= 100000:
        raise ApiError(400, "Nomor halaman tidak valid.")
    params = []
    where = ""
    if date_text:
        try:
            selected = date.fromisoformat(date_text)
            if selected.isoformat() != date_text:
                raise ValueError()
        except ValueError:
            raise ApiError(400, "Tanggal harus berformat YYYY-MM-DD.") from None
        start = datetime.combine(selected, datetime.min.time(), timezone(timedelta(hours=7)))
        start_utc = start.astimezone(timezone.utc).replace(tzinfo=None)
        where = " WHERE p.created_at >= %s AND p.created_at < %s"
        params = [start_utc, start_utc + timedelta(days=1)]
    return int(limit_text), int(page_text), date_text, where, params


class Api(BaseHTTPRequestHandler):
    def security_headers(self):
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("Permissions-Policy", "camera=(), microphone=(), geolocation=()")

    def admin_product(self, db, product_id):
        db.execute("SELECT product_id,rfid_tag,product_name,price,stock FROM PRODUCTS WHERE product_id=%s AND is_active=1", (product_id,))
        row = db.fetchone()
        if not row:
            raise ApiError(404, "Produk tidak ditemukan.")
        return dict(row, image_url=product_image_url(product_id))

    def require_admin(self):
        identity = self.signed_in_user()
        if not identity:
            raise ApiError(401, "Login terlebih dahulu")
        if identity["role"] not in ("admin", "super_admin"):
            raise ApiError(403, "Fitur ini memerlukan akun admin.")
        if identity.get("must_change_password"):
            raise ApiError(403, "Ganti kata sandi sementara sebelum memakai fitur admin.")
        return identity

    def require_super_admin(self):
        identity = self.require_admin()
        if identity["role"] != "super_admin":
            raise ApiError(403, "Fitur ini memerlukan super admin.")
        return identity

    @handle_database_errors
    def do_PATCH(self):
        path = urlparse(self.path).path
        if not path.startswith("/api/admin/products/") or path.count("/") != 4:
            raise ApiError(404, "Alamat API tidak ditemukan")
        self.require_admin()
        product_id = path.rsplit("/", 1)[-1]
        if not product_id.isdigit() or int(product_id) < 1:
            raise ApiError(400, "ID produk tidak valid.")
        try:
            data = self.input_json()
        except (ValueError, json.JSONDecodeError):
            raise ApiError(400, "JSON tidak valid") from None
        if set(data) not in ({"price"}, {"stock_delta"}):
            raise ApiError(400, "Kirim price atau stock_delta saja.")
        with shopping_cursor(self.server.catalog_password) as db:
            if "price" in data:
                value = data["price"]
                if type(value) is not int or not 1 <= value <= 2147483647:
                    raise ApiError(400, "Harga harus bilangan bulat positif.")
                db.execute("UPDATE PRODUCTS SET price=%s WHERE product_id=%s", (value, int(product_id)))
            else:
                value = data["stock_delta"]
                if type(value) is not int or value == 0 or not -2147483647 <= value <= 2147483647:
                    raise ApiError(400, "Perubahan stok harus bilangan bulat selain nol.")
                db.execute("UPDATE PRODUCTS SET stock=stock+%s WHERE product_id=%s AND stock+%s BETWEEN 0 AND 2147483647", (value, int(product_id), value))
                if not db.rowcount:
                    db.execute("SELECT 1 FROM PRODUCTS WHERE product_id=%s", (int(product_id),))
                    if db.fetchone():
                        raise ApiError(409, "Stok tidak boleh negatif atau melampaui batas.")
            product = self.admin_product(db, int(product_id))
        self.send_json(200, product)

    def send_json(self, status, data):
        body = json.dumps(data, ensure_ascii=False, default=json_value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.security_headers()
        self.end_headers()
        self.wfile.write(body)

    def input_json(self):
        try:
            size = int(self.headers.get("Content-Length", 0))
        except ValueError:
            raise ValueError("Panjang data tidak valid") from None
        path = urlparse(self.path).path
        max_size = 2_800_000 if path.startswith("/api/admin/products/") and path.endswith("/image") else (65536 if path == "/api/payment/webhook" else 4096)
        if not 0 <= size <= max_size:
            raise ValueError("Data terlalu besar")
        data = json.loads(self.rfile.read(size) or b"{}")
        if not isinstance(data, dict):
            raise ValueError("Format harus objek JSON")
        return data

    def signed_in_user(self):
        scheme, _, token = self.headers.get("Authorization", "").partition(" ")
        if scheme != "Bearer" or not token:
            return None
        record = TOKENS.get(token)
        if record and record[1] > time.monotonic():
            return record[0]
        TOKENS.pop(token, None)
        return None

    @handle_database_errors
    def do_GET(self):
        path = urlparse(self.path).path
        if path in ("/", "/shop", "/style.css", "/app.js", "/admin/login", "/admin-login.js", "/admin/dashboard", "/admin/inventory", "/admin/bookkeeping", "/admin/accounts", "/admin/control", "/admin/change-password", "/admin.css", "/admin.js"):
            filename, content_type = {
                "/": ("index.html", "text/html; charset=utf-8"),
                "/shop": ("index.html", "text/html; charset=utf-8"),
                "/style.css": ("style.css", "text/css; charset=utf-8"),
                "/app.js": ("app.js", "text/javascript; charset=utf-8"),
                "/admin/login": ("index.html", "text/html; charset=utf-8"),
                "/admin-login.js": ("admin-login.js", "text/javascript; charset=utf-8"),
                "/admin/dashboard": ("admin-dashboard.html", "text/html; charset=utf-8"),
                "/admin/inventory": ("admin-inventory.html", "text/html; charset=utf-8"),
                "/admin/bookkeeping": ("admin-bookkeeping.html", "text/html; charset=utf-8"),
                "/admin/accounts": ("admin-accounts.html", "text/html; charset=utf-8"),
                "/admin/control": ("admin-control.html", "text/html; charset=utf-8"),
                "/admin/change-password": ("change-password.html", "text/html; charset=utf-8"),
                "/admin.css": ("admin.css", "text/css; charset=utf-8"),
                "/admin.js": ("admin.js", "text/javascript; charset=utf-8"),
            }[path]
            page = (ROOT / filename).read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(page)))
            self.send_header("Cache-Control", "no-store")
            self.security_headers()
            self.send_header("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data: https://api.sandbox.midtrans.com https://api.midtrans.com https://api.sandbox.veritrans.co.id; connect-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'")
            self.end_headers()
            self.wfile.write(page)
            return
        if path == "/api/health":
            self.send_json(200, {"status": "ok"})
            return
        if path.startswith("/api/config/") and path.count("/") == 3:
            slug = path.rsplit("/", 1)[-1]
            member_workspaces.valid_slug(slug)
            identity = self.signed_in_user()
            with shopping_cursor(self.server.catalog_password) as db:
                if not identity or identity.get("role") not in ("admin", "super_admin"):
                    device = control_center.device_identity(db, self.headers.get("X-Device-Token", ""))
                    if not device or device["component"] not in member_workspaces.MEMBER_COMPONENTS[slug]:
                        raise ApiError(401, "Login admin atau token perangkat komponen ini diperlukan.")
                item = member_workspaces.workspace(db, slug)
                self.send_json(200, {"member_slug": slug, "custom_params": item["custom_params"], "updated_at": item["updated_at"]})
            return
        if path.startswith("/api/product-images/") and path.count("/") == 3:
            product_id = path.rsplit("/", 1)[-1]
            if not product_id.isdigit() or int(product_id) < 1:
                raise ApiError(404, "Gambar tidak ditemukan.")
            image = IMAGE_DIR / f"{int(product_id)}.jpg"
            if not image.is_file():
                raise ApiError(404, "Gambar tidak ditemukan.")
            body = image.read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", "image/jpeg")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "public, max-age=3600")
            self.security_headers()
            self.end_headers()
            self.wfile.write(body)
            return
        identity = self.signed_in_user()
        if path == "/api/system/config":
            with shopping_cursor(self.server.catalog_password) as db:
                if not identity and not control_center.device_identity(db, self.headers.get("X-Device-Token", "")):
                    raise ApiError(401, "Login atau token perangkat diperlukan.")
                self.send_json(200, control_center.read_settings(db))
            return
        if not identity:
            self.send_json(401, {"error": "Login terlebih dahulu"})
            return
        if path == "/api/super/overview":
            self.require_super_admin()
            with shopping_cursor(self.server.catalog_password) as db:
                self.send_json(200, control_center.overview(db))
            return
        if path == "/api/super/device-tokens":
            self.require_super_admin()
            with shopping_cursor(self.server.catalog_password) as db:
                self.send_json(200, control_center.list_device_tokens(db))
            return
        if path == "/api/super/audit":
            self.require_super_admin()
            with shopping_cursor(self.server.catalog_password) as db:
                db.execute("""SELECT l.id,l.actor_account_id,a.username AS actor,l.action,l.target,l.detail,l.created_at
                    FROM sc_audit_log l LEFT JOIN trolley_accounts a ON a.account_id=l.actor_account_id
                    ORDER BY l.id DESC LIMIT 100""")
                self.send_json(200, db.fetchall())
            return
        if path == "/api/super/member-workspaces":
            self.require_super_admin()
            with shopping_cursor(self.server.catalog_password) as db:
                self.send_json(200, [member_workspaces.workspace(db, slug, include_activity=True) for slug in member_workspaces.MEMBER_COMPONENTS])
            return
        if path == "/api/admin/accounts":
            self.require_admin()
            query = parse_qs(urlparse(self.path).query)
            limit_text, page_text = query.get("limit", ["25"])[0], query.get("page", ["1"])[0]
            if not limit_text.isdigit() or not page_text.isdigit() or not 1 <= int(limit_text) <= 100 or not 1 <= int(page_text) <= 100000:
                raise ApiError(400, "Parameter halaman akun tidak valid.")
            limit, page = int(limit_text), int(page_text)
            with shopping_cursor(self.server.catalog_password) as db:
                db.execute("SELECT COUNT(*) AS total FROM trolley_accounts")
                total = db.fetchone()["total"]
                db.execute("""SELECT a.account_id,a.username,a.email,a.phone,a.role,a.created_at,
                    COALESCE(s.purchases,0) AS purchases,COALESCE(s.spent,0) AS spent
                    FROM trolley_accounts a LEFT JOIN (
                        SELECT ses.user_id,COUNT(*) AS purchases,
                            SUM(CASE WHEN p.status='PAID' THEN p.total_idr ELSE 0 END) AS spent
                        FROM sc_payments p JOIN sc_sessions ses ON ses.id=p.session_id
                        GROUP BY ses.user_id
                    ) s ON s.user_id=a.account_id
                    ORDER BY a.created_at DESC,a.account_id LIMIT %s OFFSET %s""",
                    (limit, (page - 1) * limit))
                accounts = db.fetchall()
            self.send_json(200, {"accounts": accounts, "page": page, "limit": limit,
                                 "total": total, "total_pages": max(1, (total + limit - 1) // limit)})
            return
        if path.startswith("/api/admin/accounts/") and path.endswith("/purchases") and path.count("/") == 5:
            self.require_admin()
            account_id = path.split("/")[4]
            if not re.fullmatch(r"[0-9a-f-]{36}", account_id):
                raise ApiError(400, "ID akun tidak valid.")
            with shopping_cursor(self.server.catalog_password) as db:
                db.execute("SELECT account_id,username,email,phone,created_at FROM trolley_accounts WHERE account_id=%s", (account_id,))
                account = db.fetchone()
                if not account:
                    raise ApiError(404, "Akun tidak ditemukan.")
                db.execute("""SELECT p.id,p.total_idr,p.status,p.created_at,p.paid_at,p.jumlah_barang,s.trolley_id
                    FROM sc_payments p JOIN sc_sessions s ON s.id=p.session_id
                    WHERE s.user_id=%s ORDER BY p.created_at DESC,p.id DESC LIMIT 100""", (account_id,))
                purchases = db.fetchall()
            self.send_json(200, {"account": account, "purchases": purchases})
            return
        if path == "/api/admin/dashboard":
            self.require_admin()
            with shopping_cursor(self.server.catalog_password) as db:
                db.execute("SELECT COUNT(*) AS products,COALESCE(SUM(stock),0) AS units,COALESCE(SUM(stock <= 5),0) AS low_stock FROM PRODUCTS WHERE is_active=1")
                inventory = dict(db.fetchone())
                db.execute("SELECT COUNT(*) AS transactions,COALESCE(SUM(total_idr),0) AS revenue FROM sc_payments WHERE status='PAID'")
                sales = dict(db.fetchone())
                db.execute("SELECT status,COUNT(*) AS total FROM sc_payments GROUP BY status")
                statuses = {row["status"]: row["total"] for row in db.fetchall()}
                db.execute("""SELECT DATE(created_at) AS day,COALESCE(SUM(total_idr),0) AS revenue
                    FROM sc_payments WHERE status='PAID' AND created_at >= UTC_DATE() - INTERVAL 6 DAY
                    GROUP BY DATE(created_at) ORDER BY day""")
                daily = db.fetchall()
                db.execute("""SELECT p.id,p.total_idr,p.status,p.created_at,a.username AS customer
                    FROM sc_payments p JOIN sc_sessions s ON s.id=p.session_id
                    LEFT JOIN trolley_accounts a ON a.account_id=s.user_id
                    ORDER BY p.created_at DESC,p.id DESC LIMIT 5""")
                recent = db.fetchall()
            self.send_json(200, {"inventory": inventory, "sales": sales,
                                 "statuses": statuses, "daily": daily, "recent": recent})
            return
        if path == "/api/admin/payments":
            self.require_admin()
            query = parse_qs(urlparse(self.path).query)
            limit, page, selected_date, where, params = payment_filter(query)
            with shopping_cursor(self.server.catalog_password) as db:
                db.execute("""SELECT COUNT(*) AS records,
                    COALESCE(SUM(CASE WHEN p.status='PAID' THEN 1 ELSE 0 END),0) AS transactions,
                    COALESCE(SUM(CASE WHEN p.status='PAID' THEN p.total_idr ELSE 0 END),0) AS revenue
                    FROM sc_payments p""" + where, params)
                summary = dict(db.fetchone())
                db.execute("""
                    SELECT p.id,s.trolley_id,a.username AS customer,p.jumlah_barang,p.total_idr,
                           p.status,p.created_at,p.paid_at
                    FROM sc_payments p JOIN sc_sessions s ON s.id=p.session_id
                    LEFT JOIN trolley_accounts a ON a.account_id=s.user_id
                """ + where + " ORDER BY p.created_at DESC,p.id DESC LIMIT %s OFFSET %s",
                           params + [limit, (page - 1) * limit])
                payments = db.fetchall()
                if payments:
                    ids = [p["id"] for p in payments]
                    marks = ",".join(["%s"] * len(ids))
                    db.execute(f"SELECT payment_id,name,unit_price,quantity FROM sc_payment_items WHERE payment_id IN ({marks}) ORDER BY name", ids)
                    grouped = {}
                    for item in db.fetchall():
                        grouped.setdefault(item["payment_id"], []).append(dict(item))
                    payments = [dict(p, items=grouped.get(p["id"], [])) for p in payments]
            self.send_json(200, {"summary": summary, "payments": payments,
                                 "page": page, "limit": limit, "date": selected_date,
                                 "total_pages": max(1, (summary["records"] + limit - 1) // limit)})
            return
        if path == "/api/catalog":
            catalog_password = getattr(self.server, "catalog_password", None)
            if catalog_password is None:
                self.send_json(503, {"error": "Jalankan backend dengan opsi --mysql-catalog."})
                return
            try:
                with connect_mysql(catalog_password) as catalog, catalog.cursor(dictionary=True) as cursor:
                    cursor.execute("""
                        SELECT product_id, rfid_tag, product_name, price, stock
                        FROM PRODUCTS WHERE is_active=1 ORDER BY product_name, product_id
                    """)
                    products = cursor.fetchall()
                    for product in products:
                        if isinstance(product["price"], Decimal):
                            product["price"] = float(product["price"])
                        product["image_url"] = product_image_url(product["product_id"])
            except Error:
                self.send_json(503, {"error": "Katalog gagal dibaca. Periksa tunnel SSH dan login MySQL."})
                return
            self.send_json(200, products)
            return
        if identity["role"] != "user":
            self.send_json(403, {"error": "Belanja hanya tersedia untuk akun pelanggan."})
            return
        user_id = identity["customer_id"]
        if path.startswith("/api/payments/") and path.endswith("/status") and path.count("/") == 4:
            order_id = path.split("/")[3]
            self.send_json(200, midtrans_qris.payment_status(
                lambda: shopping_cursor(self.server.catalog_password), order_id, user_id))
            return
        with shopping_cursor(self.server.catalog_password) as db:
            if path == "/api/trolleys":
                db.execute("""
                    SELECT t.id, t.active_session IS NULL AS available, s.id AS my_session
                    FROM sc_trolleys t LEFT JOIN sc_sessions s ON s.id=t.active_session
                        AND s.user_id=%s AND s.state='OPEN'
                    WHERE t.is_active=1
                    ORDER BY t.id
                """, (user_id,))
                rows = db.fetchall()
                self.send_json(200, [dict(row) for row in rows])
            elif path == "/api/payments":
                db.execute("""
                    SELECT p.id, s.trolley_id, p.jumlah_barang, p.total_idr,
                           p.status, p.created_at, p.paid_at
                    FROM sc_payments p JOIN sc_sessions s ON s.id=p.session_id
                    WHERE s.user_id=%s ORDER BY p.created_at DESC, p.id DESC
                """, (user_id,))
                payments = db.fetchall()
                db.execute("""
                    SELECT i.* FROM sc_payment_items i JOIN sc_payments p ON p.id=i.payment_id
                    JOIN sc_sessions s ON s.id=p.session_id WHERE s.user_id=%s
                    ORDER BY i.name, i.unit_price
                """, (user_id,))
                items = db.fetchall()
                grouped = {}
                for item in items:
                    grouped.setdefault(item["payment_id"], []).append(dict(item))
                self.send_json(200, [dict(row, items=grouped.get(row["id"], [])) for row in payments])
            elif path == "/api/products":
                db.execute("""
                    SELECT product_id, product_name AS name, price AS price_idr, rfid_tag AS epc, stock
                    FROM PRODUCTS WHERE is_active=1 ORDER BY product_id
                """)
                rows = db.fetchall()
                self.send_json(200, [dict(row) for row in rows])
            elif path.startswith("/api/sessions/"):
                session_id = path.rsplit("/", 1)[-1]
                db.execute(
                    "SELECT id,trolley_id,state FROM sc_sessions WHERE id=%s AND user_id=%s",
                    (session_id, user_id))
                session = db.fetchone()
                if not session:
                    self.send_json(404, {"error": "Sesi tidak ditemukan"})
                    return
                summary = cart(db, session_id)
                db.execute("SELECT p.*, q.qr_url FROM sc_payments p LEFT JOIN sc_qris_orders q ON q.payment_id=p.id WHERE p.session_id=%s", (session_id,))
                self.send_json(200, dict(summary, session=session, payment=db.fetchone()))
            else:
                self.send_json(404, {"error": "Alamat API tidak ditemukan"})

    @handle_database_errors
    def do_POST(self):
        path = urlparse(self.path).path
        if path.startswith("/api/admin/products/") and path.endswith("/image"):
            self.require_admin()
        try:
            data = self.input_json()
        except (ValueError, json.JSONDecodeError):
            self.send_json(400, {"error": "JSON tidak valid"})
            return
        def cursor_factory():
            return shopping_cursor(self.server.catalog_password)

        if path == "/api/payment/webhook":
            self.send_json(200, midtrans_qris.webhook(cursor_factory, data))
            return
        if path == "/api/device/heartbeat":
            with shopping_cursor(self.server.catalog_password) as db:
                self.send_json(200, control_center.heartbeat(db, self.headers.get("X-Device-Token", ""), data))
            return
        if path == "/api/device/rfid/scan":
            if set(data) - {"trolley_id", "rfid_uid", "action"} or not isinstance(data.get("trolley_id"), str):
                raise ApiError(400, "Kirim trolley_id, rfid_uid, dan action opsional.")
            trolley_id = data["trolley_id"]
            if not re.fullmatch(r"TROLLEY-[0-9]{2,4}", trolley_id):
                raise ApiError(400, "ID troli tidak valid.")
            if "rfid_uid" not in data or not isinstance(data["rfid_uid"], str):
                raise ApiError(400, "rfid_uid tidak valid.")
            with shopping_cursor(self.server.catalog_password) as db:
                device = control_center.device_identity(db, self.headers.get("X-Device-Token", ""))
                if not device or device["component"] != "RFID" or device["device_id"] != trolley_id:
                    raise ApiError(401, "Token RFID untuk troli ini tidak valid.")
                if not control_center.enabled(db, "rfid_enabled"):
                    raise ApiError(503, "Pemindaian RFID sementara dinonaktifkan.")
                db.execute("SELECT active_session FROM sc_trolleys WHERE id=%s AND is_active=1", (trolley_id,))
                trolley = db.fetchone()
                if not trolley:
                    raise ApiError(404, "Troli tidak ditemukan.")
                if not trolley["active_session"]:
                    raise ApiError(409, "Belum ada sesi belanja pada troli ini.")
                db.execute("SELECT user_id FROM sc_sessions WHERE id=%s", (trolley["active_session"],))
                session = db.fetchone()
                if not session:
                    raise ApiError(409, "Sesi troli tidak valid.")
                event = {"rfid_uid": data["rfid_uid"], "action": data.get("action", "ADD")}
                summary = edit_cart(db, trolley["active_session"], session["user_id"], event)
                control_center.record_event(db, "RFID", "scan", trolley_id, event["action"])
            self.send_json(200, {"session_id": trolley["active_session"], **summary})
            return
        if path in ("/api/register", "/api/login"):
            registering = path == "/api/register"
            if len(LOGIN_FAILURES) > 4096:
                LOGIN_FAILURES.clear()
            login_key = (self.client_address[0], str(data.get("email") or data.get("username", ""))[:254].lower())
            now = time.monotonic()
            failures = [t for t in LOGIN_FAILURES.get(login_key, []) if now - t < LOGIN_WINDOW]
            if not registering and len(failures) >= LOGIN_LIMIT:
                self.send_json(429, {"error": "Terlalu banyak percobaan login. Coba lagi dalam 15 menit."})
                return
            try:
                email_login = not registering and "email" in data
                full_name = None
                if registering and "full_name" in data:
                    full_name = data.get("full_name")
                    if not isinstance(full_name, str) or not 2 <= len(full_name.strip()) <= 120:
                        raise ValueError("Enter a full name of 2?120 characters.")
                    full_name = full_name.strip()
                    # Preserve the unique legacy username while enabling email-based accounts.
                    data = dict(data, username="customer_" + secrets.token_hex(16))
                if email_login:
                    email = data.get("email")
                    password = data.get("password")
                    if not isinstance(email, str) or not 3 <= len(email.strip()) <= 254 or "@" not in email:
                        raise ValueError("Enter a valid email address.")
                    if not isinstance(password, str) or not 1 <= len(password) <= 128:
                        raise ValueError("Enter a valid password.")
                    username = email.strip().lower()
                else:
                    username, password = credentials(data, new=registering)
                with connect_mysql(self.server.catalog_password) as db:
                    if registering:
                        email, phone = contact_details(data)
                        account_id = insert_account(db, username, password, email=email, phone=phone, full_name=full_name)
                        self.send_json(201, {"message": "Akun pelanggan dibuat. Silakan masuk.", "account_id": account_id})
                        return
                    account = authenticate(db, username, password, by_email=email_login)
            except ValueError as error:
                self.send_json(400, {"error": str(error)})
                return
            except Error as error:
                if isinstance(error, IntegrityError) and error.errno == ER_DUP_ENTRY:
                    self.send_json(409, {"error": "Username atau email sudah terpakai."})
                else:
                    self.send_json(503, {"error": "Akun MySQL belum bisa diakses. Periksa tunnel, tabel trolley_accounts, dan hak akses database."})
                return
            if not account or account["role"] not in ("user", "admin", "super_admin"):
                failures.append(now)
                LOGIN_FAILURES[login_key] = failures
                self.send_json(401, {"error": "Username atau kata sandi salah."})
                return
            LOGIN_FAILURES.pop(login_key, None)
            token = secrets.token_urlsafe(32)
            role = account["role"]
            if len(TOKENS) > 4096:
                TOKENS.clear()
            TOKENS[token] = ({"account_id": account["account_id"],
                              "customer_id": account["account_id"] if role == "user" else None,
                              "role": role, "must_change_password": bool(account["must_change_password"])}, now + TOKEN_LIFETIME)
            self.send_json(200, {"token": token, "name": account.get("full_name") or account["username"], "role": role,
                                 "account_id": account["account_id"], "email": account["email"],
                                 "phone": account["phone"], "created_at": account["created_at"],
                                 "must_change_password": bool(account["must_change_password"]), "mysql_catalog": True})
            return
        identity = self.signed_in_user()
        if not identity:
            self.send_json(401, {"error": "Login terlebih dahulu"})
            return
        if path in ("/api/pairing/create", "/api/pairing/approve", "/api/pairing/take"):
            if identity.get("role") != "user":
                self.send_json(403, {"error": "Akun pelanggan diperlukan"})
                return
            try:
                if path == "/api/pairing/create":
                    self.send_json(201, PAIRINGS.create())
                elif path == "/api/pairing/approve":
                    PAIRINGS.approve(data.get("id"), data.get("phone_code"), identity)
                    self.send_json(200, {"approved": True})
                else:
                    paired = PAIRINGS.take(data.get("id"), data.get("device_code"))
                    if paired is None:
                        self.send_json(200, {"pending": True})
                    else:
                        delegated = secrets.token_urlsafe(32)
                        TOKENS[delegated] = (paired, time.monotonic() + TOKEN_LIFETIME)
                        self.send_json(200, {"pending": False, "token": delegated})
            except PairingError:
                self.send_json(400, {"error": "Pairing tidak valid, telah dipakai, atau kedaluwarsa"})
            return
        if path == "/api/account/change-password":
            current, new = data.get("current_password"), data.get("new_password")
            minimum = 12 if identity["role"] in ("admin", "super_admin") else 8
            if not isinstance(current, str) or not isinstance(new, str) or not minimum <= len(new) <= 128 or current == new:
                raise ApiError(400, f"Kata sandi baru harus berbeda dan minimal {minimum} karakter.")
            with shopping_cursor(self.server.catalog_password) as db:
                db.execute("SELECT password_hash FROM trolley_accounts WHERE account_id=%s FOR UPDATE", (identity["account_id"],))
                account = db.fetchone()
                if not account or not verify_password(account["password_hash"], current):
                    raise ApiError(401, "Kata sandi saat ini salah.")
                db.execute("UPDATE trolley_accounts SET password_hash=%s,must_change_password=0 WHERE account_id=%s",
                           (password_hash(new), identity["account_id"]))
                control_center.audit(db, identity, "account.password_change", identity["account_id"])
            for key, record in list(TOKENS.items()):
                if record[0].get("account_id") == identity["account_id"]:
                    TOKENS.pop(key, None)
            self.send_json(200, {"message": "Kata sandi diperbarui. Silakan masuk kembali."})
            return
        if path == "/api/logout":
            TOKENS.pop(self.headers["Authorization"].partition(" ")[2], None)
            self.send_json(200, {"message": "Sudah keluar."})
            return
        if path == "/api/super/settings":
            self.require_super_admin()
            if set(data) != {"key", "value"} or not isinstance(data["key"], str):
                raise ApiError(400, "Kirim key dan value pengaturan.")
            with shopping_cursor(self.server.catalog_password) as db:
                self.send_json(200, control_center.update_setting(db, identity, data["key"], data["value"]))
            return
        if path.startswith("/api/super/member-workspaces/") and path.count("/") == 4:
            self.require_super_admin()
            slug = path.rsplit("/", 1)[-1]
            with shopping_cursor(self.server.catalog_password) as db:
                self.send_json(200, member_workspaces.update_workspace(db, identity, slug, data))
            return
        if path == "/api/super/device-tokens":
            self.require_super_admin()
            with shopping_cursor(self.server.catalog_password) as db:
                self.send_json(201, control_center.issue_device_token(db, identity, data.get("component"), data.get("device_id")))
            return
        if path.startswith("/api/super/device-tokens/") and path.endswith("/revoke") and path.count("/") == 5:
            self.require_super_admin()
            with shopping_cursor(self.server.catalog_password) as db:
                self.send_json(200, control_center.revoke_device_token(db, identity, path.split("/")[4]))
            return
        if path.startswith("/api/super/accounts/") and path.endswith("/reset-password") and path.count("/") == 5:
            self.require_super_admin()
            target_id = path.split("/")[4]
            if not re.fullmatch(r"[0-9a-f-]{36}", target_id):
                raise ApiError(400, "ID akun tidak valid.")
            temporary = secrets.token_urlsafe(18)
            with shopping_cursor(self.server.catalog_password) as db:
                db.execute("SELECT username,role FROM trolley_accounts WHERE account_id=%s FOR UPDATE", (target_id,))
                target = db.fetchone()
                if not target:
                    raise ApiError(404, "Akun tidak ditemukan.")
                if target["role"] == "super_admin":
                    raise ApiError(403, "Kata sandi super admin hanya dapat diganti oleh pemilik akun.")
                db.execute("UPDATE trolley_accounts SET password_hash=%s,must_change_password=1 WHERE account_id=%s",
                           (password_hash(temporary), target_id))
                control_center.audit(db, identity, "account.password_reset", target_id, target["username"])
            for key, record in list(TOKENS.items()):
                if record[0].get("account_id") == target_id:
                    TOKENS.pop(key, None)
            self.send_json(200, {"account_id": target_id, "temporary_password": temporary,
                                 "message": "Password sementara hanya ditampilkan sekali. Pengguna wajib menggantinya."})
            return
        if path.startswith("/api/admin/products/") and path.endswith("/image") and path.count("/") == 5:
            self.require_admin()
            product_id = path.split("/")[4]
            if not product_id.isdigit() or int(product_id) < 1:
                raise ApiError(400, "ID produk tidak valid.")
            encoded = data.get("image_base64")
            if set(data) != {"image_base64"} or not isinstance(encoded, str) or len(encoded) > 2_700_000:
                raise ApiError(400, "Kirim gambar JPEG maksimal 2 MB.")
            try:
                raw = base64.b64decode(encoded, validate=True)
            except (ValueError, binascii.Error):
                raise ApiError(400, "Data gambar tidak valid.") from None
            if not 128 <= len(raw) <= 2_000_000 or not valid_jpeg(raw):
                raise ApiError(400, "Gambar harus JPEG valid maksimal 2 MB.")
            with shopping_cursor(self.server.catalog_password) as db:
                self.admin_product(db, int(product_id))
            temp_path = None
            try:
                IMAGE_DIR.mkdir(mode=0o750, exist_ok=True)
                fd, temp_path = tempfile.mkstemp(prefix="upload-", dir=IMAGE_DIR)
                with os.fdopen(fd, "wb") as target:
                    target.write(raw)
                os.chmod(temp_path, 0o640)
                os.replace(temp_path, IMAGE_DIR / f"{int(product_id)}.jpg")
            except OSError:
                raise ApiError(503, "Gambar belum dapat disimpan di server.") from None
            finally:
                if temp_path and os.path.exists(temp_path):
                    os.unlink(temp_path)
            self.send_json(200, {"product_id": int(product_id), "image_url": product_image_url(product_id)})
            return
        if path == "/api/admin/products":
            self.require_admin()
            name = data.get("product_name")
            tag = data.get("rfid_tag")
            price = data.get("price")
            stock = data.get("stock")
            if not isinstance(name, str) or not 1 <= len(name.strip()) <= 100 or not isinstance(tag, str) or not 1 <= len(tag.strip()) <= 50:
                raise ApiError(400, "Nama produk dan tag RFID wajib diisi sesuai batas panjang.")
            if type(price) is not int or not 1 <= price <= 2147483647 or type(stock) is not int or not 0 <= stock <= 2147483647:
                raise ApiError(400, "Harga dan stok harus berupa bilangan bulat yang valid.")
            try:
                with shopping_cursor(self.server.catalog_password) as db:
                    db.execute("INSERT INTO PRODUCTS(rfid_tag,product_name,price,stock) VALUES(%s,%s,%s,%s)", (tag.strip(),name.strip(),price,stock))
                    product = self.admin_product(db, db.lastrowid)
            except IntegrityError as error:
                if error.errno == ER_DUP_ENTRY:
                    raise ApiError(409, "Tag RFID sudah dipakai.") from error
                raise
            self.send_json(201, product)
            return
        if path.startswith("/api/trolleys/") and path.count("/") == 4 and path.endswith("/reset"):
            self.require_admin()
            with shopping_cursor(self.server.catalog_password) as db:
                result = reset_trolley(db, path.split("/")[3], data.get("session_id"), midtrans_qris.close_order)
                control_center.record_event(db, "TROLLEY", "session.reset", result["trolley_id"])
            self.send_json(200, result)
            return
        if identity["role"] != "user":
            self.send_json(403, {"error": "Belanja hanya tersedia untuk akun pelanggan."})
            return
        user_id = identity["customer_id"]
        if path.startswith("/api/trolleys/") and path.endswith("/sessions"):
            trolley_id = path.split("/")[-2]
            session_id = secrets.token_hex(16)
            with shopping_cursor(self.server.catalog_password) as db:
                if not control_center.enabled(db, "trolley_sessions_enabled"):
                    raise ApiError(503, "Pembukaan sesi troli sedang dinonaktifkan.")
                db.execute("SELECT active_session FROM sc_trolleys WHERE id=%s AND is_active=1 FOR UPDATE",
                           (trolley_id,))
                trolley = db.fetchone()
                if not trolley:
                    self.send_json(404, {"error": "Nomor troli tidak dikenal"})
                    return
                if trolley["active_session"]:
                    self.send_json(409, {"error": "Troli sedang dipakai"})
                    return
                db.execute("INSERT INTO sc_sessions VALUES(%s,%s,%s,'OPEN')",
                           (session_id, user_id, trolley_id))
                db.execute("UPDATE sc_trolleys SET active_session=%s WHERE id=%s",
                           (session_id, trolley_id))
                control_center.record_event(db, "TROLLEY", "session.open", trolley_id)
            self.send_json(201, {"session_id": session_id, "trolley_id": trolley_id,
                                 "status": "OPEN"})
            return
        if path == "/api/checkout":
            sid = data.get("session_id")
            if not isinstance(sid, str) or not sid or len(sid) > 64:
                raise ApiError(400, "Kirim session_id dari sesi belanja.")
            with shopping_cursor(self.server.catalog_password) as db:
                if not control_center.enabled(db, "app_checkout_enabled"):
                    raise ApiError(503, "Checkout sementara dinonaktifkan.")
            payment = midtrans_qris.checkout(cursor_factory, sid, user_id)
            with shopping_cursor(self.server.catalog_password) as db:
                control_center.record_event(db, "APP", "checkout", None, payment["id"])
            self.send_json(200, payment)
            return
        parts = path.strip("/").split("/")
        if len(parts) == 4 and parts[:2] == ["api", "sessions"]:
            session_id, action = parts[2:]
            if action == "payments":
                with shopping_cursor(self.server.catalog_password) as db:
                    if not control_center.enabled(db, "app_checkout_enabled"):
                        raise ApiError(503, "Checkout sementara dinonaktifkan.")
                self.send_json(200, midtrans_qris.checkout(cursor_factory, session_id, user_id, data))
                return
            with shopping_cursor(self.server.catalog_password) as db:
                if action == "checkout":
                    session_for_update(db, session_id, user_id)
                    summary = cart(db, session_id)
                    result = {"session_id": session_id, "jumlah_barang": len(summary["items"]),
                              "total_idr": summary["total_idr"]}
                elif action == "close":
                    result = close_session(db, session_for_update(db, session_id, user_id), midtrans_qris.close_order)
                    control_center.record_event(db, "TROLLEY", "session.close", result["trolley_id"])
                elif action in ("cart", "events"):
                    rfid_event = "rfid_uid" in data or "epc" in data
                    if rfid_event and not control_center.enabled(db, "rfid_enabled"):
                        raise ApiError(503, "Pemindaian RFID sementara dinonaktifkan.")
                    result = edit_cart(db, session_id, user_id, data)
                    if rfid_event:
                        control_center.record_event(db, "RFID", "scan", session_id, str(data.get("action", "ADD"))[:20])
                else:
                    raise ApiError(404, "Alamat API tidak ditemukan.")
            self.send_json(200, result)
            return
        self.send_json(404, {"error": "Alamat API tidak ditemukan"})

    def log_message(self, fmt, *args):
        print("Permintaan lokal:", fmt % args)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8000)
    parser.add_argument("--aktifkan", action="store_true", help="Siapkan tabel serta admin pertama saat menjalankan backend.")
    parser.add_argument("--mysql-catalog", action="store_true", help="Kompatibilitas perintah lama. Akun dan katalog selalu memakai MySQL.")
    args = parser.parse_args()
    port = args.port
    password = app_password()
    try:
        with connect_mysql(password) as catalog, catalog.cursor() as cursor:
            if args.aktifkan:
                try:
                    cursor.execute("SELECT 1 FROM trolley_accounts WHERE role='admin' LIMIT 1")
                    has_admin = bool(cursor.fetchall())
                except Error as error:
                    if error.errno != ER_NO_SUCH_TABLE:
                        raise
                    cursor.execute(SCHEMA)
                    has_admin = False
                if not has_admin:
                    prompt_admin(catalog)
            cursor.execute("SELECT account_id,username,email,phone,created_at,must_change_password,password_hash,role FROM trolley_accounts LIMIT 0")
            cursor.fetchall()
            cursor.execute("SELECT setting_key,setting_value FROM sc_system_settings LIMIT 0")
            cursor.fetchall()
            cursor.execute("SELECT id FROM sc_device_tokens LIMIT 0")
            cursor.fetchall()
            cursor.execute("SELECT id FROM sc_component_events LIMIT 0")
            cursor.fetchall()
            cursor.execute("SELECT id FROM sc_audit_log LIMIT 0")
            cursor.fetchall()
            cursor.execute("SELECT product_id,rfid_tag,product_name,price,stock FROM PRODUCTS LIMIT 0")
            cursor.fetchall()
            cursor.execute("SELECT c.product_id,q.qr_url,q.attempts,i.quantity FROM sc_catalog_cart c, sc_qris_orders q, sc_qris_items i LIMIT 0")
            cursor.fetchall()
            cursor.execute("SELECT name FROM sc_migrations WHERE name='belanja_v1'")
            if cursor.fetchone() is None:
                parser.exit(1, "Jalankan migrasi_belanja.py sebelum memulai backend.\n")
    except ValueError as error:
        parser.exit(1, f"{error}\n")
    except Error as error:
        parser.exit(1, f"Gagal membuka MySQL: {error}\nPeriksa koneksi, hak akses, dan penerapan SQL migrasi 01, 02, dan 03.\n")
    with ThreadingHTTPServer(("127.0.0.1", port), Api) as server:
        print(f"Backend latihan berjalan di http://127.0.0.1:{port}")
        server.catalog_password = password
        server.serve_forever()
