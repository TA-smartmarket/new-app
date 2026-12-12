#!/bin/sh
# Start the local server, then a full-screen browser. Supports X11, Wayland,
# or a tty session with the cage compositor installed.
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
CONFIG="${XDG_CONFIG_HOME:-$HOME/.config}/smart-market/kiosk.env"
if [ -f "$CONFIG" ]; then
  # Configuration file is owned by the device administrator.
  set -a
  . "$CONFIG"
  set +a
fi
PORT=${SMARTMARKET_PORT:-8765}
if ! python3 -c 'import socket,sys; s=socket.socket(); s.settimeout(.3); sys.exit(0 if s.connect_ex(("127.0.0.1",int(sys.argv[1])))==0 else 1)' "$PORT"; then
  python3 "$HERE/server.py" --port "$PORT" &
  SERVER_PID=$!
  trap 'kill "$SERVER_PID" 2>/dev/null || true' EXIT INT TERM
fi
python3 - "$PORT" <<'PY'
import json, sys, time, urllib.request
for attempt in range(30):
    try:
        with urllib.request.urlopen(f'http://127.0.0.1:{sys.argv[1]}/api/settings', timeout=.5) as response:
            if json.load(response).get('app_id') != 'smart-market-kiosk':
                raise SystemExit('Port sudah dipakai aplikasi lain.')
        break
    except (OSError, ValueError):
        time.sleep(.1)
else:
    raise SystemExit('Server Smart Market tidak dapat dijalankan.')
PY
BROWSER=${SMARTMARKET_BROWSER:-}
if [ -z "$BROWSER" ]; then
  for browser in chromium chromium-browser google-chrome epiphany-browser cog; do
    if command -v "$browser" >/dev/null 2>&1; then BROWSER=$browser; break; fi
  done
fi
if [ -z "${BROWSER:-}" ]; then echo 'Browser kiosk tidak ditemukan.' >&2; exit 1; fi
URL="http://127.0.0.1:$PORT"
if [ "$BROWSER" = webkit-shell ]; then
  set -- python3 "$HERE/webkit-kiosk.py" "$URL/?lowpower=1"
elif [ "$BROWSER" = cog ]; then
  set -- "$BROWSER" --platform=wl "$URL"
elif [ "$BROWSER" = epiphany-browser ]; then
  PROFILE="${XDG_CONFIG_HOME:-$HOME/.config}/smart-market/browser-profile"
  mkdir -p "$PROFILE"
  # Jangan memulihkan tab dari sesi kiosk sebelumnya setiap kali mulai ulang.
  if [ -f "$PROFILE/session_state.xml" ]; then
    mv -f "$PROFILE/session_state.xml" "$PROFILE/session_state.previous.xml"
  fi
  set -- "$BROWSER" --private-instance --profile="$PROFILE" "$URL/?lowpower=1"
else
  set -- "$BROWSER" --kiosk --no-first-run --disable-session-crashed-bubble --disable-pinch "$URL"
  if [ -z "${WAYLAND_DISPLAY:-}${DISPLAY:-}" ]; then
    set -- "$@" --ozone-platform=wayland
  fi
fi
if [ -n "${WAYLAND_DISPLAY:-}${DISPLAY:-}" ]; then
  "$@"
elif command -v cage >/dev/null 2>&1; then
  cage -- "$@"
else
  echo 'Perlu sesi grafis atau compositor cage pada layar Linux.' >&2
  exit 1
fi
