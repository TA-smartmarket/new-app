import argparse
import hashlib
import hmac
import re
import secrets
from getpass import getpass
from uuid import uuid4

from mysql.connector import Error, IntegrityError
from mysql.connector.errorcode import ER_DUP_ENTRY

from cek_mysql import connect_mysql


SCHEMA = """
CREATE TABLE IF NOT EXISTS trolley_accounts (
    account_id CHAR(36) CHARACTER SET ascii PRIMARY KEY,
    username VARCHAR(80) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL UNIQUE,
    password_hash VARCHAR(160) CHARACTER SET ascii NOT NULL,
    role ENUM('user', 'admin') NOT NULL DEFAULT 'user'
) ENGINE=InnoDB
"""


def credentials(data, *, new):
    username = data.get("username")
    password = data.get("password")
    if not isinstance(username, str) or not re.fullmatch(r"[a-zA-Z0-9_.@-]{3,80}", username.strip()):
        raise ValueError("Gunakan username 3–80 karakter dengan huruf, angka, titik, @, garis bawah, atau tanda hubung.")
    if not isinstance(password, str) or not 1 <= len(password) <= 128:
        raise ValueError("Masukkan kata sandi hingga 128 karakter.")
    if new and len(password) < 8:
        raise ValueError("Gunakan kata sandi minimal 8 karakter.")
    return username.strip().lower(), password


def password_digest(password, salt):
    return hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 600_000).hex()


def insert_account(db, username, password, *, admin=False):
    salt = secrets.token_bytes(16)
    stored_hash = salt.hex() + ":" + password_digest(password, salt)
    values = (str(uuid4()), username, stored_hash)
    with db.cursor() as cursor:
        if admin:
            cursor.execute("INSERT INTO trolley_accounts (account_id,username,password_hash,role) VALUES (%s,%s,%s,'admin')", values)
        else:
            cursor.execute("INSERT INTO trolley_accounts (account_id,username,password_hash) VALUES (%s,%s,%s)", values)
    db.commit()


def authenticate(db, username, password):
    with db.cursor(dictionary=True) as cursor:
        cursor.execute("SELECT account_id,username,password_hash,role FROM trolley_accounts WHERE username=%s", (username,))
        account = cursor.fetchone()
    stored = account.pop("password_hash") if account else "00" * 16 + ":" + "00" * 32
    salt, expected = stored.split(":", 1)
    if hmac.compare_digest(password_digest(password, bytes.fromhex(salt)), expected):
        return account
    return None


def prompt_admin(db):
    username, password = credentials({
        "username": input("Username admin web baru: "),
        "password": getpass("Kata sandi admin web baru (minimal 8 karakter): "),
    }, new=True)
    if password != getpass("Ulangi kata sandi admin web: "):
        raise ValueError("Konfirmasi kata sandi berbeda.")
    insert_account(db, username, password, admin=True)
    print(f"Akun admin {username} sudah tersimpan di smart_market.trolley_accounts.")


def provision(setup_access=False):
    db_user = input("Username pengelola MySQL: ").strip()
    if not db_user:
        raise ValueError("Masukkan username pengelola database.")
    db_password = getpass(f"Password MySQL {db_user}: ")
    with connect_mysql(db_password, user=db_user) as db:
        with db.cursor() as cursor:
            cursor.execute(SCHEMA)
            if setup_access:
                cursor.execute("""
                    GRANT INSERT (account_id, username, password_hash)
                    ON smart_market.trolley_accounts TO 'smart_market_app'@'localhost'
                """)
                cursor.execute("SELECT 1 FROM trolley_accounts WHERE role='admin' LIMIT 1")
                if cursor.fetchall():
                    print("Akses pendaftaran pelanggan siap. Admin web sudah tersedia.")
                    return
        prompt_admin(db)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--siapkan-akses", action="store_true",
                        help="Siapkan tabel akun, izin pendaftaran pelanggan, dan admin web pertama.")
    args = parser.parse_args()
    try:
        provision(args.siapkan_akses)
    except IntegrityError as error:
        if error.errno == ER_DUP_ENTRY:
            raise SystemExit("Username sudah terpakai. Pilih username admin lain.") from None
        raise SystemExit(f"Gagal menyimpan admin: {error}") from None
    except (Error, ValueError) as error:
        raise SystemExit(str(error)) from None
