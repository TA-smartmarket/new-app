"""Salin satu snapshot SQLite ke tabel belanja MySQL yang masih kosong."""
import argparse
import sqlite3
from contextlib import closing
from getpass import getpass
from pathlib import Path

from mysql.connector import Error

from cek_mysql import connect_mysql


def migrate(source, target):
    source.execute("BEGIN")
    if source.execute("PRAGMA foreign_key_check").fetchone():
        raise ValueError("Referensi baris SQLite bermasalah. Periksa sumber sebelum migrasi.")

    payments = {row[1] for row in source.execute("PRAGMA table_info(payments)")}
    jobs = [
        ("sc_trolleys", "id,active_session", "SELECT id,active_session FROM trolleys"),
        ("sc_sessions", "id,user_id,trolley_id,state", """
            SELECT s.id, CASE WHEN u.email LIKE 'mysql:%' THEN substr(u.email,7)
                              ELSE 'legacy:' || u.id END, s.trolley_id,s.state
            FROM sessions s JOIN users u ON u.id=s.user_id"""),
        ("sc_legacy_products", "id,sku,name,price_idr", "SELECT id,sku,name,price_idr FROM products"),
        ("sc_units", "epc,product_id,held_by", "SELECT epc,product_id,held_by FROM units"),
        ("sc_cart_items", "session_id,epc", "SELECT session_id,epc FROM cart_items"),
    ]
    if payments:
        timestamp = "paid_at" if "paid_at" in payments else "NULL"
        jobs.append(("sc_payments", "id,session_id,jumlah_barang,total_idr,status,created_at,paid_at",
                     f"SELECT id,session_id,jumlah_barang,total_idr,status,created_at,{timestamp} FROM payments"))
    if source.execute("SELECT 1 FROM sqlite_master WHERE type='table' AND name='payment_items'").fetchone():
        jobs.append(("sc_payment_items", "payment_id,name,unit_price,quantity",
                     "SELECT payment_id,name,unit_price,quantity FROM payment_items"))

    invalid = source.execute("""
        SELECT t.id FROM trolleys t LEFT JOIN sessions s ON t.active_session=s.id
        WHERE t.active_session IS NOT NULL AND (s.id IS NULL OR s.state<>'OPEN' OR s.trolley_id<>t.id)
        UNION ALL SELECT s.id FROM sessions s JOIN trolleys t ON s.trolley_id=t.id
        WHERE s.state='OPEN' AND t.active_session IS NOT s.id
        UNION ALL SELECT epc FROM cart_items c WHERE NOT EXISTS
        (SELECT 1 FROM units u WHERE u.epc=c.epc AND u.held_by=c.session_id)
        UNION ALL SELECT epc FROM units u WHERE held_by IS NOT NULL AND NOT EXISTS
        (SELECT 1 FROM cart_items c WHERE c.epc=u.epc AND c.session_id=u.held_by)
        LIMIT 1
    """).fetchone()
    if invalid:
        raise ValueError("Pemilik troli atau EPC di SQLite tidak konsisten. Tidak ada data yang diimpor.")

    counts = {}
    with target.cursor(buffered=True) as cursor:
        # The unique marker serializes importers and is visible only after commit.
        cursor.execute("SELECT name FROM sc_migrations WHERE name='belanja_v1'")
        if cursor.fetchone():
            print("Migrasi sudah selesai sebelumnya. Sumber ini tidak digabung atau disalin ulang.")
            return
        cursor.execute("INSERT INTO sc_migrations(name) VALUES ('belanja_v1')")
        for table in ("sc_trolleys","sc_sessions","sc_legacy_products","sc_units",
                      "sc_cart_items","sc_payments","sc_payment_items"):
            cursor.execute(f"SELECT 1 FROM {table} LIMIT 1")
            if cursor.fetchone():
                raise ValueError(f"{table} sudah berisi data tanpa penanda migrasi. Impor dibatalkan.")
        for table, columns, query in jobs:
            placeholders = ",".join(["%s"] * len(columns.split(",")))
            rows = source.execute(query)
            count = 0
            while batch := rows.fetchmany(500):
                cursor.executemany(f"INSERT INTO {table} ({columns}) VALUES ({placeholders})", batch)
                count += len(batch)
            cursor.execute(f"SELECT COUNT(*) FROM {table}")
            if cursor.fetchone()[0] != count:
                raise ValueError(f"Jumlah baris {table} tidak cocok.")
            counts[table] = count
    target.commit()
    for table, count in counts.items():
        print(f"{table}: {count} baris")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("sqlite", type=Path, help="File SQLite dari backend yang dijadikan sumber.")
    parser.add_argument("--user", required=True, help="Akun MySQL pengelola untuk impor.")
    args = parser.parse_args()
    try:
        with closing(sqlite3.connect(args.sqlite.resolve().as_uri()+"?mode=ro", uri=True)) as source:
            with connect_mysql(getpass("Password MySQL pengelola: "), user=args.user) as target:
                migrate(source, target)
    except (Error, sqlite3.Error, ValueError) as error:
        raise SystemExit(f"Migrasi gagal: {error}") from None

