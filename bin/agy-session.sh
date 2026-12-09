#!/bin/sh
# Runs the Antigravity CLI (agy) for one hub account. agy keeps its sign-in in the desktop keyring (Secret Service),
# which a headless server doesn't have, so every account HOME gets its own small keyring, unlocked with a random
# per-home pass file, inside a private D-Bus session. Usage: agy-session.sh [agy args...]
set -e
AGY="$(command -v agy 2>/dev/null || true)"
for c in /usr/local/bin/agy /home/ubuntu/.local/bin/agy "$HOME/.local/bin/agy"; do [ -z "$AGY" ] && [ -x "$c" ] && AGY="$c"; done
[ -n "$AGY" ] || { echo "agy is not installed" >&2; exit 127; }
umask 077
[ -s "$HOME/.keyring-pass" ] || head -c 24 /dev/urandom | base64 > "$HOME/.keyring-pass"
export XDG_RUNTIME_DIR="$HOME/.run"; mkdir -p "$XDG_RUNTIME_DIR"
if command -v dbus-run-session >/dev/null 2>&1 && command -v gnome-keyring-daemon >/dev/null 2>&1; then
  exec dbus-run-session -- sh -c 'gnome-keyring-daemon --unlock --components=secrets < "$HOME/.keyring-pass" >/dev/null 2>&1 || true; exec "$0" "$@"' "$AGY" "$@"
fi
exec "$AGY" "$@"
