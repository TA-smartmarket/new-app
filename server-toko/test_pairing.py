import unittest

from pairing import PairingError, PairingStore


class PairingTests(unittest.TestCase):
    def setUp(self):
        self.now = 100
        self.store = PairingStore(lifetime=5, clock=lambda: self.now)
        self.request = self.store.create()
        self.identity = {'role': 'user', 'customer_id': 7}

    def test_two_secrets_and_single_use(self):
        p = self.request
        self.assertIsNone(self.store.take(p['id'], p['device_code']))
        with self.assertRaises(PairingError):
            self.store.approve(p['id'], p['device_code'], self.identity)
        self.store.approve(p['id'], p['phone_code'], self.identity)
        with self.assertRaises(PairingError):
            self.store.approve(p['id'], p['phone_code'], self.identity)
        with self.assertRaises(PairingError):
            self.store.take(p['id'], p['phone_code'])
        self.assertEqual(self.store.take(p['id'], p['device_code']), self.identity)
        with self.assertRaises(PairingError):
            self.store.take(p['id'], p['device_code'])

    def test_expiry_and_role(self):
        p = self.request
        with self.assertRaises(PairingError):
            self.store.approve(p['id'], p['phone_code'], {'role': 'admin'})
        self.now += 5
        with self.assertRaises(PairingError):
            self.store.approve(p['id'], p['phone_code'], self.identity)


if __name__ == '__main__':
    unittest.main()
