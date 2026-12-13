"""Build an unsigned, aligned APK without downloading tools or using a signing key."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile

from board import ROOT, EXAMPLES, config, offline, read

ANDROID = ROOT / "android"
NS = "http://schemas.android.com/apk/res/android"
ET.register_namespace("android", NS)


def prepare(work, cfg, live):
    shutil.copytree(ANDROID / "res", work / "res")
    manifest = ET.parse(ANDROID / "AndroidManifest.xml")
    chat = cfg["chat"] if live else None
    if chat:
        manifest.find("application").append(ET.parse(ANDROID / "optional/service.xml").getroot())
        service = ET.parse(ANDROID / "optional/reply_watch.xml")
        service.getroot().set("{" + NS + "}packageNames", chat["package"])
        service.write(work / "res/xml/reply_watch.xml", encoding="utf-8")
    if not live:
        for perm in manifest.findall("uses-permission"):
            if perm.get("{" + NS + "}name") == "android.permission.INTERNET":
                manifest.getroot().remove(perm)
    manifest.write(work / "AndroidManifest.xml", encoding="utf-8")
    values = {"SLUG": cfg["slug"], "STOCK_URL": cfg["stock_url"], "RATE_URL": cfg["rate_url"],
              "STOCK_JSON": json.dumps(read(EXAMPLES / "stock.json"))}
    for field in ("package", "title", "url", "marker", "incoming"):
        values["CHAT_" + field.upper() if field != "incoming" else "INCOMING"] = (chat or {}).get(field, "")
    fields = [f"    static final String {k} = {json.dumps(v)};" for k, v in values.items()]
    fields += ["    static final boolean DEMO = " + str(not live).lower() + ";",
               "    static final boolean CHAT = " + str(bool(chat)).lower() + ";",
               f'    static final double DEMO_RATE = {offline()["rate_percent"]};']
    (work / "BoardConfig.java").write_text("package dev.watchboard.app;\nfinal class BoardConfig {\n"
                                           + "\n".join(fields) + "\n}\n", encoding="utf-8")


def build(live):
    cfg = config(live)
    sdk = Path(os.environ["ANDROID_HOME"]).resolve()
    jdk = Path(os.environ["JAVA_HOME"]).resolve()
    tools = sdk / "build-tools/35.0.0"
    jar = sdk / "platforms/android-34/android.jar"
    exe = ".exe" if os.name == "nt" else ""
    d8 = tools / ("d8.bat" if exe else "d8")
    aapt = tools / ("aapt2" + exe)
    out = ROOT / "build"
    out.mkdir(exist_ok=True)
    target = out / ("live-unsigned.apk" if live else "demo-unsigned.apk")

    with tempfile.TemporaryDirectory(dir=out) as tmp:
        work = Path(tmp)
        prepare(work, cfg, live)
        for folder in ("gen", "classes", "dex"):
            (work / folder).mkdir()

        def run(*args):
            subprocess.run([str(a) for a in args], cwd=work, check=True)

        run(aapt, "compile", "--dir", "res", "-o", "res.zip")
        run(aapt, "link", "-I", jar, "--manifest", "AndroidManifest.xml", "--java", "gen",
            "-o", "base.apk", "res.zip")
        run(jdk / "bin" / ("javac" + exe), "-encoding", "UTF-8", "--release", "8",
            "-classpath", jar, "-d", "classes", *(ANDROID / "src").glob("*.java"),
            "BoardConfig.java", *work.glob("gen/**/*.java"))
        run(d8, "--min-api", "26", "--lib", jar, "--output", "dex",
            *(p.relative_to(work) for p in work.glob("classes/**/*.class")))
        with zipfile.ZipFile(work / "base.apk", "a") as apk:
            apk.write(work / "dex/classes.dex", "classes.dex")
        run(tools / ("zipalign" + exe), "-f", "4", "base.apk", target)
        run(tools / ("zipalign" + exe), "-c", "4", target)
    print("Unsigned:", target.name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--live", action="store_true", help="Embed private configuration in a local APK")
    build(parser.parse_args().live)
