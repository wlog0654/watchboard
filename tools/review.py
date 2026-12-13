"""Audit the public file list and optionally package exactly those bytes."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
from urllib.parse import urlsplit
import zipfile

from board import ROOT

HOSTS = {"schemas.android.com", "www.w3.org", "api.pushover.net"}
PATTERNS = {
    "absolute path": r"(?i)(?:[a-z]:[\\/](?:users|file|home)[\\/]|/(?:home|users|sdcard)/)",
    "network address": r"(?<![\d.])(?:\d{1,3}\.){3}\d{1,3}(?![\d.])",
    "credential": r"(?i)(?:-----BEGIN [A-Z ]*PRIVATE KEY|gh[pousr]_[\w]{20,}|github_pat_\w{30,}|\b(?=[a-z0-9]*[0-9])(?=[a-z0-9]*[a-z])[a-z0-9]{30,}\b)",
    "email": r"[\w.+-]+@[\w.-]+\.[A-Za-z]{2,}",
    "message link": r"(?i)(?:\bt\.me/|@\w{3,}_bot\b)",
}


def inspect(data):
    for label, pattern in PATTERNS.items():
        if re.search(pattern, data):
            return label
    for url in re.findall(r'https?://[^\s"<>)]+' , data):
        host = urlsplit(url).hostname or ""
        if host not in HOSTS and not host.endswith((".example.invalid", ".example.org")) and host != "example.org":
            return "unapproved URL"
    return None


def collect():
    paths = json.loads((ROOT / "public-files.json").read_text("utf-8"))
    if len(paths) != len(set(paths)):
        raise SystemExit("Duplicate path")
    if (ROOT / ".git").exists():
        raw = subprocess.check_output(["git", "ls-files", "-z", "--cached", "--others",
                                       "--exclude-standard"], cwd=ROOT)
        actual = set(raw.decode().split("\0")) - {""}
    else:
        actual = {f.relative_to(ROOT).as_posix() for f in ROOT.rglob("*") if f.is_file()
                  and not set(f.relative_to(ROOT).parts) & {"build", ".local", "__pycache__", ".venv"}}
    if actual != set(paths):
        raise SystemExit("File set differs from public-files.json. Inspect locally before packaging.")
    files = {}
    for name in paths:
        f = ROOT / name
        if not f.is_file() or f.resolve() != f or f.relative_to(ROOT).as_posix() != name or ".." in f.parts:
            raise SystemExit("Unsafe file path")
        if f.suffix not in {".md", ".xml", ".svg", ".json", ".java", ".py", ".yml"} and name not in {".gitignore", ".gitattributes", "LICENSE"}:
            raise SystemExit("File type outside publication policy")
        content = f.read_bytes()
        issue = inspect(content.decode("utf-8"))
        if issue:
            raise SystemExit(f"{name}: review {issue}")
        files[name] = content
    return files


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--zip", action="store_true")
    args = parser.parse_args()
    files = collect()
    print(f"Reviewed {len(files)} public files")
    if args.zip:
        output = ROOT / "build/watchboard-source.zip"
        output.parent.mkdir(exist_ok=True)
        with zipfile.ZipFile(output, "w") as z:
            for name, data in files.items():
                z.writestr(zipfile.ZipInfo("watchboard/" + name), data, zipfile.ZIP_DEFLATED)
        print("SHA256", hashlib.sha256(output.read_bytes()).hexdigest())
