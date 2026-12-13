import csv
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
from xml.etree import ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import board
import build
import chart
import monitor


def sample(status, flag):
    return {"data": {"slug": "item", "stock_status": status, "is_sold_out": flag}}


class Contracts(unittest.TestCase):
    def test_offline_without_local_or_network(self):
        with patch.object(board, "LOCAL", None), patch.object(monitor, "request", side_effect=AssertionError):
            self.assertEqual(board.offline(), {"mode": "offline", "available": False, "rate_percent": 68.5})

    def test_available(self):
        for status in ("low_stock", "in_stock", "unlimited"):
            self.assertTrue(board.stock(sample(status, False), "item"))
        self.assertFalse(board.stock(sample("out_of_stock", True), "item"))

    def test_ambiguous(self):
        for status, flag in [("in_stock", True), ("out_of_stock", False), ("unknown", True),
                             ("in_stock", 0), ("in_stock", "false")]:
            with self.assertRaises(ValueError):
                board.stock(sample(status, flag), "item")
        with self.assertRaises(ValueError):
            board.stock(sample("in_stock", False), "other")

    def test_bounds(self):
        for value in (0, 100, 45.6):
            self.assertEqual(board.rate(value), value)
        for value in (float("nan"), True, 101, -1, "1"):
            with self.assertRaises(ValueError):
                board.rate(value)

    def test_repeated_alert_then_rearm(self):
        yes, no = sample("in_stock", False), sample("out_of_stock", True)
        with tempfile.TemporaryDirectory() as tmp, patch.object(monitor, "notify") as notify, \
                patch.object(monitor, "request", side_effect=[yes, yes, no, yes]), patch("builtins.print"):
            for _ in range(4):
                monitor.check({"stock_url": "", "slug": "item"}, Path(tmp) / "flag", True)
            self.assertEqual(notify.call_count, 2)

    def test_failed_delivery_not_latched(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(monitor, "notify", side_effect=OSError), \
                patch.object(monitor, "request", return_value=sample("in_stock", False)), patch("builtins.print"):
            flag = Path(tmp) / "flag"
            with self.assertRaises(OSError):
                monitor.check({"stock_url": "", "slug": "item"}, flag, True)
            self.assertFalse(flag.exists())

    def test_input_contract(self):
        with self.assertRaises(ValueError):
            board.validate_url(board.config()["stock_url"])
        with self.assertRaises(ValueError):
            board.validate_url("https://example.org/item?key=example")
        cfg = board.config()
        cfg["chat"] = board.read(board.EXAMPLES / "chat.example.json")
        with tempfile.TemporaryDirectory() as tmp, patch.object(board, "LOCAL", Path(tmp) / "test"):
            board.LOCAL.write_text(json.dumps(cfg).replace(".example.invalid", ".example.org"), encoding="utf-8")
            self.assertEqual(board.config(True)["chat"]["package"], "dev.example.chat")

    def test_manifest_variants(self):
        for live, chat in ((False, False), (True, False), (True, True)):
            with tempfile.TemporaryDirectory() as tmp:
                work = Path(tmp)
                cfg = board.config()
                if chat:
                    cfg["chat"] = board.read(board.EXAMPLES / "chat.example.json")
                build.prepare(work, cfg, live)
                manifest = (work / "AndroidManifest.xml").read_text("utf-8")
                self.assertEqual("android.permission.INTERNET" in manifest, live)
                self.assertEqual("BIND_ACCESSIBILITY_SERVICE" in manifest, chat)
                self.assertEqual((work / "res/xml/reply_watch.xml").exists(), chat)

    def test_svg_is_synthetic(self):
        expected = (board.ROOT / "docs/example.svg").read_text("utf-8")
        self.assertEqual(expected, chart.svg(chart.load(None), True))
        self.assertEqual(expected.count("<polyline"), 2)
        ET.fromstring(expected)

    def test_error_is_not_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "test.csv"
            with path.open("w", encoding="utf-8-sig", newline="") as f:
                csv.writer(f).writerows([["checked_at", "pass_rate_percent", "status"],
                                         ["2000-01-01T00:00:00+00:00", 0, "ok"],
                                         ["2000-01-01T00:01:00+00:00", "", "error"]])
            self.assertEqual([v for _, v in chart.load(path)], [0, None])
