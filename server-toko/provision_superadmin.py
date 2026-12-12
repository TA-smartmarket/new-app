"""Run once on VPS as root; displays the initial password one time."""
import secrets
import sys
from pathlib import Path
from uuid import uuid4

import mysql.connector

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from akun_mysql import password_hash


def main():
    with mysql.connector.connect(user="root", unix_socket="/var/run/mysqld/mysqld.sock", database="smart_market") as db:
        cursor = db.cursor()
        cursor.execute("SELECT account_id FROM trolley_accounts WHERE username=%s", ("smart_market",))
        if cursor.fetchone():
            print("Akun smart_market sudah tersedia; tidak diubah.")
            return
        initial_password = secrets.token_urlsafe(24)
        cursor.execute("""INSERT INTO trolley_accounts
            (account_id,username,password_hash,role,must_change_password)
            VALUES (%s,%s,%s,'super_admin',1)""",
            (str(uuid4()), "smart_market", password_hash(initial_password)))
        db.commit()
        print("Username: smart_market")
        print("Password awal (wajib diganti): " + initial_password)


if __name__ == "__main__":
    main()
