#!/usr/bin/env bash
# Connect adb to a TV box and print its address (host:port) on stdout; nothing else goes to stdout.
#   export TV_HOST="$(/var/lib/hermes/.hermes/scripts/tvbox/tvbox-connect.sh bedroom-tv)" || stop
# The argument names the box: its address is saved in tv-host-<name> beside this script (lower-case
# letters, digits and dashes only). With no argument the single-box file tv-host is used.
# Tries the saved address first. Wireless debugging takes a new random port after every
# restart or Wi-Fi reconnect, so if that fails it finds the port by probing (find-adb-port.py),
# connects there, and saves the new address. The host part of tv-host is never changed here.
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
NAME="${1:-}"
case "$NAME" in
  '') FILE="$DIR/tv-host";;
  *[!a-z0-9-]*) echo "ERROR: box name must be lower-case letters, digits and dashes" >&2; exit 1;;
  *) FILE="$DIR/tv-host-$NAME";;
esac
for t in adb python3 timeout; do
  command -v "$t" >/dev/null || { echo "ERROR: $t not on PATH (run as the Hermes service, or via hermes-adb's PATH)" >&2; exit 1; }
done
[ -s "$FILE" ] || { echo "ERROR: unknown box ${NAME:-(no tv-host file)}" >&2; exit 1; }
SAVED="$(tr -d ' \n' < "$FILE")"
HOST="${SAVED%:*}"
case "$HOST" in ''|*[!0-9.]*) echo "ERROR: tv-host must be <ipv4>:<port>" >&2; exit 1;; esac

up() {  # connected and authorised?
  timeout 15 adb connect "$1" >/dev/null 2>&1
  [ "$(timeout 10 adb -s "$1" get-state 2>/dev/null)" = "device" ]
}

if up "$SAVED"; then echo "$SAVED"; exit 0; fi
adb disconnect "$SAVED" >/dev/null 2>&1

PORTS="$(timeout 90 python3 -I "$DIR/find-adb-port.py" "$HOST" 2>/dev/null)"
case "$PORTS" in ''|none)
  echo "ERROR: box not reachable, or Wireless debugging is off (no adb port answers on $HOST)" >&2
  exit 1;;
esac
for P in $PORTS; do
  case "$P" in *[!0-9]*) continue;; esac
  if up "$HOST:$P"; then
    printf '%s\n' "$HOST:$P" > "$FILE.new" && mv "$FILE.new" "$FILE"
    echo "$HOST:$P"; exit 0
  fi
  adb disconnect "$HOST:$P" >/dev/null 2>&1
done
echo "ERROR: adb port found on $HOST but not authorised (is this the paired key?)" >&2
exit 1
