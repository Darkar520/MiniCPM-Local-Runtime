#!/usr/bin/env python3
"""Wire-level checker for the MiniCPM local API contract (docs/API_CONTRACT.md, version v0).

Modes (all read-only for the target):
  1. --fixtures FILE [--only SUB]
       Validate the golden vectors with the rules in this file. A case without
       `expect.reject` must pass; a case with `expect.reject` must fail for exactly that
       reason. This is the mutation control of the checker itself.
  2. --fixtures FILE --case ID --response-file BODY [--headers-file HEADERS]
       Validate one captured response, e.g. from `curl -sS -D headers.txt -o body.bin ...`.
  3. --live BASE_URL --fixtures FILE --token-file PATH | --token-env NAME [--only SUB]
       Send each selected case to a server and validate the response.

The checker only inspects bytes on the wire. A green run shows that a server, a capture
or the vectors agree with this contract. It says nothing about the model, the runtime
behind the server or the device.

Exit codes: 0 pass, 1 mismatch, 2 usage or transport error, 3 nothing selected.
"""

import argparse
import base64
import http.client
import json
import os
import re
import sys
import urllib.parse

SCHEMA = "minicpm-api-contract-fixtures/v0"
CT_JSON = "application/json"
CT_SSE = "text/event-stream"
FINISH_REASONS = ("stop", "length")
READY_STATES = ("ready", "loading", "no_model")
CAPABILITY_TYPES = {
    "chat": bool,
    "stream": bool,
    "tools": bool,
    "json_schema": bool,
    "vision": bool,
    "multimodal": bool,
    "reasoning": str,
    "max_context_tokens": int,
    "max_output_tokens": int,
    "chat_template": str,
}
COMPLETION_KEYS = {"id", "object", "created", "model", "system_fingerprint", "choices", "usage"}
MESSAGE_KEYS = {"role", "content", "reasoning_content", "refusal"}
DELTA_KEYS = {"role", "content", "reasoning_content"}
ERROR_TOP_LEVEL_KEYS = {"error", "prompt_tokens", "max_tokens", "context_length", "request_id"}

# Operator-facing error messages must not carry any of these.
LEAK_PATTERNS = (
    (r"\b(?:java|kotlin|javax|android|dalvik)\.[A-Za-z_]", "qualified class name"),
    (r"\b[A-Z]\w*(?:Exception|Error)\b", "exception class name"),
    (r"(?<![\w.])/(?:data|storage|proc|sys|dev)/|\b[A-Za-z]:\\", "filesystem path"),
    (r"\.(?:gguf|lco|so|kt|java|cpp|h|dex|apk|bin|log)\b", "file name"),
    (r"Traceback|\bSIG[A-Z]{3,}\b|\b0x[0-9a-fA-F]{4,}\b", "crash detail"),
    (r"\b\d{1,3}(?:\.\d{1,3}){3}\b", "IPv4 literal"),
    (r"[\x00-\x08\x0b-\x1f\x7f]", "control character"),
)
LEAK_RES = [(re.compile(pattern), label) for pattern, label in LEAK_PATTERNS]


class Mismatch(Exception):
    """Carries the reason code; the codes are listed in docs/API_CONTRACT.md."""

    def __init__(self, reason, detail=""):
        super().__init__(f"{reason}: {detail}" if detail else reason)
        self.reason = reason
        self.detail = detail


def _is_int(value):
    return isinstance(value, int) and not isinstance(value, bool)


def _require(condition, reason, detail=""):
    if not condition:
        raise Mismatch(reason, detail)


def content_type(headers):
    return headers.get("content-type", "").split(";")[0].strip().lower()


def charset(headers):
    for part in headers.get("content-type", "").split(";")[1:]:
        key, _, value = part.strip().partition("=")
        if key.strip().lower() == "charset":
            return value.strip().strip('"').lower()
    return None


def _check_public_message(text):
    _require(len(text) <= 512, "error_message_too_long")
    for regex, label in LEAK_RES:
        _require(regex.search(text) is None, "error_message_leaks_internals", label)


def check_error_payload(payload, status, code_table, extra_allowed=()):
    """`{"error": {message, type, param, code}}` plus documented diagnostic keys."""
    _require(isinstance(payload, dict), "error_envelope_invalid")
    extra = sorted(set(payload) - ERROR_TOP_LEVEL_KEYS - set(extra_allowed))
    _require(not extra, "error_unexpected_keys", ",".join(extra))
    err = payload.get("error")
    _require(isinstance(err, dict), "error_envelope_invalid")
    for key in ("message", "type", "code"):
        _require(isinstance(err.get(key), str) and err[key], f"error_{key}_missing")
    _require(err.get("param") is None or isinstance(err["param"], str), "error_param_invalid")
    _check_public_message(err["message"])
    row = code_table.get(err["code"])
    _require(row is not None, "error_code_unknown", err["code"])
    want_status, want_type = row
    _require(err["type"] == want_type, "error_code_status_mismatch",
             f"{err['code']} has type {err['type']!r}, table says {want_type!r}")
    _require(status is None or status == want_status, "error_code_status_mismatch",
             f"{err['code']} returned HTTP {status}, table says {want_status}")
    return err


def check_usage(usage):
    _require(isinstance(usage, dict), "usage_invalid")
    for key in ("prompt_tokens", "completion_tokens", "total_tokens"):
        _require(_is_int(usage.get(key)) and usage[key] >= 0, "usage_invalid", key)
    total = usage["prompt_tokens"] + usage["completion_tokens"]
    _require(usage["total_tokens"] == total, "usage_total_mismatch",
             f"total_tokens={usage['total_tokens']} != {total}")
    for parent, field, limit in (("prompt_tokens_details", "cached_tokens", "prompt_tokens"),
                                 ("completion_tokens_details", "reasoning_tokens", "completion_tokens")):
        details = usage.get(parent)
        _require(isinstance(details, dict) and _is_int(details.get(field)), "usage_details_missing", parent)
        _require(0 <= details[field] <= usage[limit], "usage_invalid", field)


def check_finish_reason(value, expect, strict):
    _require(value in FINISH_REASONS, "invalid_finish_reason", repr(value))
    if strict and "finish_reason" in expect:
        _require(value == expect["finish_reason"], "finish_reason_mismatch", repr(value))


def check_requested_model(got, request):
    want = (request.get("json") or {}).get("model")
    _require(want is None or got == want, "model_mismatch", f"{got!r} != {want!r}")


def check_health(status, headers, body, expect, request, strict, code_table):
    _require(status == 200, "unexpected_status", f"HTTP {status}")
    _require(content_type(headers) == CT_JSON, "wrong_content_type", headers.get("content-type", ""))
    _require(body == {"status": "ok"}, "health_body_invalid")


def check_ready(status, headers, body, expect, request, strict, code_table):
    _require(content_type(headers) == CT_JSON, "wrong_content_type", headers.get("content-type", ""))
    state = body.get("status")
    _require(state in READY_STATES, "ready_state_invalid", repr(state))
    _require(state == expect.get("status"), "ready_state_mismatch", repr(state))
    allowed = {"status", "api_version", "model", "queue"} | ({"error"} if state != "ready" else set())
    _require(set(body) == allowed, "ready_keys_invalid", ",".join(sorted(set(body) ^ allowed)))
    _require(body["api_version"] == "v0", "api_version_unexpected", repr(body["api_version"]))
    model = body["model"]
    _require(model is None or (isinstance(model, dict) and set(model) == {"id", "loaded"}
                               and isinstance(model["id"], str) and model["id"]
                               and isinstance(model["loaded"], bool)), "ready_model_invalid")
    queue = body["queue"]
    _require(isinstance(queue, dict) and set(queue) == {"running", "depth", "capacity"},
             "ready_queue_invalid")
    _require(all(_is_int(queue[key]) and queue[key] >= 0 for key in queue), "ready_queue_invalid")
    _require(1 <= queue["capacity"] and queue["depth"] <= queue["capacity"] and queue["running"] <= 1,
             "ready_queue_inconsistent", json.dumps(queue))
    if state == "ready":
        _require(status == 200, "unexpected_status", f"HTTP {status}")
        _require(model is not None and model["loaded"], "ready_without_model")
    else:
        _require(status == 503, "unexpected_status", f"HTTP {status}")
        _require(headers.get("retry-after", "").isdigit(), "retry_after_missing")
        err = check_error_payload(body, status, code_table, {"status", "api_version", "model", "queue"})
        _require(err["code"] == "not_ready", "error_code_mismatch", err["code"])


def check_models(status, headers, body, expect, request, strict, code_table):
    _require(status == 200, "unexpected_status", f"HTTP {status}")
    _require(content_type(headers) == CT_JSON, "wrong_content_type", headers.get("content-type", ""))
    _require(set(body) == {"object", "data"} and body["object"] == "list"
             and isinstance(body["data"], list), "models_body_invalid")
    seen = set()
    for item in body["data"]:
        _require(isinstance(item, dict)
                 and set(item) == {"id", "object", "created", "owned_by", "capabilities"},
                 "model_entry_invalid")
        _require(isinstance(item["id"], str) and item["id"] and item["object"] == "model"
                 and _is_int(item["created"]) and isinstance(item["owned_by"], str),
                 "model_entry_invalid")
        _require(item["id"] not in seen, "model_entry_duplicate", item["id"])
        seen.add(item["id"])
        caps = item["capabilities"]
        _require(isinstance(caps, dict) and set(caps) == set(CAPABILITY_TYPES), "capabilities_invalid")
        for key, typ in CAPABILITY_TYPES.items():
            _require(type(caps[key]) is typ, "capabilities_invalid", key)
        _require(caps["reasoning"] in ("separate", "inline", "none"), "capabilities_invalid", "reasoning")
        _require(0 < caps["max_output_tokens"] <= caps["max_context_tokens"], "capabilities_inconsistent")


def check_completion(status, headers, body, expect, request, strict, code_table):
    _require(status == 200, "unexpected_status", f"HTTP {status}")
    _require(content_type(headers) == CT_JSON, "wrong_content_type", headers.get("content-type", ""))
    _require(set(body) == COMPLETION_KEYS, "completion_keys_invalid",
             ",".join(sorted(set(body) ^ COMPLETION_KEYS)))
    _require(body["object"] == "chat.completion" and isinstance(body["id"], str) and body["id"]
             and _is_int(body["created"]) and isinstance(body["model"], str)
             and isinstance(body["system_fingerprint"], str), "completion_envelope_invalid")
    choices = body["choices"]
    _require(isinstance(choices, list) and len(choices) == 1, "completion_choices_invalid")
    choice = choices[0]
    _require(isinstance(choice, dict) and set(choice) == {"index", "message", "logprobs", "finish_reason"}
             and choice["index"] == 0 and choice["logprobs"] is None, "completion_choice_invalid")
    check_finish_reason(choice["finish_reason"], expect, strict)
    message = choice["message"]
    _require(isinstance(message, dict) and set(message) == MESSAGE_KEYS
             and message["role"] == "assistant" and isinstance(message["content"], str)
             and (message["reasoning_content"] is None or isinstance(message["reasoning_content"], str)),
             "completion_message_invalid")
    check_requested_model(body["model"], request)
    check_usage(body["usage"])
    if strict and "content" in expect:
        _require(message["content"] == expect["content"], "content_mismatch")


def check_error_response(status, headers, body, expect, request, strict, code_table):
    _require(content_type(headers) == CT_JSON, "wrong_content_type", headers.get("content-type", ""))
    err = check_error_payload(body, status, code_table)
    _require(err["code"] == expect.get("code"), "error_code_mismatch", err["code"])
    if "param" in expect:
        _require(err.get("param") == expect["param"], "error_param_mismatch", repr(err.get("param")))
    if "retry_after" in expect:
        _require(headers.get("retry-after") == expect["retry_after"], "retry_after_mismatch",
                 repr(headers.get("retry-after")))


def parse_sse(body):
    """Strict SSE parse. Returns [(kind, value)] with ("comment", None) or ("data", str).

    UTF-8 is validated per event, not per chunk: that is the unit real clients decode
    (the openai SDK decodes each event after splitting on the blank line).
    """
    _require(body == b"" or body.endswith((b"\n\n", b"\r\n\r\n", b"\r\r")), "unterminated_frame")
    events = []
    for frame in body.replace(b"\r\n", b"\n").replace(b"\r", b"\n").split(b"\n\n"):
        if frame.strip() == b"":
            continue
        try:
            text = frame.decode("utf-8")
        except UnicodeDecodeError as exc:
            raise Mismatch("invalid_utf8_in_event", str(exc)) from None
        _require("\ufffd" not in text, "replacement_character")
        data_lines, has_comment = [], False
        for line in text.split("\n"):
            if line == "":
                continue
            if line.startswith(":"):
                events.append(("comment", None))
                has_comment = True
                continue
            field, _, value = line.partition(":")
            if value.startswith(" "):
                value = value[1:]
            if field == "data":
                data_lines.append(value)
            elif field == "event":
                _require(value == "message", "event_field_not_message", value)
            else:
                raise Mismatch("unexpected_sse_field", field)
        if data_lines:
            events.append(("data", "\n".join(data_lines)))
        elif not has_comment:
            raise Mismatch("frame_without_data")
    return events


def load_stream(body, request):
    events = parse_sse(body)
    data = [value for kind, value in events if kind == "data"]
    chunks, errors, seen_error = [], [], False
    done = [index for index, value in enumerate(data) if value.strip() == "[DONE]"]
    _require(done, "missing_done")
    _require(len(done) == 1, "multiple_done")
    _require(done[0] == len(data) - 1, "data_after_done")
    for value in data[:-1]:
        try:
            item = json.loads(value)
        except ValueError:
            raise Mismatch("event_not_json", value[:40]) from None
        _require(isinstance(item, dict), "event_not_json", value[:40])
        if "error" in item:
            errors.append(item)
            seen_error = True
        else:
            _require(not seen_error, "data_after_error")
            _require(item.get("object") == "chat.completion.chunk", "chunk_object_invalid")
            _require(isinstance(item.get("choices"), list), "chunk_choices_invalid")
            chunks.append(item)
    if chunks:
        envelope = [{key: chunk.get(key) for key in ("id", "created", "model", "system_fingerprint")}
                    for chunk in chunks]
        _require(all(item == envelope[0] for item in envelope), "inconsistent_chunk_envelope")
        check_requested_model(chunks[0].get("model"), request)
    deltas = []
    for chunk in chunks:
        _require(len(chunk["choices"]) <= 1, "chunk_choices_invalid")
        if not chunk["choices"]:
            continue
        choice = chunk["choices"][0]
        _require(isinstance(choice, dict) and choice.get("index") == 0
                 and isinstance(choice.get("delta"), dict) and choice.get("logprobs") is None,
                 "chunk_choice_invalid")
        deltas.append(choice)
    return {
        "chunks": chunks,
        "errors": errors,
        "deltas": deltas,
        "comments": sum(1 for kind, _ in events if kind == "comment"),
        "content": "".join(choice["delta"].get("content") or "" for choice in deltas),
        "reasoning": "".join(choice["delta"].get("reasoning_content") or "" for choice in deltas),
    }


def check_stream(status, headers, body, expect, request, strict, code_table):
    _require(status == 200, "unexpected_status", f"HTTP {status}")
    _require(content_type(headers) == CT_SSE, "wrong_content_type", headers.get("content-type", ""))
    _require(charset(headers) in (None, "utf-8"), "wrong_charset", repr(charset(headers)))
    stream = load_stream(body, request)
    _require(not stream["errors"], "stream_error_event",
             str(stream["errors"][0].get("error", {}).get("code")) if stream["errors"] else "")
    deltas = stream["deltas"]
    _require(deltas, "missing_role_chunk")
    _require(deltas[0]["delta"].get("role") == "assistant", "missing_role_chunk")
    for choice in deltas:
        _require(set(choice["delta"]) <= DELTA_KEYS, "delta_key_unknown")
    usage_chunks = [chunk for chunk in stream["chunks"] if not chunk["choices"]]
    _require(len(usage_chunks) <= 1, "multiple_usage_chunks")
    _require(all("usage" in chunk for chunk in usage_chunks), "usage_chunk_without_usage")
    _require(not any("usage" in chunk for chunk in stream["chunks"] if chunk["choices"]),
             "usage_chunk_has_choices")
    finished = [(index, choice) for index, choice in enumerate(deltas)
                if choice.get("finish_reason") is not None]
    _require(finished, "missing_finish_chunk")
    _require(len(finished) == 1, "multiple_finish_chunks")
    position, final = finished[0]
    _require(position == len(deltas) - 1, "data_after_finish")
    _require(all(not value for value in final["delta"].values()), "finish_chunk_has_delta")
    check_finish_reason(final["finish_reason"], expect, strict)
    wants_usage = bool((request.get("json") or {}).get("stream_options", {}).get("include_usage"))
    _require(bool(usage_chunks) == wants_usage, "usage_not_requested" if not wants_usage else "usage_missing")
    if usage_chunks:
        check_usage(usage_chunks[0]["usage"])
    stream["usage"] = usage_chunks[0]["usage"] if usage_chunks else None
    if strict:
        for key in ("content", "reasoning", "usage", "comments"):
            if key in expect:
                _require(stream[key] == expect[key], f"{key}_mismatch")
    return stream


def check_stream_error(status, headers, body, expect, request, strict, code_table):
    _require(status == 200, "unexpected_status", f"HTTP {status}")
    _require(content_type(headers) == CT_SSE, "wrong_content_type", headers.get("content-type", ""))
    _require(charset(headers) in (None, "utf-8"), "wrong_charset", repr(charset(headers)))
    stream = load_stream(body, request)
    _require(len(stream["errors"]) == 1, "error_event_count", str(len(stream["errors"])))
    _require(all(choice.get("finish_reason") is None for choice in stream["deltas"]),
             "finish_after_error")
    err = check_error_payload(stream["errors"][0], None, code_table)
    _require(err["code"] == expect.get("code"), "error_code_mismatch", err["code"])
    if strict and "content" in expect:
        _require(stream["content"] == expect["content"], "content_mismatch")
    return stream


def parse_json_body(status, headers, body):
    _require(content_type(headers) == CT_JSON, "wrong_content_type", headers.get("content-type", ""))
    try:
        payload = json.loads(body.decode("utf-8"))
    except UnicodeDecodeError:
        raise Mismatch("invalid_utf8_body") from None
    except ValueError:
        raise Mismatch("body_not_json") from None
    _require(isinstance(payload, dict), "body_not_object")
    return payload


RULES = {
    "health": check_health,
    "ready": check_ready,
    "models": check_models,
    "completion": check_completion,
    "error": check_error_response,
    "stream": check_stream,
    "stream_error": check_stream_error,
}


def check_response(case, response, code_table, strict=True, canary=None):
    """Validate one response against its case. Returns what was observed."""
    status = response["status"]
    headers = {key.lower(): str(value) for key, value in response["headers"].items()}
    body = response["body"]
    expect = case.get("expect", {})
    rule = expect.get("rule")
    _require(rule in RULES, "checker_rule_unknown", repr(rule))
    if canary:
        _require(canary.encode("utf-8") not in body, "canary_leaked")
    if rule in ("stream", "stream_error"):
        stream = RULES[rule](status, headers, body, expect, case.get("request", {}), strict, code_table)
        return {"status": status, "content": stream["content"], "reasoning": stream["reasoning"],
                "events": len(stream["chunks"]) + len(stream["errors"])}
    payload = parse_json_body(status, headers, body)
    RULES[rule](status, headers, payload, expect, case.get("request", {}), strict, code_table)
    observed = {"status": status}
    if rule == "completion":
        observed["content"] = payload["choices"][0]["message"]["content"]
        observed["finish_reason"] = payload["choices"][0]["finish_reason"]
    elif rule == "error":
        observed["code"] = payload["error"]["code"]
    elif rule == "ready":
        observed["state"] = payload["status"]
    return observed


def vector_response(case):
    response = case["response"]
    if "stream_b64" in response:
        body = base64.b64decode(response["stream_b64"])
    else:
        body = json.dumps(response["json"], ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    return {"status": response["status"], "headers": response["headers"], "body": body}


def evaluate(case, response, code_table, strict=True, canary=None):
    reject = case.get("expect", {}).get("reject")
    try:
        observed = check_response(case, response, code_table, strict, canary)
    except Mismatch as mismatch:
        if reject == mismatch.reason:
            return "reject", mismatch.reason, {}
        return "FAIL", mismatch.reason + (f" ({mismatch.detail})" if mismatch.detail else ""), {}
    return ("FAIL", "accepted a negative control", {}) if reject else ("pass", "", observed)


def send(base_url, case, token, limits, timeout):
    """Send one case. The token leaves this process only inside the Authorization header."""
    request = case["request"]
    url = urllib.parse.urlsplit(base_url)
    conn = http.client.HTTPConnection(url.hostname, url.port or 80, timeout=timeout)
    headers = {"accept": "text/event-stream" if case["kind"] == "stream" else "application/json",
               # Lets the wire-level test double replay this case; ignored by real servers.
               "x-test-case": case["id"]}
    auth = case.get("auth", "bearer")
    if auth in ("bearer", "wrong"):
        headers["authorization"] = "Bearer " + (token if auth == "bearer" else "0" * len(token))
    elif auth == "basic":
        headers["authorization"] = "Basic " + base64.b64encode(b"user:placeholder").decode("ascii")
    if "host" in request:
        headers["host"] = request["host"]
    headers.update({key.lower(): value for key, value in request.get("headers", {}).items()})
    body = None
    if "json" in request:
        body = json.dumps(request["json"], ensure_ascii=False).encode("utf-8")
        headers.setdefault("content-type", CT_JSON)
    elif "body_b64" in request:
        body = base64.b64decode(request["body_b64"])
    elif request.get("oversize"):
        body = b" " * (limits["max_request_bytes"] + 1)
        headers.setdefault("content-type", CT_JSON)
    if body is not None:
        headers["content-length"] = str(len(body))
    pending = None
    try:
        conn.request(request["method"], request["path"], body=body, headers=headers)
    except (OSError, http.client.HTTPException) as exc:
        pending = exc  # a server may answer and close while a rejected body is still arriving
    try:
        response = conn.getresponse()
        data = response.read()
    except (OSError, http.client.HTTPException) as exc:
        cause = pending or exc
        raise Mismatch("transport_error", f"{type(cause).__name__}: {cause}") from None
    finally:
        conn.close()
    return {"status": response.status, "headers": dict(response.getheaders()), "body": data}


def read_curl_headers(path):
    status, headers = None, {}
    with open(path, encoding="iso-8859-1") as handle:
        for line in handle.read().splitlines():
            if line.startswith("HTTP/"):
                status, headers = int(line.split()[1]), {}
            elif ":" in line and not line.startswith(" "):
                key, _, value = line.partition(":")
                headers[key.strip()] = value.strip()
    return status, headers


def load_token(args):
    if args.token_file:
        with open(args.token_file, encoding="utf-8") as handle:
            return handle.read().strip()
    if args.token_env:
        return os.environ.get(args.token_env, "").strip()
    return ""


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--fixtures", required=True)
    parser.add_argument("--only", default="", help="substring filter on case ids")
    parser.add_argument("--case", help="capture mode: id of the case the response belongs to")
    parser.add_argument("--response-file")
    parser.add_argument("--headers-file")
    parser.add_argument("--live", metavar="BASE_URL")
    parser.add_argument("--token-file")
    parser.add_argument("--token-env")
    parser.add_argument("--timeout", type=float, default=180.0)
    parser.add_argument("--canary", help="text that must never appear in a response body")
    parser.add_argument("--strict", action="store_true", help="compare generated text with the vectors")
    parser.add_argument("--json-report", help="write one JSON line per case to this file")
    args = parser.parse_args(argv)

    with open(args.fixtures, encoding="utf-8") as handle:
        doc = json.load(handle)
    if doc.get("schema") != SCHEMA:
        print(f"unsupported fixture schema {doc.get('schema')!r}", file=sys.stderr)
        return 2
    code_table = doc["error_code_table"]
    cases = [case for case in doc["cases"] if args.only in case["id"]]
    rows = []

    def record(case, verdict, reason, observed):
        rows.append({"id": case["id"], "verdict": verdict, "reason": reason, **observed})
        print(f"{verdict:6} {case['id']:42} {reason}")

    try:
        if args.case:
            # Capture mode: one recorded response, compared in full unless --strict is off.
            case = next((item for item in cases if item["id"] == args.case), None)
            if case is None:
                print(f"case {args.case!r} not found", file=sys.stderr)
                return 3
            with open(args.response_file, "rb") as handle:
                body = handle.read()
            status, headers = read_curl_headers(args.headers_file) if args.headers_file else (None, {})
            verdict, reason, observed = evaluate(case, {"status": status, "headers": headers, "body": body},
                                                 code_table, args.strict, args.canary)
            record(case, verdict, reason, observed)
        elif args.live:
            # Live mode: positive cases only. The negative controls mutate recorded
            # responses and are meant for parsers and clients, not for a server.
            cases = [case for case in cases if not case.get("expect", {}).get("reject")]
            token = load_token(args)
            for case in cases:
                try:
                    response = send(args.live, case, token, doc.get("limits", {}), args.timeout)
                except Mismatch as mismatch:
                    record(case, "FAIL", mismatch.reason + f" ({mismatch.detail})", {})
                    continue
                verdict, reason, observed = evaluate(case, response, code_table, args.strict,
                                                      args.canary or (token or None))
                record(case, verdict, reason, observed)
        else:
            # Fixture mode: the vectors themselves, in full strictness.
            for case in cases:
                verdict, reason, observed = evaluate(case, vector_response(case), code_table, True,
                                                      args.canary)
                record(case, verdict, reason, observed)
    except (OSError, ValueError, KeyError) as exc:
        print(f"error: {type(exc).__name__}: {exc}", file=sys.stderr)
        return 2

    if args.json_report:
        with open(args.json_report, "w", encoding="utf-8", newline="\n") as handle:
            for row in rows:
                handle.write(json.dumps(row, ensure_ascii=False) + "\n")
    failed = sum(1 for row in rows if row["verdict"] == "FAIL")
    counts = {name: sum(1 for row in rows if row["verdict"] == name) for name in ("pass", "reject")}
    print(f"RESULT pass={counts['pass']} rejected_as_expected={counts['reject']} failed={failed}")
    if not rows:
        return 3
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
