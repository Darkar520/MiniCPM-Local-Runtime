#!/usr/bin/env python3
"""Wire-level test double for the MiniCPM local API contract (docs/API_CONTRACT.md).

TEST DOUBLE. It replays the golden vectors of a fixture file over real HTTP on
127.0.0.1 so that clients (openai SDK, fetch, curl, the checker's live mode) can be
exercised before any server exists. There is no model, no runtime and no queue behind
it: a client that passes here has only proved wire compatibility with the vectors.

The vector to replay is selected with the request header `x-test-case: <id>`. The double
also compares the incoming request with the vector (method, path, Host, Authorization
scheme, Content-Type, body) and answers 599 with a diagnostic when they differ.

Streams are sent in small chunks with a short pause, so multi-byte characters and SSE
frames are cut at arbitrary byte offsets as they would be on a slow device.

Usage:
  python api_contract_mock.py --fixtures FILE [--port 0] [--chunk-size 7] [--delay-ms 1]
                               [--duration-s 0] [--token-env NAME]
It prints `LISTENING 127.0.0.1 <port>` on stdout when ready. The bearer credential it
accepts is the placeholder constant below unless --token-env names a variable.
"""

import argparse
import base64
import json
import os
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PLACEHOLDER = "contract-test-placeholder"
SCHEMA = "minicpm-api-contract-fixtures/v0"
SCHEMES = {"bearer": "Bearer", "wrong": "Bearer", "basic": "Basic"}
LOOPBACK = ("127.0.0.1:", "localhost:", "[::1]:")


def start(fixtures, delay_ms=2.0):
    """Run the double as a child process. Returns (process, base_url) once it listens."""
    process = subprocess.Popen(
        [sys.executable, os.path.abspath(__file__), "--fixtures", fixtures, "--port", "0",
         "--delay-ms", str(delay_ms)],
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    words = process.stdout.readline().split()
    if len(words) != 3 or words[0] != "LISTENING":
        process.kill()
        raise RuntimeError("the test double did not start: " + process.stderr.read())
    return process, f"http://{words[1]}:{words[2]}"


class DoubleHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "MiniCPMContractDouble/0"

    def log_message(self, fmt, *args):
        pass  # stdout stays machine-readable; the double never logs bodies or credentials

    def _reply(self, status, headers, body):
        self.send_response(status)
        for key, value in headers.items():
            self.send_header(key, value)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _diagnostic(self, problems):
        self.close_connection = True
        body = json.dumps({"double_error": problems}).encode("utf-8")
        self._reply(599, {"Content-Type": "application/json"}, body)

    def _handle(self):
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length > 0 else b""
        case = self.server.cases.get(self.headers.get("x-test-case", ""))
        if case is None:
            return self._diagnostic(["unknown or missing x-test-case"])
        problems = request_problems(case, self.command, self.path, self.headers, body,
                                    self.server.token, self.server.max_bytes)
        if problems:
            return self._diagnostic(problems)
        response = case["response"]
        headers = {key: value for key, value in response.get("headers", {}).items()}
        if "stream_b64" not in response:
            payload = json.dumps(response["json"], ensure_ascii=False, separators=(",", ":"))
            return self._reply(response["status"], headers, payload.encode("utf-8"))
        raw = base64.b64decode(response["stream_b64"])
        self.send_response(response["status"])
        for key, value in headers.items():
            self.send_header(key, value)
        self.send_header("Transfer-Encoding", "chunked")
        self.end_headers()
        for start in range(0, len(raw), self.server.chunk_size):
            piece = raw[start:start + self.server.chunk_size]
            self.wfile.write(b"%x\r\n%s\r\n" % (len(piece), piece))
            self.wfile.flush()
            time.sleep(self.server.delay)
        self.wfile.write(b"0\r\n\r\n")
        self.wfile.flush()

    do_GET = do_POST = do_PUT = do_DELETE = _handle


def request_problems(case, method, path, headers, body, token, max_bytes):
    request = case["request"]
    problems = []
    if method != request["method"]:
        problems.append(f"method {method} != {request['method']}")
    if path != request["path"]:
        problems.append(f"path {path} != {request['path']}")
    scheme, _, credential = (headers.get("Authorization") or "").partition(" ")
    auth = case.get("auth", "bearer")
    if auth not in SCHEMES:
        if headers.get("Authorization"):
            problems.append("unexpected Authorization header")
    elif scheme != SCHEMES[auth]:
        problems.append(f"authorization scheme {scheme!r} != {SCHEMES[auth]!r}")
    elif auth == "bearer" and credential != token:
        problems.append("bearer credential is not the expected placeholder")
    elif auth == "wrong" and credential == token:
        problems.append("credential was expected to be wrong")
    if "host" in request:
        if headers.get("Host") != request["host"]:
            problems.append(f"Host {headers.get('Host')!r} != {request['host']!r}")
    elif not headers.get("Host", "").startswith(LOOPBACK):
        problems.append(f"unexpected Host {headers.get('Host')!r}")
    content_type = (headers.get("Content-Type") or "").split(";")[0].strip().lower()
    if "json" in request:
        try:
            same = json.loads(body.decode("utf-8")) == request["json"]
        except (ValueError, UnicodeDecodeError):
            same = False
        if content_type != "application/json":
            problems.append(f"content type {content_type!r}")
        if not same:
            problems.append("JSON body differs from the vector")
    elif "body_b64" in request:
        if base64.b64decode(request["body_b64"]) != body:
            problems.append("raw body differs from the vector")
        for key, value in request.get("headers", {}).items():
            if (headers.get(key) or "").lower() != value.lower():
                problems.append(f"header {key} differs from the vector")
    elif request.get("oversize"):
        if len(body) <= max_bytes:
            problems.append(f"body has {len(body)} bytes, more than {max_bytes} expected")
    return problems


class Double(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, address, cases, token, max_bytes, chunk_size, delay):
        super().__init__(address, DoubleHandler)
        self.cases, self.token, self.max_bytes = cases, token, max_bytes
        self.chunk_size, self.delay = chunk_size, delay


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--fixtures", required=True)
    parser.add_argument("--port", type=int, default=0)
    parser.add_argument("--chunk-size", type=int, default=7)
    parser.add_argument("--delay-ms", type=float, default=1.0)
    parser.add_argument("--duration-s", type=float, default=0.0, help="0 = until interrupted")
    parser.add_argument("--token-env")
    args = parser.parse_args(argv)
    with open(args.fixtures, encoding="utf-8") as handle:
        doc = json.load(handle)
    if doc.get("schema") != SCHEMA:
        print(f"unsupported fixture schema {doc.get('schema')!r}", file=sys.stderr)
        return 2
    token = os.environ.get(args.token_env, "") if args.token_env else PLACEHOLDER
    server = Double(("127.0.0.1", args.port), {case["id"]: case for case in doc["cases"]}, token,
                    doc.get("limits", {}).get("max_request_bytes", 0), args.chunk_size,
                    args.delay_ms / 1000.0)
    print(f"LISTENING 127.0.0.1 {server.server_address[1]}", flush=True)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        if args.duration_s > 0:
            time.sleep(args.duration_s)
        else:
            while True:
                time.sleep(0.5)
    except KeyboardInterrupt:
        pass
    finally:
        server.shutdown()
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
