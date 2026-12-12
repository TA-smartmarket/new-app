# PENJELASAN FILE: Fungsi untuk mengamankan kata sandi serta membuat dan membaca token autentikasi.
"""Fungsi hash kata sandi dengan pbkdf2 dan pengelolaan token JWT."""
from __future__ import annotations

import base64
import hashlib
import hmac
import os
import uuid
from datetime import datetime, timedelta, timezone

import jwt

from . import config

# PBKDF2-HMAC-SHA256, 200 ribu iterasi, dengan salt acak untuk setiap pengguna.
_PBKDF2_ITERATIONS = 200_000
_SALT_BYTES = 16
_HASH_BYTES = 32


# Mengubah kata sandi menjadi bentuk hash dengan salt sebelum disimpan.
def hash_password(password: str) -> str:
    salt = os.urandom(_SALT_BYTES)
    digest = hashlib.pbkdf2_hmac(
        "sha256", password.encode("utf-8"), salt, _PBKDF2_ITERATIONS, _HASH_BYTES
    )
    return (
        "pbkdf2_sha256$"
        f"{_PBKDF2_ITERATIONS}$"
        f"{base64.urlsafe_b64encode(salt).decode('ascii')}$"
        f"{base64.urlsafe_b64encode(digest).decode('ascii')}"
    )


# Memeriksa apakah kata sandi cocok dengan hash yang tersimpan.
def verify_password(password: str, stored: str) -> bool:
    try:
        algo, iterations, salt_b64, digest_b64 = stored.split("$")
        if algo != "pbkdf2_sha256":
            return False
        salt = base64.urlsafe_b64decode(salt_b64.encode("ascii"))
        expected = base64.urlsafe_b64decode(digest_b64.encode("ascii"))
        digest = hashlib.pbkdf2_hmac(
            "sha256", password.encode("utf-8"), salt, int(iterations), len(expected)
        )
        return hmac.compare_digest(digest, expected)
    except (ValueError, TypeError):
        return False


# Membuat token akses untuk mengenali pengguna pada permintaan berikutnya.
def create_access_token(subject: str) -> str:
    now = datetime.now(timezone.utc)
    payload = {
        "sub": subject,
        "iat": now,
        "exp": now + timedelta(minutes=config.ACCESS_TOKEN_EXPIRE_MINUTES),
    }
    return jwt.encode(payload, config.SECRET_KEY, algorithm=config.ALGORITHM)


# Memeriksa token dan mengambil ID pengguna jika token masih valid.
def decode_access_token(token: str) -> str | None:
    """Mengembalikan ID pengguna, atau None jika token tidak valid atau kedaluwarsa."""
    try:
        payload = jwt.decode(token, config.SECRET_KEY, algorithms=[config.ALGORITHM])
    except jwt.PyJWTError:
        return None
    subject = payload.get("sub")
    if not isinstance(subject, str):
        return None
    return subject
