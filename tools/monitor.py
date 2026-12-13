"""One offline check by default. Live inventory and push are separate opt-ins."""
import argparse
import hashlib
import json
import os
import time
from urllib.parse import urlencode
from urllib.request import build_opener, HTTPRedirectHandler, Request
from urllib.error import HTTPError

from board import ROOT, config, offline, stock


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def request(url, data=None):
    req = Request(url, data=data, headers={"Accept": "application/json"})
    with build_opener(NoRedirect()).open(req, timeout=10) as response:
        payload = response.read(262145)
        if len(payload) > 262144:
            raise ValueError("Oversized response")
        return json.loads(payload)


def notify(cfg):
    form = urlencode({
        "user": os.environ["PUSHOVER_USER_KEY"], "token": os.environ["PUSHOVER_APP_TOKEN"],
        "title": "Watchboard", "message": "Inventory available", "url": cfg["page_url"],
        "priority": 2, "retry": 30, "expire": 900,
    }).encode()
    result = request("https://api.pushover.net/1/messages.json", form)
    if result.get("status") != 1 or not result.get("receipt"):
        raise ValueError("Unconfirmed notification")


def check(cfg, marker, push):
    available = stock(request(cfg["stock_url"]), cfg["slug"])
    print(json.dumps({"available": available}), flush=True)
    if not available:
        marker.unlink(missing_ok=True)
    elif push and not marker.exists():
        notify(cfg)
        marker.touch()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live", action="store_true")
    parser.add_argument("--loop", action="store_true", help="Repeat live check every 30 s")
    parser.add_argument("--push", action="store_true", help="Allow external emergency notifications")
    args = parser.parse_args()
    if not args.live:
        if args.loop or args.push:
            parser.error("--loop and --push require --live")
        print(json.dumps(offline(), sort_keys=True))
        return
    if args.push and not all(os.getenv(k) for k in ("PUSHOVER_USER_KEY", "PUSHOVER_APP_TOKEN")):
        parser.error("Push credentials missing")
    cfg = config(True)
    key = hashlib.sha256(cfg["stock_url"].encode()).hexdigest()[:24]
    marker = ROOT / ".local" / (key + ".sent")
    delay = 30
    while True:
        try:
            check(cfg, marker, args.push)
            delay = 30
        except (OSError, ValueError, KeyError, TypeError, AttributeError) as exc:
            delay = min(delay * 2, 300)
            if isinstance(exc, HTTPError):
                retry = exc.headers.get("Retry-After", "")
                if retry.isdecimal():
                    delay = max(delay, int(retry))
            print(json.dumps({"error": type(exc).__name__, "retry_seconds": delay}), flush=True)
            if not args.loop:
                raise SystemExit(1)
        if not args.loop:
            return
        time.sleep(delay)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
