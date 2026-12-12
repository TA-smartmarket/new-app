# PENJELASAN FILE: Menyiapkan basis data SQLite dan data awal yang terpisah untuk pengujian backend.
"""Persiapan pytest: basis data SQLite dan produk awal yang terpisah untuk setiap tes."""
from __future__ import annotations

import os
import pathlib

# Atur SEBELUM mengimpor modul aplikasi agar terbaca oleh db.py dan config.py.
TEST_DB = pathlib.Path(__file__).parent / "smartmarket_test.db"
os.environ["DATABASE_URL"] = f"sqlite+pysqlite:///{TEST_DB.as_posix()}"
os.environ["SECRET_KEY"] = "test-secret-key-not-for-production"

import pytest
from fastapi.testclient import TestClient

from app.db import Base, SessionLocal, engine
from app.main import app
from app.seed import seed_products


# Mengosongkan dan membuat ulang basis data pengujian beserta produk awal.
def reset_db() -> None:
    Base.metadata.drop_all(bind=engine)
    Base.metadata.create_all(bind=engine)
    db = SessionLocal()
    try:
        seed_products(db)
    finally:
        db.close()


@pytest.fixture(autouse=True)
# Menyiapkan basis data bersih sebelum dan setelah setiap tes.
def _clean_db():
    reset_db()
    yield
    reset_db()


@pytest.fixture()
# Menyediakan klien untuk mengirim permintaan tes ke aplikasi backend.
def client():
    return TestClient(app)


@pytest.fixture()
# Menyediakan informasi autentikasi untuk tes yang memerlukannya.
def auth_headers(client):
    """Daftarkan pengguna sementara dan kembalikan header Authorization miliknya."""

    # Mendaftarkan pengguna tes dan menyiapkan token untuk permintaan tes.
    def _login(email: str = "tester@example.com", password: str = "password123") -> dict:
        resp = client.post(
            "/api/v1/auth/register",
            json={"name": "Tester", "email": email, "password": password},
        )
        assert resp.status_code == 201, resp.text
        token = resp.json()["access_token"]
        return {"Authorization": f"Bearer {token}"}

    return _login
