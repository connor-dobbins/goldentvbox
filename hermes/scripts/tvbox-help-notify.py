"""Route script for `tvbox-help`: tell the owner's phone that Help was pressed, with no agent.

Hermes runs this with its own Python (route `--script`), the request JSON on stdin. It posts
`title` and `message` as form fields to the Home Assistant webhook in `ha-webhook` (beside this
file, chmod 600), then prints [SILENT] so Hermes answers the TV 200 "ignored" and starts no
agent. The TV only needs that 2xx to go on to `tvbox-diagnose`, so a failed post to HA is logged
on stderr and still ends in [SILENT]: the viewer is never left waiting on Home Assistant.

Request fields are data from a device: they are shortened and sent as text, never interpreted.
"""

import json
import sys
import urllib.parse
import urllib.request
from pathlib import Path


def field(payload: dict, key: str, limit: int = 80) -> str:
    value = payload.get(key)
    text = "" if value is None else str(value)
    text = "".join(ch if ch.isprintable() else " " for ch in text)  # no control characters
    text = " ".join(text.split())  # one line
    return text[:limit]


def main() -> None:
    try:
        payload = json.loads(sys.stdin.read() or "{}")
        if not isinstance(payload, dict):
            payload = {}
    except ValueError:
        payload = {}

    device = field(payload, "device") or "TV box"
    app = field(payload, "app_label") or "something else"
    when = field(payload, "time", 40)
    test = device.upper().startswith("TEST")

    title = f"{device}: Help pressed" if not test else "TV box: test request"
    message = (
        f"Help pressed for {app}." + (f" ({when})" if when else "") + " Hermes is looking."
        if not test
        else "send-test.sh reached Hermes. Nobody pressed Help."
    )

    url_file = Path(__file__).with_name("ha-webhook")
    try:
        url = url_file.read_text().strip()
        if not url.startswith(("http://", "https://")):
            raise ValueError("ha-webhook does not hold a URL")
        data = urllib.parse.urlencode({"title": title, "message": message}).encode()
        request = urllib.request.Request(url, data=data, method="POST")
        with urllib.request.urlopen(request, timeout=10) as response:
            response.read()
    except Exception as exc:  # never block the TV on Home Assistant
        print(f"tvbox-help-notify: could not notify Home Assistant: {type(exc).__name__}", file=sys.stderr)

    print("[SILENT]")


if __name__ == "__main__":
    main()
