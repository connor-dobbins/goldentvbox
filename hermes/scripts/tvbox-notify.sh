#!/usr/bin/env bash
# Send the bot's report to the owner's phone through the Home Assistant webhook in `ha-webhook`
# (beside this script, chmod 600). The bot calls this as the last step of a help request,
# because this Hermes has no chat platform to deliver its reply to.
#
# Usage: tvbox-notify.sh "<title>" < report.txt      (report on stdin)
#        tvbox-notify.sh "<title>" "<report text>"
# Prints only OK or ERROR: ...; never prints the webhook address.
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
TITLE="${1:-TV box report}"
if [ $# -ge 2 ]; then BODY="$2"; else BODY="$(cat)"; fi
[ -n "$BODY" ] || { echo "ERROR: empty report"; exit 1; }
URL="$(cat "$DIR/ha-webhook" 2>/dev/null)" || { echo "ERROR: cannot read ha-webhook"; exit 1; }
case "$URL" in http://*|https://*) ;; *) echo "ERROR: ha-webhook does not hold a URL"; exit 1 ;; esac
# Form fields, so neither side needs a JSON tool; HA reads them as trigger.data.title/message.
code="$(curl -sS -m 15 -o /dev/null -w '%{http_code}' -X POST "$URL" \
  --data-urlencode "title=${TITLE:0:100}" --data-urlencode "message=${BODY:0:3500}" 2>/dev/null)"
case "$code" in
  2??) echo "OK: report sent" ;;
  000|"") echo "ERROR: could not reach Home Assistant"; exit 1 ;;
  *) echo "ERROR: Home Assistant answered HTTP $code"; exit 1 ;;
esac
