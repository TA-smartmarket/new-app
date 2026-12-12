# PENJELASAN FILE: Membuat koneksi basis data dan menyediakan sesi untuk permintaan backend.
"""Pengaturan mesin dan sesi basis data.

``DATABASE_URL`` bawaan menunjuk ke MySQL/MariaDB. Untuk tes, variabel ini
dapat diarahkan ke SQLite (lihat ``tests/conftest.py``). SQLite membutuhkan
``connect_args`` agar dapat diakses dari beberapa thread.
"""
from __future__ import annotations

from sqlalchemy import create_engine
from sqlalchemy.orm import DeclarativeBase, sessionmaker

from . import config


class Base(DeclarativeBase):
    pass


_connect_args: dict = {}
if config.DATABASE_URL.startswith("sqlite"):
    _connect_args = {"check_same_thread": False}

engine = create_engine(
    config.DATABASE_URL,
    connect_args=_connect_args,
    pool_pre_ping=True,
)

SessionLocal = sessionmaker(bind=engine, autoflush=False, autocommit=False)


# Membuka sesi basis data untuk satu permintaan dan menutupnya setelah selesai.
def get_db():
    """Komponen FastAPI yang menyediakan sesi basis data sesuai kebutuhan."""
    db = SessionLocal()
    try:
        yield db
    finally:
        db.close()
