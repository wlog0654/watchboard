"""Shared contracts. Importing this module performs no I/O."""
import json
import math
from pathlib import Path
import re
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]
EXAMPLES = ROOT / "examples"
LOCAL = ROOT / ".local" / "config.json"


def read(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def validate_url(value):
    u = urlsplit(value)
    if (u.scheme != "https" or not u.hostname or u.username is not None
            or u.query or u.fragment or any(c.isspace() for c in value)):
        raise ValueError("Expected HTTPS without credentials, query or fragment")
    if u.hostname.rstrip(".").endswith(".invalid"):
        raise ValueError("Replace the reserved example host before using live mode")


def config(live=False):
    if not live:
        return read(EXAMPLES / "config.example.json")
    cfg = read(LOCAL)
    if set(cfg) != {"stock_url", "rate_url", "page_url", "slug", "chat"}:
        raise ValueError("Check local configuration keys")
    if not re.fullmatch(r"[a-zA-Z0-9_-]{1,100}", cfg["slug"]):
        raise ValueError("Invalid slug")
    for field in ("stock_url", "rate_url", "page_url"):
        validate_url(cfg[field])
    chat = cfg["chat"]
    if chat is not None:
        if set(chat) != {"package", "title", "url", "marker", "incoming"} or not all(
                isinstance(v, str) and v.strip() for v in chat.values()):
            raise ValueError("Incomplete chat adapter")
        if not re.fullmatch(r"[a-zA-Z]\w*(?:\.[a-zA-Z]\w*)+", chat["package"], re.ASCII):
            raise ValueError("Invalid chat package")
        validate_url(chat["url"])
    return cfg


def stock(response, slug):
    obj = response["data"]
    status, flag = obj["stock_status"], obj["is_sold_out"]
    if obj["slug"] != slug or type(flag) is not bool:
        raise ValueError("Wrong item or invalid flag")
    if status not in ("low_stock", "unlimited", "in_stock", "out_of_stock"):
        raise ValueError("Unknown status")
    if flag != (status == "out_of_stock"):
        raise ValueError("Contradictory inventory fields")
    return not flag


def rate(value):
    if type(value) not in (int, float) or not math.isfinite(value) or not 0 <= value <= 100:
        raise ValueError("Expected a percentage in [0, 100]")
    return value


def offline():
    sample = read(EXAMPLES / "rate.json")
    if sample["code"] != 0:
        raise ValueError("Invalid fixture")
    return {"mode": "offline", "available": stock(read(EXAMPLES / "stock.json"), config()["slug"]),
            "rate_percent": rate(sample["data"]["passRate"])}


if __name__ == "__main__":
    print(json.dumps(offline(), sort_keys=True))
