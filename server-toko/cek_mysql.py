import argparse
import os
from getpass import getpass
from pathlib import Path

import mysql.connector

try:
    import pywintypes
    import win32cred
except ImportError:
    win32cred = None


CREDENTIAL_TARGET = "Smart Trolley/smart_market/smart_market_app"


def app_password():
    if os.environ.get("SMART_TROLLEY_MYSQL_PASSWORD"):
        return os.environ["SMART_TROLLEY_MYSQL_PASSWORD"]
    password_file = os.environ.get("SMART_TROLLEY_PASSWORD_FILE")
    if password_file:
        return Path(password_file).read_text(encoding="utf-8").rstrip("\r\n")
    if win32cred is not None:
        try:
            entry = win32cred.CredRead(CREDENTIAL_TARGET, win32cred.CRED_TYPE_GENERIC)
        except pywintypes.error as error:
            if error.winerror != 1168:  # ERROR_NOT_FOUND
                raise SystemExit("Gagal membaca Windows Credential Manager.") from error
        else:
            return entry["CredentialBlob"].decode("utf-16-le")
    return getpass("Password MySQL smart_market_app: ")


def connect_mysql(password, user=None):
    return mysql.connector.connect(
        host=os.environ.get("SMART_TROLLEY_MYSQL_HOST","127.0.0.1"), port=int(os.environ.get("SMART_TROLLEY_MYSQL_PORT", "3307")), database=os.environ.get("SMART_TROLLEY_MYSQL_DATABASE","smart_market"),
        user=user or os.environ.get("SMART_TROLLEY_MYSQL_USER","smart_market_app"), password=password, connection_timeout=5,
    )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--simpan-password", action="store_true",
                        help="Uji lalu simpan password smart_market_app di Windows Credential Manager.")
    args = parser.parse_args()
    if args.simpan_password and win32cred is None:
        parser.exit(1, "Fitur simpan memerlukan Windows dan paket pywin32.\n")
    password = getpass("Password MySQL smart_market_app: ") if args.simpan_password else app_password()
    try:
        with connect_mysql(password) as db, db.cursor() as cursor:
            cursor.execute("SELECT DATABASE(), CURRENT_USER()")
            database, account = cursor.fetchone()
            print(f"Terhubung ke {database} sebagai {account}")
            if args.simpan_password:
                try:
                    win32cred.CredWrite({
                        "Type": win32cred.CRED_TYPE_GENERIC,
                        "TargetName": CREDENTIAL_TARGET,
                        "UserName": "smart_market_app",
                        "CredentialBlob": password.encode("utf-16-le"),
                        "Persist": win32cred.CRED_PERSIST_LOCAL_MACHINE,
                    }, 0)
                except pywintypes.error as error:
                    raise SystemExit("Login berhasil, tetapi Windows gagal menyimpan password.") from error
                print("Password tersimpan di Windows Credential Manager untuk akun Windows ini.")
                return
            cursor.execute("SHOW TABLES")
            for (table,) in cursor.fetchall():
                print(f"  {table}")
    except mysql.connector.Error as error:
        raise SystemExit(f"Gagal terhubung atau membaca tabel: {error}") from None


if __name__ == "__main__":
    main()
