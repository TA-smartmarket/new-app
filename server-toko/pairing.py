"""Short-lived, single-use account pairing; no password is encoded in a QR."""
import hashlib
import secrets
import threading
import time


class PairingError(Exception):
    pass


class PairingStore:
    def __init__(self, lifetime=120, clock=time.monotonic, limit=256):
        self.lifetime, self.clock, self.limit = lifetime, clock, limit
        self._entries = {}
        self._lock = threading.Lock()

    def _prune(self, now):
        self._entries = {key: item for key, item in self._entries.items() if item['expires'] > now}

    @staticmethod
    def _digest(value):
        return hashlib.sha256(value.encode('ascii')).digest()

    def create(self):
        with self._lock:
            now = self.clock()
            self._prune(now)
            if len(self._entries) >= self.limit:
                raise PairingError('Too many pending pairing requests')
            pair_id, phone_code, device_code = (secrets.token_urlsafe(32) for _ in range(3))
            self._entries[pair_id] = {'phone': self._digest(phone_code), 'device': self._digest(device_code), 'expires': now + self.lifetime, 'identity': None}
            return {'id': pair_id, 'phone_code': phone_code, 'device_code': device_code, 'expires_in': self.lifetime}

    def approve(self, pair_id, phone_code, identity):
        with self._lock:
            self._prune(self.clock())
            item = self._entries.get(pair_id) if isinstance(pair_id, str) else None
            if not item or not isinstance(phone_code, str) or not phone_code.isascii() or not secrets.compare_digest(item['phone'], self._digest(phone_code)):
                raise PairingError('Invalid or expired pairing request')
            if item['identity'] is not None:
                raise PairingError('Pairing request already approved')
            if not isinstance(identity, dict) or identity.get('role') != 'user' or not identity.get('customer_id'):
                raise PairingError('Customer account required')
            item['identity'] = dict(identity)

    def take(self, pair_id, device_code):
        with self._lock:
            self._prune(self.clock())
            item = self._entries.get(pair_id) if isinstance(pair_id, str) else None
            if not item or not isinstance(device_code, str) or not device_code.isascii() or not secrets.compare_digest(item['device'], self._digest(device_code)):
                raise PairingError('Invalid or expired pairing request')
            if item['identity'] is None:
                return None
            del self._entries[pair_id]
            return item['identity']
