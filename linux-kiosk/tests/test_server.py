import importlib.util
import json
import os
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

spec = importlib.util.spec_from_file_location('kiosk_server', Path(__file__).resolve().parents[1] / 'server.py')
kiosk = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = kiosk
spec.loader.exec_module(kiosk)


class UwbHandler(BaseHTTPRequestHandler):
    missing_position = False
    scene_version = 1
    missing_scene = False
    def do_GET(self):
        if self.path.endswith('/map'):
            data = json.dumps({'width_m': 9, 'height_m': 6, 'frame_id': 'smart_market_map', 'map_id': 'test-map', 'map_version': 1}).encode()
        elif self.path.endswith('/position'):
            if self.missing_position:
                self.send_error(404)
                return
            data = json.dumps({'valid': True, 'timestamp_ms': 123, 'position': {'x_m': 1, 'y_m': 2}}).encode()
        elif self.path.endswith('/scene'):
            if self.missing_scene:
                self.send_error(503)
                return
            data = json.dumps({'frame_id': 'smart_market_map', 'map_id': 'test-map', 'map_version': self.scene_version, 'scene': {'obstacles': [{'x': 2, 'y': 3, 'sx': 1, 'sy': 2, 'rot': 0}]}}).encode()
        else:
            self.send_error(404)
            return
        self.send_response(200)
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


class ServerTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.uwb = HTTPServer(('127.0.0.1', 0), UwbHandler)
        cls.http = kiosk.ThreadingHTTPServer(('127.0.0.1', 0), kiosk.Handler)
        cls.threads = [threading.Thread(target=s.serve_forever, daemon=True) for s in (cls.uwb, cls.http)]
        for thread in cls.threads: thread.start()
        cls.base = f'http://127.0.0.1:{cls.http.server_port}'

    @classmethod
    def tearDownClass(cls):
        for server in (cls.uwb, cls.http): server.shutdown(); server.server_close()

    def test_position_proxy_returns_live_tag(self):
        with patch.dict(os.environ, {'SMARTMARKET_UWB_URL': f'http://127.0.0.1:{self.uwb.server_port}'}):
            with urlopen(self.base + '/api/position') as r: data = json.load(r)
        self.assertTrue(data['connected'])
        self.assertEqual(data['state']['position']['position']['x_m'], 1)
        self.assertEqual(len(data['state']['scene']['scene']['obstacles']), 1)

    def test_mismatched_or_unavailable_scene_does_not_replace_position(self):
        with patch.dict(os.environ, {'SMARTMARKET_UWB_URL': f'http://127.0.0.1:{self.uwb.server_port}'}):
            for attribute, value in (('scene_version', 2), ('missing_scene', True)):
                with patch.object(UwbHandler, attribute, value):
                    with urlopen(self.base + '/api/position') as response: data = json.load(response)
                self.assertIsNone(data['state']['scene'])
                self.assertTrue(data['state']['position']['valid'])

    def test_unavailable_position_does_not_report_connected(self):
        with patch('kiosk_server.read_uwb', side_effect=OSError('offline')):
            with self.assertRaises(HTTPError) as e: urlopen(self.base + '/api/position')
        self.assertEqual(e.exception.code, 503)
        self.assertFalse(json.loads(e.exception.read())['connected'])

    def test_online_server_without_tag_is_not_a_connection_failure(self):
        with patch.object(UwbHandler, 'missing_position', True), patch.dict(os.environ, {'SMARTMARKET_UWB_URL': f'http://127.0.0.1:{self.uwb.server_port}'}):
            with urlopen(self.base + '/api/position') as response:
                result = json.load(response)
        self.assertTrue(result['connected'])
        self.assertIsNone(result['state']['position'])

    def test_rejects_cross_origin_autostart(self):
        request = Request(self.base + '/api/autostart', data=b'{"enabled":true}', headers={'Origin': 'http://attacker.invalid', 'Content-Type': 'application/json'}, method='POST')
        with self.assertRaises(HTTPError) as e: urlopen(request)
        self.assertEqual(e.exception.code, 403)

    def test_uwb_url_rejects_embedded_credentials(self):
        with patch.dict(os.environ, {'SMARTMARKET_UWB_URL': 'http://user:password@example.test'}):
            with self.assertRaises(ValueError): kiosk.uwb_url()

    def test_product_location_mapping_rejects_invalid_nodes_and_image_paths(self):
        path = Path(__file__).with_name('product-layout-fixture.json')
        with patch.dict(os.environ, {'SMARTMARKET_PRODUCT_LAYOUT': str(path)}):
            layout = kiosk.product_layout()
        self.assertEqual(layout['4']['node'], '9')
        self.assertEqual(layout['4']['image'], '')
        self.assertNotIn('5', layout)

    def test_login_keeps_token_server_side(self):
        request = Request(self.base + '/api/shop/login', data=b'{"username":"test-user","password":"secret"}', headers={'Origin': self.base, 'Content-Type': 'application/json'}, method='POST')
        with patch.object(kiosk, 'shop_request', return_value={'token': 'private-token', 'name': 'test-user', 'role': 'user'}):
            with urlopen(request) as response:
                result = json.load(response)
        self.assertTrue(result['connected'])
        self.assertNotIn('token', result)
        self.assertEqual(kiosk.SHOP_TOKEN, 'private-token')
        kiosk.SHOP_TOKEN = None

    def test_restore_does_not_use_token_after_credentials_change(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / 'credentials.json'
            path.write_text('old', encoding='utf-8')
            def replace_during_login(*args, **kwargs):
                replacement = path.with_name('replacement.json')
                replacement.write_text('new credentials', encoding='utf-8')
                replacement.replace(path)
                return {'token': 'old-account-token'}
            kiosk.SHOP_TOKEN = None
            with patch.object(kiosk, 'SHOP_CREDENTIALS', path), patch.object(kiosk, 'read_shop_credentials', return_value={'username': 'old', 'password': 'test'}), patch.object(kiosk, 'shop_request', side_effect=replace_during_login):
                kiosk.restore_shop_login_once()
                self.assertIsNone(kiosk.SHOP_TOKEN)

    def test_old_unauthorized_response_does_not_clear_new_token(self):
        class FakeOpener:
            def open(self, request, timeout):
                kiosk.SHOP_TOKEN = 'new-token'
                raise HTTPError(request.full_url, 401, 'expired', {}, None)
        kiosk.SHOP_TOKEN = 'old-token'
        try:
            with patch.object(kiosk, 'build_opener', return_value=FakeOpener()):
                with self.assertRaises(HTTPError):
                    kiosk.shop_request('/catalog')
            self.assertEqual(kiosk.SHOP_TOKEN, 'new-token')
        finally:
            kiosk.SHOP_TOKEN = None

    def test_unauthorized_response_clears_matching_token(self):
        class FakeOpener:
            def open(self, request, timeout):
                raise HTTPError(request.full_url, 401, 'expired', {}, None)
        kiosk.SHOP_TOKEN = 'expired-token'
        try:
            with patch.object(kiosk, 'build_opener', return_value=FakeOpener()):
                with self.assertRaises(HTTPError):
                    kiosk.shop_request('/catalog')
            self.assertIsNone(kiosk.SHOP_TOKEN)
        finally:
            kiosk.SHOP_TOKEN = None

    def test_unauthenticated_catalog_is_denied(self):
        kiosk.SHOP_TOKEN = None
        with self.assertRaises(HTTPError) as result:
            urlopen(self.base + '/api/shop/catalog')
        self.assertEqual(result.exception.code, 401)

    def test_product_image_proxy_restricts_path_and_preserves_version(self):
        class FakeResponse:
            headers = __import__('email.message', fromlist=['Message']).Message()
            headers['Content-Type'] = 'image/jpeg'
            def __enter__(self): return self
            def __exit__(self, *args): pass
            def read(self, size): return b'jpeg-test'
        class FakeOpener:
            def open(self, request, timeout):
                self.url = request.full_url
                return FakeResponse()
        opener = FakeOpener()
        with tempfile.TemporaryDirectory() as cache, patch.object(kiosk, 'PRODUCT_IMAGE_CACHE', Path(cache)), patch.object(kiosk, 'build_opener', return_value=opener):
            with urlopen(self.base + '/api/shop/product-images/4?v=123') as response:
                self.assertEqual(response.read(), b'jpeg-test')
                self.assertEqual(response.headers.get_content_type(), 'image/jpeg')
            with patch.object(kiosk, 'build_opener', side_effect=OSError('offline')):
                with urlopen(self.base + '/api/shop/product-images/4?v=123') as response:
                    self.assertEqual(response.read(), b'jpeg-test')
                with self.assertRaises(HTTPError):
                    urlopen(self.base + '/api/shop/product-images/4?v=124')
        self.assertTrue(opener.url.endswith('/api/product-images/4?v=123'))
        with self.assertRaises(HTTPError):
            urlopen(self.base + '/api/shop/product-images/4?url=https://other.example')

    def test_pairing_keeps_device_secret_private_and_installs_only_the_approved_token(self):
        original_token = kiosk.SHOP_TOKEN
        kiosk.SHOP_TOKEN = 'kiosk-token'
        kiosk.PAIR_CURRENT = None
        pair = {'id': 'a' * 43, 'phone_code': 'b' * 43, 'device_code': 'c' * 43, 'expires_in': 120}
        def upstream(path, method='GET', data=None):
            if path == '/trolleys': return []
            if path == '/pairing/create': return pair
            if path == '/pairing/take':
                self.assertEqual(data['device_code'], pair['device_code'])
                return {'pending': False, 'token': 'customer-token'}
            self.fail('Unexpected API path')
        def post(path):
            request = Request(self.base + path, data=b'{}', headers={'Origin': self.base, 'Content-Type': 'application/json'}, method='POST')
            with urlopen(request) as response: return json.load(response)
        try:
            with patch.object(kiosk, 'shop_request', side_effect=upstream), patch.object(kiosk, 'pairing_qr', return_value='test-png') as qr:
                response = post('/api/pair/start')
                self.assertEqual(response['image'], 'test-png')
                self.assertNotIn('device_code', response)
                self.assertNotIn(pair['device_code'], qr.call_args.args[0])
                self.assertFalse(post('/api/pair/check')['pending'])
                self.assertEqual(kiosk.SHOP_TOKEN, 'customer-token')
                self.assertIsNone(kiosk.PAIR_CURRENT)
        finally:
            kiosk.SHOP_TOKEN = original_token
            kiosk.PAIR_CURRENT = None

    def test_checkout_only_for_valid_session_and_explicit_post(self):
        kiosk.SHOP_TOKEN = 'fake-test-token'
        try:
            session = 'a' * 32
            request = Request(self.base + '/api/shop/checkout', data=json.dumps({'session_id': session}).encode(), headers={'Origin': self.base, 'Content-Type': 'application/json'}, method='POST')
            with patch.object(kiosk, 'shop_request', return_value={'id': 'sandbox-order', 'status': 'PENDING'}) as remote:
                with urlopen(request) as response: result = json.load(response)
                remote.assert_called_once_with('/checkout', 'POST', {'session_id': session})
                self.assertEqual(result['status'], 'PENDING')
            bad = Request(self.base + '/api/shop/checkout', data=b'{"session_id":"../../admin"}', headers={'Origin': self.base, 'Content-Type': 'application/json'}, method='POST')
            with patch.object(kiosk, 'shop_request') as remote:
                with self.assertRaises(HTTPError) as error: urlopen(bad)
                self.assertEqual(error.exception.code, 404)
                remote.assert_not_called()
        finally:
            kiosk.SHOP_TOKEN = None

    def test_settings_reports_tty_only_autostart(self):
        with tempfile.TemporaryDirectory() as temp:
            desktop = Path(temp) / 'smart-market.desktop'
            tty = Path(temp) / 'tty-autostart'
            tty.touch()
            with patch.object(kiosk, 'AUTOSTART', desktop), patch.object(kiosk, 'TTY_AUTOSTART', tty):
                with urlopen(self.base + '/api/settings') as response:
                    self.assertTrue(json.load(response)['autostart'])
                tty.unlink()
                with urlopen(self.base + '/api/settings') as response:
                    self.assertFalse(json.load(response)['autostart'])

    @unittest.skipUnless(os.name == 'posix', 'Linux startup configuration')
    def test_autostart_toggle_creates_and_removes_both_hooks(self):
        with tempfile.TemporaryDirectory() as temp:
            desktop = Path(temp) / 'autostart' / 'smart-market.desktop'
            tty = Path(temp) / 'smart-market' / 'tty-autostart'
            with patch.object(kiosk, 'AUTOSTART', desktop), patch.object(kiosk, 'TTY_AUTOSTART', tty):
                for enabled in (True, True, False):
                    request = Request(self.base + '/api/autostart', data=json.dumps({'enabled': enabled}).encode(), headers={'Origin': self.base, 'Content-Type': 'application/json'}, method='POST')
                    with urlopen(request) as response: result = json.load(response)
                    self.assertEqual(result['autostart'], enabled)
                    self.assertEqual(desktop.exists(), enabled)
                    self.assertEqual(tty.exists(), enabled)

    @unittest.skipUnless(os.name == 'posix', 'Linux credential permissions')
    def test_saved_credentials_are_private_and_restore_login(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / 'private' / 'credentials.json'
            with patch.object(kiosk, 'SHOP_CREDENTIALS', path):
                kiosk.save_shop_credentials('test-user', 'not-a-real-password')
                self.assertEqual(path.stat().st_mode & 0o777, 0o600)
                self.assertEqual(kiosk.read_shop_credentials()['username'], 'test-user')
                kiosk.SHOP_TOKEN = None
                with patch.object(kiosk, 'shop_request', return_value={'token': 'restored-token'}) as request:
                    kiosk.restore_shop_login_once()
                self.assertEqual(kiosk.SHOP_TOKEN, 'restored-token')
                request.assert_called_once()
                kiosk.SHOP_TOKEN = None
                path.chmod(0o644)
                with self.assertRaises(ValueError): kiosk.read_shop_credentials()


if __name__ == '__main__': unittest.main()
