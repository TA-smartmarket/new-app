# PENJELASAN FILE: Pengaturan backend, termasuk alamat basis data dan batas waktu status troli.
"""Pengaturan aplikasi yang diambil dari variabel lingkungan."""
from __future__ import annotations

import os

from dotenv import load_dotenv

load_dotenv()

# MySQL digunakan melalui SQLAlchemy; SQLite hanya digunakan untuk pengujian.
DATABASE_URL: str = os.getenv(
    "DATABASE_URL",
    "mysql+pymysql://root:@127.0.0.1:3306/smartmarket",
)
SECRET_KEY: str = os.getenv("SECRET_KEY", "change-me-to-a-long-random-string")
ALGORITHM: str = "HS256"
ACCESS_TOKEN_EXPIRE_MINUTES: int = int(os.getenv("ACCESS_TOKEN_EXPIRE_MINUTES", "60"))

# Status troli dianggap usang setelah jumlah detik ini tanpa pembaruan.
STALE_AFTER_SECONDS: int = int(os.getenv("STALE_AFTER_SECONDS", "60"))
