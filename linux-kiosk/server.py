"""Local kiosk web server. UWB proxy is read-only; it never controls a motor."""
from __future__ import annotations

import argparse
import base64
import io
import json
import math
import os
import re
import secrets
import stat
import subprocess
import threading
import time
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener

ROOT = Path(__file__).resolve().parent
WEB = ROOT / "web"
DEFAULT_UWB = "https://uwb.103-155-224-184.sslip.io"
DEFAULT_SHOP = "https://103-155-224-184.sslip.io"
CONFIG_HOME = Path(os.environ.get("XDG_CONFIG_HOME", Path.home() / ".config"))
AUTOSTART = CONFIG_HOME / "autostart" / "smart-market.desktop"
TTY_AUTOSTART = CONFIG_HOME / "smart-market" / "tty-autostart"
SHOP_CREDENTIALS = CONFIG_HOME / "smart-market" / "shop-credentials.json"
SHOP_TOKEN = None  # Access tokens live only in memory.
SHOP_LOCK = threading.Lock()
PAIR_LOCK = threading.Lock()
PAIR_CURRENT = None
PRODUCT_IMAGE_CACHE = Path(os.environ.get('XDG_CACHE_HOME', Path.home() / '.cache')) / 'smart-market' / 'product-images'


def product_image(product_id, version):
    """Cache versioned server images so brief network outages do not hide them."""
    cache_file = PRODUCT_IMAGE_CACHE / f'{product_id}-{version}.jpg' if version else None
    if cache_file:
        try:
            image = cache_file.read_bytes()
            if 0 < len(image) <= 2_000_000:
                return image
        except OSError:
            pass
    base = os.environ.get('SMARTMARKET_SHOP_URL', DEFAULT_SHOP).rstrip('/')
    parsed = urlsplit(base)
    if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password:
        raise ValueError('Invalid shop URL')
    upstream = base + '/api/product-images/' + product_id
    if version:
        upstream += '?v=' + version
    with build_opener(ProxyHandler({}), NoShopRedirects()).open(Request(upstream), timeout=8) as response:
        if response.headers.get_content_type() != 'image/jpeg':
            raise ValueError('Invalid image type')
        image = response.read(2_000_001)
        if not image or len(image) > 2_000_000:
            raise ValueError('Invalid image size')
    if cache_file:
        try:
            PRODUCT_IMAGE_CACHE.mkdir(parents=True, exist_ok=True)
            temp = cache_file.with_name(cache_file.name + '.' + secrets.token_hex(8) + '.tmp')
            try:
                temp.write_bytes(image)
                temp.replace(cache_file)
            finally:
                temp.unlink(missing_ok=True)
        except OSError:
            pass
    return image


def pairing_qr(payload):
    """Create a QR image locally; only the phone code is embedded."""
    try:
        import qrcode
        image = qrcode.make(payload)
        out = io.BytesIO()
        image.save(out, format='PNG')
        return base64.b64encode(out.getvalue()).decode('ascii')
    except ImportError:
        result = subprocess.run(['qrencode', '-t', 'PNG', '-o', '-', '-s', '6', '-m', '4'], input=payload.encode(), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=5, check=True)
        return base64.b64encode(result.stdout).decode('ascii')


class NoShopRedirects(HTTPRedirectHandler):
    """Keep login credentials and bearer tokens on the configured HTTPS origin."""
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def uwb_url():
    base = os.environ.get("SMARTMARKET_UWB_URL", DEFAULT_UWB).rstrip("/")
    parsed = urlsplit(base)
    if parsed.scheme not in ("http", "https") or not parsed.hostname or parsed.username or parsed.password:
        raise ValueError("SMARTMARKET_UWB_URL must be an HTTP(S) base URL without credentials")
    return base


def read_uwb():
    # Never inherit HTTP proxy settings for a positioning device on a local network.
    opener = build_opener(ProxyHandler({}))
    def read(path, timeout=5):
        request = Request(uwb_url() + path, headers={"Accept": "application/json"})
        with opener.open(request, timeout=timeout) as response:
            data = response.read(1024 * 1024 + 1)
        if len(data) > 1024 * 1024:
            raise ValueError("UWB response too large")
        parsed = json.loads(data)
        if not isinstance(parsed, dict):
            raise ValueError("UWB response is not an object")
        return parsed
    map_data = read('/api/v1/navigation/map')
    if not all(isinstance(map_data.get(key), (int, float)) and not isinstance(map_data.get(key), bool) and math.isfinite(map_data[key]) and 0 < map_data[key] <= 10000 for key in ('width_m', 'height_m')):
        raise ValueError('Invalid navigation map')
    # Scene is optional: a temporary scene error must not hide a valid position.
    # Reject mismatched revisions/frames instead of mixing different maps.
    scene = None
    try:
        candidate = read('/api/v1/navigation/scene', timeout=2)
        keys = ('map_id', 'map_version', 'frame_id')
        if all(key in map_data and candidate.get(key) == map_data[key] for key in keys):
            objects = candidate.get('scene', {}).get('obstacles')
            if isinstance(objects, list) and len(objects) <= 500:
                scene = candidate
    except (HTTPError, URLError, TimeoutError, OSError, ValueError, AttributeError, json.JSONDecodeError):
        pass
    # Request position last so a slow scene endpoint cannot age a fresh sample.
    try:
        position = read('/api/v1/navigation/position')
    except HTTPError as error:
        if error.code != 404:
            raise
        position = None
    return {'map': map_data, 'position': position, 'scene': scene}


def shop_request(path, method='GET', data=None, authenticated=True):
    global SHOP_TOKEN
    base = os.environ.get('SMARTMARKET_SHOP_URL', DEFAULT_SHOP).rstrip('/')
    parsed = urlsplit(base)
    if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password:
        raise ValueError('Server belanja harus menggunakan HTTPS tanpa kredensial di URL')
    headers = {'Accept': 'application/json'}
    if authenticated:
        with SHOP_LOCK:
            token = SHOP_TOKEN
        if not token:
            raise PermissionError('Masuk ke server belanja melalui Pengaturan')
        headers['Authorization'] = 'Bearer ' + token
    payload = None
    if data is not None:
        headers['Content-Type'] = 'application/json'
        payload = json.dumps(data).encode('utf-8')
    request = Request(base + '/api' + path, data=payload, headers=headers, method=method)
    try:
        with build_opener(ProxyHandler({}), NoShopRedirects()).open(request, timeout=8) as response:
            raw = response.read(1024 * 1024 + 1)
            if len(raw) > 1024 * 1024:
                raise ValueError('Respons server terlalu besar')
            return json.loads(raw)
    except HTTPError as error:
        if authenticated and error.code == 401:
            with SHOP_LOCK:
                # A late 401 must not erase a newer login's token.
                if SHOP_TOKEN == token:
                    SHOP_TOKEN = None
        raise


def product_layout():
    """Optional, explicit product-ID-to-demo-map association configured on device."""
    path = Path(os.environ.get('SMARTMARKET_PRODUCT_LAYOUT', ROOT / 'product-layout.json'))
    if not path.exists():
        return {}
    if path.stat().st_size > 65536:
        raise ValueError('Product layout too large')
    data = json.loads(path.read_text(encoding='utf-8'))
    if not isinstance(data, dict):
        raise ValueError('Product layout must be an object')
    result = {}
    for key, item in data.items():
        if not str(key).isdigit() or not isinstance(item, dict):
            continue
        node = str(item.get('node', ''))
        shelf = item.get('shelf', '')
        image = item.get('image', '')
        category = item.get('category', 'Produk server')
        if node not in {str(i) for i in range(1, 13)} or not isinstance(shelf, str) or not shelf or len(shelf) > 80:
            continue
        if not isinstance(image, str) or (image and (not re.fullmatch(r'[A-Za-z0-9_-]+\.(?:png|jpe?g|webp)', image, re.IGNORECASE))):
            image = ''
        if not isinstance(category, str) or not category or len(category) > 80:
            category = 'Produk server'
        result[str(key)] = {'node': node, 'shelf': shelf, 'image': image, 'category': category}
    return result


def save_shop_credentials(username, password):
    if os.name != 'posix':
        raise ValueError('Penyimpanan akun hanya tersedia di Linux')
    SHOP_CREDENTIALS.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    temporary = SHOP_CREDENTIALS.with_name('shop-credentials-' + secrets.token_hex(8) + '.tmp')
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, 'O_NOFOLLOW', 0)
    fd = os.open(temporary, flags, 0o600)
    try:
        with os.fdopen(fd, 'w', encoding='utf-8') as handle:
            json.dump({'username': username, 'password': password}, handle)
        os.chmod(temporary, 0o600)
        os.replace(temporary, SHOP_CREDENTIALS)
    finally:
        temporary.unlink(missing_ok=True)


def read_shop_credentials():
    if os.name != 'posix':
        return None
    flags = os.O_RDONLY | getattr(os, 'O_NOFOLLOW', 0)
    try:
        fd = os.open(SHOP_CREDENTIALS, flags)
    except FileNotFoundError:
        return None
    with os.fdopen(fd, 'r', encoding='utf-8') as handle:
        info = os.fstat(handle.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077 or info.st_size > 4096:
            raise ValueError('Izin berkas akun tidak aman')
        data = json.load(handle)
    if not isinstance(data, dict) or not isinstance(data.get('username'), str) or not isinstance(data.get('password'), str):
        raise ValueError('Berkas akun tidak valid')
    return data


def restore_shop_login_once():
    """Reauthenticate over HTTPS without returning credentials or token to the browser."""
    global SHOP_TOKEN
    with SHOP_LOCK:
        connected = bool(SHOP_TOKEN)
    # Capture the file identity before reading: a concurrent login may replace it.
    try:
        original = SHOP_CREDENTIALS.stat() if not connected else None
    except FileNotFoundError:
        original = None
    credentials = read_shop_credentials() if original else None
    if credentials:
        result = shop_request('/login', 'POST', credentials, authenticated=False)
        token = result.get('token')
        if isinstance(token, str) and token:
            with SHOP_LOCK:
                # Logout or a new login may have happened while the request ran.
                try:
                    current = SHOP_CREDENTIALS.stat()
                    unchanged = (current.st_dev, current.st_ino, current.st_mtime_ns, current.st_size) == (original.st_dev, original.st_ino, original.st_mtime_ns, original.st_size)
                except FileNotFoundError:
                    unchanged = False
                if unchanged and SHOP_TOKEN is None:
                    SHOP_TOKEN = token


def restore_shop_login():
    """Retry after boot or network loss."""
    rejected_revision = None
    while True:
        try:
            revision = SHOP_CREDENTIALS.stat().st_mtime_ns if SHOP_CREDENTIALS.exists() else None
            if revision is None or revision != rejected_revision:
                restore_shop_login_once()
                rejected_revision = None
        except HTTPError as error:
            # Do not repeatedly submit a password rejected by the server.
            if error.code in (401, 403):
                rejected_revision = revision
        except (OSError, ValueError, URLError, json.JSONDecodeError):
            pass
        time.sleep(30)


class Handler(SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=str(WEB), **kwargs)

    def log_message(self, format, *args):
        if not self.path.startswith('/api/position'):
            super().log_message(format, *args)

    def json_response(self, value, code=200):
        raw = json.dumps(value).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        try:
            self.wfile.write(raw)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass

    def do_GET(self):
        image_match = re.fullmatch(r'/api/shop/product-images/([1-9][0-9]{0,9})(?:\?v=([0-9]{1,24}))?', self.path)
        if image_match:
            try:
                image = product_image(image_match.group(1), image_match.group(2))
                self.send_response(200)
                self.send_header('Content-Type', 'image/jpeg')
                self.send_header('Cache-Control', 'public, max-age=3600')
                self.send_header('Content-Length', str(len(image)))
                self.end_headers()
                self.wfile.write(image)
            except (HTTPError, URLError, OSError, TimeoutError, ValueError):
                self.json_response({'error': 'Gambar produk tidak tersedia'}, 503)
            return
        if self.path == "/api/position":
            try:
                self.json_response({"connected": True, "state": read_uwb()})
            except (URLError, HTTPError, TimeoutError, OSError, ValueError, json.JSONDecodeError):
                self.json_response({"connected": False, "message": "Layanan posisi tidak tersedia"}, 503)
            return
        if self.path == "/api/settings":
            with SHOP_LOCK:
                shop_connected = bool(SHOP_TOKEN)
            self.json_response({"app_id": "smart-market-kiosk", "autostart": AUTOSTART.exists() or TTY_AUTOSTART.exists(), "autostart_supported": os.name == "posix", "uwb_url": uwb_url(), "shop_connected": shop_connected, "shop_saved": SHOP_CREDENTIALS.exists(), "map_calibrated": os.environ.get('SMARTMARKET_MAP_CALIBRATED') == '1'})
            return
        if self.path == '/api/product-layout':
            try:
                self.json_response(product_layout())
            except (OSError, ValueError, json.JSONDecodeError):
                self.json_response({'error': 'Pemetaan produk tidak valid'}, 500)
            return
        shop_path = None
        if self.path in ('/api/shop/catalog', '/api/shop/trolleys'):
            shop_path = self.path.removeprefix('/api/shop')
        elif re.fullmatch(r'/api/shop/sessions/[a-fA-F0-9]{32}', self.path):
            shop_path = self.path.removeprefix('/api/shop')
        elif re.fullmatch(r'/api/shop/payments/[A-Za-z0-9_-]{1,100}/status', self.path):
            shop_path = self.path.removeprefix('/api/shop')
        if shop_path:
            return self.proxy_shop(shop_path)
        super().do_GET()

    def proxy_shop(self, path, method='GET', data=None):
        global SHOP_TOKEN
        try:
            result = shop_request(path, method, data)
            self.json_response(result)
        except PermissionError as error:
            self.json_response({'error': str(error)}, 401)
        except HTTPError as error:
            try:
                message = json.loads(error.read(4096)).get('error', 'Server menolak permintaan')
            except (ValueError, AttributeError):
                message = 'Server menolak permintaan'
            self.json_response({'error': str(message)[:300]}, error.code)
        except (URLError, OSError, TimeoutError, ValueError, json.JSONDecodeError):
            self.json_response({'error': 'Server belanja tidak tersedia'}, 503)

    def do_POST(self):
        # Restrict mutating requests to the local browser and a same-origin request.
        origin = self.headers.get("Origin", "")
        host = self.headers.get("Host", "")
        hostname = host.rsplit(":", 1)[0]
        if hostname not in ("localhost", "127.0.0.1") or origin not in (f"http://{host}", f"https://{host}") or self.headers.get_content_type() != "application/json":
            return self.json_response({"error": "Invalid origin"}, 403)
        if self.path in ('/api/pair/start', '/api/pair/check'):
            return self.pair_post()
        if self.path.startswith('/api/shop/'):
            return self.shop_post()
        if self.path != "/api/autostart":
            return self.json_response({"error": "Not found"}, 404)
        if os.name != "posix":
            return self.json_response({"error": "Pengaturan ini hanya tersedia di Linux"}, 400)
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length < 1 or length > 100:
                raise ValueError("Invalid request")
            data = json.loads(self.rfile.read(length))
            enabled = data.get("enabled")
            if not isinstance(enabled, bool):
                raise ValueError("enabled must be boolean")
            if enabled:
                AUTOSTART.parent.mkdir(parents=True, exist_ok=True)
                TTY_AUTOSTART.parent.mkdir(parents=True, exist_ok=True)
                launcher = str(ROOT / "start-kiosk.sh").replace('%', '%%').replace('\\', '\\\\').replace('"', '\\"')
                AUTOSTART.write_text('[Desktop Entry]\nType=Application\nName=Smart Market\nExec="' + launcher + '"\nX-GNOME-Autostart-enabled=true\nTerminal=false\n', encoding="utf-8")
                TTY_AUTOSTART.touch()
            else:
                AUTOSTART.unlink(missing_ok=True)
                TTY_AUTOSTART.unlink(missing_ok=True)
            self.json_response({"autostart": enabled})
        except (ValueError, OSError, json.JSONDecodeError):
            self.json_response({"error": "Tidak dapat mengubah pengaturan"}, 400)

    def pair_post(self):
        global PAIR_CURRENT, SHOP_TOKEN
        try:
            length = int(self.headers.get('Content-Length', '0'))
            if not 0 < length <= 256 or not isinstance(json.loads(self.rfile.read(length)), dict):
                raise ValueError('Invalid request')
            with PAIR_LOCK:
                if self.path == '/api/pair/start':
                    with SHOP_LOCK:
                        initial_token = SHOP_TOKEN
                    trolleys = shop_request('/trolleys')
                    if not isinstance(trolleys, list) or any(t.get('my_session') for t in trolleys if isinstance(t, dict)):
                        return self.json_response({'error': 'Return the active trolley before switching accounts.'}, 409)
                    created = shop_request('/pairing/create', 'POST', {})
                    pair_id, phone_code, device_code = (created.get(k) for k in ('id','phone_code','device_code'))
                    if not all(isinstance(v, str) and re.fullmatch(r'[A-Za-z0-9_-]{43}', v) for v in (pair_id,phone_code,device_code)):
                        raise ValueError('Invalid pairing response')
                    image = pairing_qr('smartmarket:1:' + pair_id + ':' + phone_code)
                    with SHOP_LOCK:
                        if SHOP_TOKEN != initial_token:
                            raise ValueError('Account changed')
                    PAIR_CURRENT = {'id': pair_id, 'device_code': device_code, 'token': initial_token, 'expires': time.monotonic() + min(int(created.get('expires_in', 120)), 120)}
                    return self.json_response({'image': image, 'expires_in': 120})
                if not PAIR_CURRENT or PAIR_CURRENT['expires'] <= time.monotonic():
                    PAIR_CURRENT = None
                    return self.json_response({'error': 'QR expired. Generate a new one.'}, 400)
                with SHOP_LOCK:
                    if SHOP_TOKEN != PAIR_CURRENT['token']:
                        PAIR_CURRENT = None
                        return self.json_response({'error': 'Account changed. Generate a new QR.'}, 409)
                trolleys = shop_request('/trolleys')
                if any(t.get('my_session') for t in trolleys if isinstance(t, dict)):
                    PAIR_CURRENT = None
                    return self.json_response({'error': 'An active trolley session prevents account switching.'}, 409)
                result = shop_request('/pairing/take', 'POST', {'id': PAIR_CURRENT['id'], 'device_code': PAIR_CURRENT['device_code']})
                if result.get('pending') is True:
                    return self.json_response({'pending': True})
                delegated = result.get('token')
                if not isinstance(delegated, str) or not delegated:
                    raise ValueError('Invalid pairing result')
                with SHOP_LOCK:
                    if SHOP_TOKEN != PAIR_CURRENT['token']:
                        raise ValueError('Account changed')
                    SHOP_TOKEN = delegated
                PAIR_CURRENT = None
                return self.json_response({'pending': False})
        except (OSError, ValueError, PermissionError, URLError, subprocess.SubprocessError, json.JSONDecodeError, AttributeError):
            return self.json_response({'error': 'Unable to connect. Check the shop server and try again.'}, 503)

    def shop_post(self):
        global SHOP_TOKEN
        try:
            length = int(self.headers.get('Content-Length', '0'))
            if not 0 < length <= 4096:
                raise ValueError('Invalid body')
            data = json.loads(self.rfile.read(length))
            if not isinstance(data, dict):
                raise ValueError('Invalid body')
            if self.path == '/api/shop/login':
                if not isinstance(data.get('username'), str) or not isinstance(data.get('password'), str):
                    raise ValueError('Username dan password diperlukan')
                result = shop_request('/login', 'POST', {'username': data['username'], 'password': data['password']}, authenticated=False)
                token = result.get('token')
                if not isinstance(token, str) or not token:
                    raise ValueError('Login tidak mengembalikan token')
                if data.get('remember') is True:
                    save_shop_credentials(data['username'], data['password'])
                elif data.get('remember') is False:
                    SHOP_CREDENTIALS.unlink(missing_ok=True)
                with SHOP_LOCK:
                    SHOP_TOKEN = token
                return self.json_response({'connected': True, 'name': result.get('name', ''), 'role': result.get('role', '')})
            if self.path == '/api/shop/logout':
                SHOP_CREDENTIALS.unlink(missing_ok=True)
                with SHOP_LOCK:
                    SHOP_TOKEN = None
                return self.json_response({'connected': False})
            if re.fullmatch(r'/api/shop/trolleys/[A-Za-z0-9_-]{1,80}/sessions', self.path):
                return self.proxy_shop(self.path.removeprefix('/api/shop'), 'POST', {})
            if re.fullmatch(r'/api/shop/sessions/[a-fA-F0-9]{32}/close', self.path):
                return self.proxy_shop(self.path.removeprefix('/api/shop'), 'POST', {})
            if self.path == '/api/shop/checkout' and re.fullmatch(r'[a-fA-F0-9]{32}', str(data.get('session_id', ''))):
                return self.proxy_shop('/checkout', 'POST', {'session_id': data['session_id']})
            return self.json_response({'error': 'Not found'}, 404)
        except HTTPError as error:
            return self.json_response({'error': 'Login server belanja gagal'}, error.code)
        except (PermissionError, ValueError, OSError, URLError, json.JSONDecodeError):
            return self.json_response({'error': 'Tidak dapat terhubung ke server belanja'}, 503)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8765)
    args = parser.parse_args()
    httpd = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    threading.Thread(target=restore_shop_login, daemon=True, name='shop-login-restore').start()
    print(f"Smart Market ready: http://127.0.0.1:{args.port}", flush=True)
    httpd.serve_forever()


if __name__ == "__main__":
    main()
