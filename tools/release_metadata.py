#!/usr/bin/env python3
"""Inspect a built TUNIVO APK and record it in website/releases/releases.json.

  tools/release_metadata.py inspect app-release.apk
  tools/release_metadata.py add app-release.apk --expected-cert-sha256 <hex> \
      --download-url https://tunivo.aynam.in/downloads/TUNIVO-0.2.0.apk --notes "First note" --notes "Second note"

`add` refuses to write an entry unless the APK's real signing certificate matches the production certificate
fingerprint you pass in, the package id is the production id, and the download URL is https. It never signs
anything and never needs a private key. Requires the Android SDK build-tools (aapt2, apksigner).
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RELEASES = Path(os.environ.get("TUNIVO_RELEASES_FILE", ROOT / "website" / "releases" / "releases.json"))
PRODUCTION_PACKAGE = "com.tunivo.app"
INTERNAL_PERMISSIONS = {"DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}


def build_tool(name):
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or str(Path.home() / "android-sdk")
    candidates = sorted(Path(sdk, "build-tools").glob(f"*/{name}"), reverse=True)
    if not candidates:
        sys.exit(f"Could not find {name} under {sdk}/build-tools. Set ANDROID_HOME.")
    return str(candidates[0])


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def inspect(apk):
    badging = subprocess.run([build_tool("aapt2"), "dump", "badging", apk], capture_output=True, text=True, check=True).stdout
    pkg = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    min_sdk = re.search(r"minSdkVersion:'(\d+)'", badging)
    permissions = [p for p in re.findall(r"uses-permission: name='android\.permission\.([A-Z_]+)'", badging) if p not in INTERNAL_PERMISSIONS]
    verify = subprocess.run([build_tool("apksigner"), "verify", "--print-certs", apk], capture_output=True, text=True)
    cert = re.search(r"certificate SHA-256 digest: ([0-9a-f]{64})", verify.stdout)
    if verify.returncode != 0 or not cert:
        sys.exit(f"apksigner could not verify {apk}:\n{verify.stdout}{verify.stderr}")
    return {
        "packageId": pkg.group(1),
        "versionCode": int(pkg.group(2)),
        "versionName": pkg.group(3),
        "minSdk": int(min_sdk.group(1)) if min_sdk else None,
        "permissions": sorted(permissions),
        "signingCertSha256": cert.group(1),
        "sha256": sha256_of(apk),
        "sizeBytes": os.path.getsize(apk),
    }


def cmd_inspect(args):
    print(json.dumps(inspect(args.apk), indent=2))


def cmd_add(args):
    info = inspect(args.apk)
    expected = args.expected_cert_sha256.lower().replace(":", "")
    if info["packageId"] != PRODUCTION_PACKAGE:
        sys.exit(f"Refusing: package id is {info['packageId']}, expected {PRODUCTION_PACKAGE}.")
    if info["signingCertSha256"] != expected:
        sys.exit(
            "Refusing: this APK is not signed with the expected production certificate.\n"
            f"  APK certificate SHA-256:      {info['signingCertSha256']}\n"
            f"  Expected certificate SHA-256: {expected}",
        )
    if not args.download_url.startswith("https://"):
        sys.exit("Refusing: the download URL must be https.")
    doc = json.loads(RELEASES.read_text())
    if any(r["versionCode"] == info["versionCode"] for r in doc["releases"]):
        sys.exit(f"Refusing: versionCode {info['versionCode']} is already listed.")
    entry = {
        "versionName": info["versionName"],
        "versionCode": info["versionCode"],
        "releaseDate": args.date or datetime.date.today().isoformat(),
        "notes": args.notes,
        "minAndroidApiLevel": info["minSdk"],
        "permissions": info["permissions"],
        "apk": {
            "fileName": Path(args.apk).name,
            "downloadUrl": args.download_url,
            "sha256": info["sha256"],
            "sizeBytes": info["sizeBytes"],
            "signingCertSha256": info["signingCertSha256"],
        },
    }
    doc["releases"].insert(0, entry)
    doc["latest"] = entry["versionName"]
    doc["signingCertSha256"] = info["signingCertSha256"]
    RELEASES.write_text(json.dumps(doc, indent=2) + "\n")
    print(f"Added {entry['versionName']} ({entry['versionCode']}) to {RELEASES}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("inspect")
    p.add_argument("apk")
    p.set_defaults(fn=cmd_inspect)
    p = sub.add_parser("add")
    p.add_argument("apk")
    p.add_argument("--expected-cert-sha256", required=True)
    p.add_argument("--download-url", required=True)
    p.add_argument("--notes", action="append", default=[], required=True)
    p.add_argument("--date")
    p.set_defaults(fn=cmd_add)
    args = parser.parse_args()
    args.fn(args)


if __name__ == "__main__":
    main()
