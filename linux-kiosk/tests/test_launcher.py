import os
import socket
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


@unittest.skipUnless(os.name == 'posix', 'Linux kiosk launcher')
class LauncherTests(unittest.TestCase):
    def run_launcher(self, display):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name in ('chromium', 'cage'):
                path = root / name
                path.write_text(f'#!/bin/sh\nprintf "{name} %s\\n" "$*"\n', encoding='utf-8')
                path.chmod(0o755)
            with socket.socket() as sock:
                sock.bind(('127.0.0.1', 0))
                port = sock.getsockname()[1]
            env = os.environ.copy()
            env.pop('WAYLAND_DISPLAY', None)
            env.pop('DISPLAY', None)
            if display:
                env['DISPLAY'] = ':test'
            env['PATH'] = str(root) + os.pathsep + env['PATH']
            env['XDG_CONFIG_HOME'] = str(root / 'config')
            env['SMARTMARKET_PORT'] = str(port)
            result = subprocess.run(['sh', str(ROOT / 'start-kiosk.sh')], env=env, text=True, capture_output=True, timeout=15)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn(f'http://127.0.0.1:{port}', result.stdout)
            return result.stdout

    def test_existing_desktop_opens_browser(self):
        self.assertIn('chromium --kiosk', self.run_launcher(True))

    def test_terminal_uses_cage_compositor(self):
        self.assertIn('cage -- chromium --kiosk', self.run_launcher(False))


if __name__ == '__main__': unittest.main()
