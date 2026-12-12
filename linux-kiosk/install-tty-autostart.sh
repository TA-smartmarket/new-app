#!/bin/sh
# Run once as the kiosk user. This adds an idempotent hook to the user's
# login profile; it does not enable Linux autologin or change system services.
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
CONFIG="${XDG_CONFIG_HOME:-$HOME/.config}/smart-market"
mkdir -p "$CONFIG"
printf '%s\n' "$HERE/start-kiosk.sh" > "$CONFIG/launcher-path"
PROFILE="$HOME/.profile"
touch "$PROFILE"
MARK='# SMART_MARKET_TTY_AUTOSTART'
if ! grep -Fq "$MARK" "$PROFILE"; then
  cat >> "$PROFILE" <<'EOF'

# SMART_MARKET_TTY_AUTOSTART
if [ -z "${WAYLAND_DISPLAY:-}" ] && [ "$(tty 2>/dev/null)" = "/dev/tty1" ] && [ -f "${XDG_CONFIG_HOME:-$HOME/.config}/smart-market/tty-autostart" ]; then
    IFS= read -r SMART_MARKET_LAUNCHER < "${XDG_CONFIG_HOME:-$HOME/.config}/smart-market/launcher-path"
    # Beberapa image Orange Pi menetapkan DISPLAY=:0 meski X11 tidak berjalan.
    unset DISPLAY
    mkdir -p "$HOME/.cache"
    while [ -f "${XDG_CONFIG_HOME:-$HOME/.config}/smart-market/tty-autostart" ]; do
        "$SMART_MARKET_LAUNCHER" >> "$HOME/.cache/smart-market-kiosk.log" 2>&1
        sleep 3
    done
fi
# END SMART_MARKET_TTY_AUTOSTART
EOF
fi
printf '%s\n' 'Hook tty1 terpasang. Aktifkan mulai otomatis melalui Pengaturan aplikasi.'
printf '%s\n' 'Login otomatis tty1 perlu diatur terpisah sesuai distribusi Linux.'
