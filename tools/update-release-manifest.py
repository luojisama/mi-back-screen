"""Build update.json for the GitHub Release that contains the signed APK."""

import argparse
import hashlib
import json
import re
from pathlib import Path


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("apk", type=Path)
parser.add_argument("notes", type=Path)
parser.add_argument("output", type=Path)
args = parser.parse_args()
match = re.fullmatch(r"MiBackScreen-(\d+\.\d+-zh\.\d+)\.apk", args.apk.name)
if not match:
    parser.error("APK name must match MiBackScreen-<version>.apk")

tag = f"v{match.group(1)}"
releases = "https://github.com/luojisama/mi-back-screen/releases"
with args.apk.open("rb") as apk:
    digest = hashlib.file_digest(apk, "sha256").hexdigest()

manifest = {
    "tag_name": tag,
    "body": args.notes.read_text(encoding="utf-8-sig"),
    "assets": [{
        "name": args.apk.name,
        "state": "uploaded",
        "size": args.apk.stat().st_size,
        "digest": f"sha256:{digest}",
        "browser_download_url": f"{releases}/download/{tag}/{args.apk.name}",
    }],
}
args.output.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
