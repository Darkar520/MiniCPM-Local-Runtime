#!/usr/bin/env python3
"""Raw-framing run for the MiniCPM local API contract (docs/API_CONTRACT.md, v0) with curl.

Starts the wire-level test double (api_contract_mock.py) on 127.0.0.1, replays every
positive golden vector with the curl binary found on PATH and validates each captured
status line, headers and body with api_contract_check.py in capture mode (strict).

A pass proves that the bytes a real curl receives over HTTP agree with the vectors. It
proves nothing about a real server, model or device. The negative controls are not
replayed: they are mutated responses meant for parsers and clients.

Requires `curl` on PATH. Exit codes: 0 pass, 1 failure, 3 curl missing.
"""

import base64
import json
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
FIXTURES = os.path.normpath(os.path.join(HERE, "..", "fixtures", "api_contract_v0.json"))
TOKEN = "contract-test-placeholder"  # accepted by the double; not a credential
sys.path.insert(0, HERE)
import api_contract_check as checker  # noqa: E402
import api_contract_mock as mock  # noqa: E402


def curl_arguments(item, base, body_path, headers_path, limits):
    request = item["request"]
    arguments = ["-sS", "--http1.1", "--max-time", "60", "-D", headers_path, "-o", body_path,
                 "-X", request["method"], base + request["path"], "-H", "x-test-case: " + item["id"]]
    auth = item.get("auth", "bearer")
    if auth in ("bearer", "wrong"):
        arguments += ["-H", "Authorization: Bearer " + (TOKEN if auth == "bearer" else "0" * len(TOKEN))]
    elif auth == "basic":
        arguments += ["-H", "Authorization: Basic dXNlcjpwYWNlaG9sZGVy"]
    if "host" in request:
        arguments += ["-H", "Host: " + request["host"]]
    body = None
    if "json" in request:
        arguments += ["-H", "Content-Type: application/json"]
        body = json.dumps(request["json"], ensure_ascii=False).encode("utf-8")
    elif "body_b64" in request:
        for key, value in request.get("headers", {}).items():
            arguments += ["-H", f"{key}: {value}"]
        body = base64.b64decode(request["body_b64"])
    elif request.get("oversize"):
        arguments += ["-H", "Content-Type: application/json"]
        body = b" " * (limits["max_request_bytes"] + 1)
    if body is not None:
        with open(body_path, "wb") as handle:
            handle.write(body)
        arguments += ["--data-binary", "@" + body_path.replace("\\", "/")]
    return arguments


def main():
    curl = shutil.which("curl")
    if curl is None:
        print("skipped: curl is not on PATH")
        return 3
    with open(FIXTURES, encoding="utf-8") as handle:
        doc = json.load(handle)
    # Invoke the resolved binary by absolute path: a bare "curl" lets Windows CreateProcess
    # prefer System32 over PATH, so the version printed would not be the one PATH yields.
    version = subprocess.run([curl, "--version"], capture_output=True, text=True).stdout.splitlines()[0]
    print(version)

    process, base = mock.start(FIXTURES, delay_ms=0)
    failed = played = 0
    try:
        with tempfile.TemporaryDirectory() as folder:
            folder = folder.replace("\\", "/")
            for item in doc["cases"]:
                if item["expect"].get("reject"):
                    continue
                played += 1
                headers_path = os.path.join(folder, "headers.txt")
                body_path = os.path.join(folder, "body.bin")
                for path in (headers_path, body_path):
                    if os.path.exists(path):
                        os.remove(path)
                run = subprocess.run([curl, *curl_arguments(item, base, body_path, headers_path,
                                                              doc["limits"])],
                                     capture_output=True, text=True)
                if run.returncode != 0:
                    print(f"FAIL   {item['id']}  [curl exit {run.returncode}: {run.stderr.strip()[:120]}]")
                    failed += 1
                    continue
                with open(body_path, "rb") as handle:
                    body = handle.read()
                status, headers = checker.read_curl_headers(headers_path)
                verdict, reason, _ = checker.evaluate(item, {"status": status, "headers": headers,
                                                             "body": body}, doc["error_code_table"],
                                                      strict=True)
                failed += verdict != "pass"
                print(f"{verdict:6} {item['id']:40} HTTP {status} {len(body)} bytes {reason}")
    finally:
        process.terminate()
        process.wait(timeout=10)
    print(f"RESULT pass={played - failed} failed={failed}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
