#!/usr/bin/env python3
"""Development-only stand-in for the TUNIVO release backend, speaking TUNIVO_API_CONTRACT.md v1.0.0. NOT a production server
and never reachable from a release build.

Debug builds of TUNIVO can be pointed at it with  -Ptunivo.updateBaseUrl=http://127.0.0.1:8765
(use `adb reverse tcp:8765 tcp:8765` for a USB phone, or http://10.0.2.2:8765 for an emulator).

  tools/mock_update_server.py --apk newer-debug.apk --latest-code 3 --latest-name 0.3.0-debug --scenario optional

Scenarios, switchable while running with  curl -X POST localhost:8765/_scenario/mandatory :
  uptodate   200 with updateAvailable=false for the release
  norelease  200 with every release field null (the contract's "no release" answer)
  optional   a newer optional release
  mandatory  a newer release with mandatory=true (reason release_mandatory)
  minimum    mandatory because minimumSupportedVersionCode is above the installed version
  invalid    malformed answer (must be ignored by the app)
  error      HTTP 503 release_not_configured (what the foundation Worker returns today)

Endpoints: GET /api/v1/android/update-check (ETag / If-None-Match), PUT /api/v1/android/installations/{id},
POST /api/v1/android/events, GET /api/v1/android/releases/{releaseId}/download (302 to /signed/<id>, which stands in
for the short-lived R2 URL). The APK served is the file you give it; its size and SHA-256 are computed from that
file. Request bodies are printed so the shapes can be checked against the contract.
"""
import argparse
import datetime
import hashlib
import json
import sys
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

SCENARIOS = ["uptodate", "norelease", "optional", "mandatory", "minimum", "invalid", "error"]
POLICY_ID = str(uuid.uuid4())
RELEASE_ID = str(uuid.uuid4())


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--apk", required=True, help="APK to serve as the update (must be signed with the same key as the installed app)")
    ap.add_argument("--latest-code", type=int, required=True, help="versionCode of that APK")
    ap.add_argument("--latest-name", required=True, help="versionName of that APK")
    ap.add_argument("--scenario", default="optional", choices=SCENARIOS)
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--public-base", help="base URL the phone uses to reach this server (default http://127.0.0.1:PORT)")
    args = ap.parse_args()

    apk = Path(args.apk).read_bytes()
    sha = hashlib.sha256(apk).hexdigest()
    base = (args.public_base or f"http://127.0.0.1:{args.port}").rstrip("/")
    state = {"scenario": args.scenario, "revision": 1}

    def manifest(installed_code):
        sc = state["scenario"]
        now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        base_doc = {"success": True, "contractVersion": "1.0.0", "policyId": None, "policyRevision": 0, "channel": "stable", "checkedAt": now,
                    "latestVersion": None, "latestVersionCode": None, "minimumSupportedVersionCode": None, "updateAvailable": False,
                    "mandatory": False, "requiredVersionCode": None, "mandatoryReason": None, "releaseId": None, "releaseTitle": None,
                    "releaseNotes": [], "apkUrl": None, "sha256": None, "fileSize": None, "publishedAt": None}
        if sc == "norelease":
            return base_doc
        minimum = args.latest_code if sc == "minimum" else 1
        available = installed_code < args.latest_code
        mandatory = available and (sc == "mandatory" or installed_code < minimum)
        return {**base_doc, "policyId": POLICY_ID, "policyRevision": state["revision"],
                "latestVersion": args.latest_name, "latestVersionCode": args.latest_code, "minimumSupportedVersionCode": minimum,
                "updateAvailable": available if sc != "uptodate" else False, "mandatory": mandatory and sc != "uptodate",
                "requiredVersionCode": args.latest_code if mandatory and sc != "uptodate" else None,
                "mandatoryReason": ("minimum_supported_version" if sc == "minimum" else "release_mandatory") if mandatory and sc != "uptodate" else None,
                "releaseId": RELEASE_ID, "releaseTitle": f"TUNIVO {args.latest_name} (test release)",
                "releaseNotes": ["Local test release served by tools/mock_update_server.py", "Not a production release"],
                "apkUrl": f"{base}/api/v1/android/releases/{RELEASE_ID}/download", "sha256": sha, "fileSize": len(apk), "publishedAt": now}

    class Handler(BaseHTTPRequestHandler):
        def _send(self, code, body=b"", ctype="application/json", extra=None):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            for k, v in (extra or {}).items():
                self.send_header(k, v)
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            path, _, query = self.path.partition("?")
            if path == "/api/v1/android/update-check":
                sc = state["scenario"]
                print("update-check ->", sc, "query:", query)
                params = dict(p.split("=", 1) for p in query.split("&") if "=" in p)
                if sc == "error":
                    return self._send(503, json.dumps({"success": False, "error": {"code": "release_not_configured", "message": "not configured", "requestId": "mock", "retryable": True}}).encode())
                if sc == "invalid":
                    return self._send(200, b'{"success": true, "latestVersionCode": "not-a-number"}')
                doc = manifest(int(params.get("currentVersionCode", "0")))
                stable = {k: v for k, v in doc.items() if k != "checkedAt"}
                etag = '"' + hashlib.sha256(json.dumps(stable, sort_keys=True).encode()).hexdigest()[:16] + '"'
                if self.headers.get("If-None-Match") == etag:
                    return self._send(304, b"", extra={"ETag": etag})
                return self._send(200, json.dumps(doc).encode(), extra={"ETag": etag, "Cache-Control": "private, max-age=15"})
            if path == f"/api/v1/android/releases/{RELEASE_ID}/download":
                return self._send(302, b"", extra={"Location": f"{base}/signed/{RELEASE_ID}?expires=300"})
            if path.startswith("/signed/"):
                rng = self.headers.get("Range")
                if rng and rng.startswith("bytes="):
                    start = int(rng[6:].split("-")[0] or 0)
                    return self._send(206, apk[start:], "application/vnd.android.package-archive")
                return self._send(200, apk, "application/vnd.android.package-archive")
            self._send(404, b"{}")

        def do_PUT(self):
            length = int(self.headers.get("Content-Length") or 0)
            body = self.rfile.read(length).decode("utf-8", "replace")
            prefix = "/api/v1/android/installations/"
            if self.path.startswith(prefix):
                print("PUT", self.path, body)
                try:
                    doc = json.loads(body)
                    if doc.get("installationId") != self.path[len(prefix):]:
                        return self._send(400, b'{"success": false, "error": {"code": "installation_id_mismatch"}}')
                except ValueError:
                    return self._send(400, b'{"success": false, "error": {"code": "invalid_json"}}')
                now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
                return self._send(200, json.dumps({"success": True, "installationId": doc["installationId"], "registered": True, "serverTime": now, "nextHeartbeatAfterSeconds": 86400}).encode())
            self._send(404, b"{}")

        def do_POST(self):
            length = int(self.headers.get("Content-Length") or 0)
            body = self.rfile.read(length).decode("utf-8", "replace")
            if self.path.startswith("/_scenario/"):
                name = self.path.rsplit("/", 1)[1]
                if name not in SCENARIOS:
                    return self._send(400, b"{}")
                state["scenario"] = name
                state["revision"] += 1
                print("scenario ->", name)
                return self._send(200, json.dumps({"scenario": name}).encode())
            if self.path == "/api/v1/android/events":
                print("POST", self.path, body)
                try:
                    count = len(json.loads(body)["events"])
                except (ValueError, KeyError, TypeError):
                    return self._send(400, b'{"success": false, "error": {"code": "invalid_events"}}')
                now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
                return self._send(200, json.dumps({"success": True, "acceptedCount": count, "duplicateCount": 0, "rejectedCount": 0, "serverTime": now}).encode())
            self._send(404, b"{}")

        def log_message(self, *a):
            pass

    print(f"Serving {args.apk} ({len(apk)} bytes, sha256 {sha}) as version {args.latest_name} ({args.latest_code}); base {base}; scenario {args.scenario}")
    ThreadingHTTPServer(("127.0.0.1", args.port), Handler).serve_forever()


if __name__ == "__main__":
    sys.exit(main())
