"""Integration check for pairing routes without touching the shop database."""
import json
import threading
import time
import unittest
from http.server import ThreadingHTTPServer
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import app


class PairingApiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(('127.0.0.1', 0), app.Api)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.url = 'http://127.0.0.1:%d' % cls.server.server_port

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def post(self, path, token, payload):
        req = Request(self.url + path, data=json.dumps(payload).encode(), headers={'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json'})
        with urlopen(req, timeout=3) as response:
            return json.load(response)

    def test_pair_is_authenticated_single_use_and_has_separate_secrets(self):
        now = time.monotonic()
        app.TOKENS['device'] = ({'role': 'user', 'customer_id': 1}, now + 60)
        app.TOKENS['phone'] = ({'role': 'user', 'customer_id': 2}, now + 60)
        app.TOKENS['admin'] = ({'role': 'admin', 'customer_id': None}, now + 60)
        pair = self.post('/api/pairing/create', 'device', {})
        self.assertTrue(self.post('/api/pairing/take', 'device', {'id': pair['id'], 'device_code': pair['device_code']})['pending'])
        with self.assertRaises(HTTPError):
            self.post('/api/pairing/approve', 'admin', {'id': pair['id'], 'phone_code': pair['phone_code']})
        self.post('/api/pairing/approve', 'phone', {'id': pair['id'], 'phone_code': pair['phone_code']})
        with self.assertRaises(HTTPError):
            self.post('/api/pairing/take', 'device', {'id': pair['id'], 'device_code': pair['phone_code']})
        result = self.post('/api/pairing/take', 'device', {'id': pair['id'], 'device_code': pair['device_code']})
        self.assertEqual(app.TOKENS[result['token']][0]['customer_id'], 2)
        with self.assertRaises(HTTPError):
            self.post('/api/pairing/take', 'device', {'id': pair['id'], 'device_code': pair['device_code']})


if __name__ == '__main__':
    unittest.main()
