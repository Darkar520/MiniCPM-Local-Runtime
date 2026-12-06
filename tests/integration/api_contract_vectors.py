#!/usr/bin/env python3
"""Generate the golden wire vectors of the MiniCPM local API contract v0.

Usage: python tests/integration/api_contract_vectors.py tests/fixtures/api_contract_v0.json
(stdlib only, deterministic). The vectors validate parsers and clients against
docs/API_CONTRACT.md. They are NOT evidence of any server, model or device.
"""

import base64
import json
import sys

MODEL = "minicpm5-15b-a2.5b-q3_gud-lco"
FP = "omni_eefebf4e399a_arm64"
CID = "chatcmpl-0123456789abcdef0123456789abcdef"
CID2 = "chatcmpl-ffffffffffffffffffffffffffffffff"
CREATED = 1733333333
CT_JSON = "application/json; charset=utf-8"
CT_SSE = "text/event-stream; charset=utf-8"
SSE_HEADERS = {"content-type": CT_SSE, "cache-control": "no-cache"}
MISSING_KEY = "Missing bearer credential. Use: Authorization: Bearer <token>"


def err(status, type_, code, message, param=None, retry_after=None, **extra):
    headers = {"content-type": CT_JSON}
    if retry_after:
        headers["retry-after"] = retry_after
    body = {"error": {"message": message, "type": type_, "param": param, "code": code}}
    body.update(extra)
    return {"status": status, "headers": headers, "json": body}


def frame(obj):
    return "data: " + json.dumps(obj, ensure_ascii=False, separators=(",", ":")) + "\n\n"


def envelope(delta=None, finish=None, choices=None):
    if choices is None:
        choices = [{"index": 0, "delta": delta, "logprobs": None, "finish_reason": finish}]
    return {"id": CID, "object": "chat.completion.chunk", "created": CREATED, "model": MODEL,
            "system_fingerprint": FP, "choices": choices}


USAGE = {"prompt_tokens": 12, "completion_tokens": 9, "total_tokens": 21,
         "prompt_tokens_details": {"cached_tokens": 4},
         "completion_tokens_details": {"reasoning_tokens": 2}}

# Spanish accented text, CJK, a 4-byte emoji and a ZWJ sequence: exercises UTF-8 holdback.
CONTENT = "\u00a1Hola, \u00f1and\u00fa! \u4f60\u597d \U0001f9a4 \U0001f468\u200d\U0001f469\u200d\U0001f467"
REASONING = "Pienso: 2+2."
REASONING_DELTAS = ["Pienso: ", "2+2."]
CONTENT_DELTAS = ["\u00a1Ho", "la, \u00f1an", "d\u00fa! \u4f60", "\u597d", " \U0001f9a4",
                  " \U0001f468\u200d\U0001f469\u200d\U0001f467"]

F_ROLE = frame(envelope({"role": "assistant", "reasoning_content": ""}))
F_REASON = [frame(envelope({"reasoning_content": part})) for part in REASONING_DELTAS]
F_CONTENT = [frame(envelope({"content": part})) for part in CONTENT_DELTAS]
F_FINISH = frame(envelope({}, "stop"))
F_USAGE = frame(dict(envelope(choices=[]), usage=USAGE))
F_DONE = "data: [DONE]\n\n"


def frames(with_keepalive=True, with_usage=True):
    out = [": keep-alive\n\n"] if with_keepalive else []
    out += [F_ROLE] + F_REASON + F_CONTENT + [F_FINISH]
    if with_usage:
        out.append(F_USAGE)
    return out + [F_DONE]


def b64(data):
    return base64.b64encode(data).decode("ascii")


chat_req = {"model": MODEL, "messages": [{"role": "user", "content": "Di hola"}], "stream": True,
            "stream_options": {"include_usage": True}, "max_tokens": 64, "temperature": 0.7,
            "top_p": 1.0, "chat_template_kwargs": {"enable_thinking": True}}
plain_req = {"model": MODEL, "messages": [{"role": "user", "content": "Di hola"}], "stream": True}
nonstream_req = {"model": MODEL, "messages": [{"role": "user", "content": "Di hola"}], "max_tokens": 64}

completion = {"id": CID, "object": "chat.completion", "created": CREATED, "model": MODEL,
              "system_fingerprint": FP,
              "choices": [{"index": 0, "logprobs": None, "finish_reason": "stop",
                           "message": {"role": "assistant", "content": CONTENT,
                                       "reasoning_content": REASONING, "refusal": None}}],
              "usage": USAGE}

length_completion = {"id": CID, "object": "chat.completion", "created": CREATED, "model": MODEL,
                     "system_fingerprint": FP,
                     "choices": [{"index": 0, "logprobs": None, "finish_reason": "length",
                                  "message": {"role": "assistant", "content": "Texto truncado a prop\u00f3sito",
                                              "reasoning_content": None, "refusal": None}}],
                     "usage": {"prompt_tokens": 4090, "completion_tokens": 64, "total_tokens": 4154,
                               "prompt_tokens_details": {"cached_tokens": 0},
                               "completion_tokens_details": {"reasoning_tokens": 0}}}

model_caps = {"chat": True, "stream": True, "tools": False, "json_schema": False, "vision": False,
              "multimodal": False, "reasoning": "separate", "max_context_tokens": 4096,
              "max_output_tokens": 4096, "chat_template": "minicpm5"}
models = {"object": "list", "data": [{"id": MODEL, "object": "model", "created": CREATED,
                                      "owned_by": "minicpm-local-runtime", "capabilities": model_caps}]}
QUEUE_IDLE = {"running": 0, "depth": 0, "capacity": 4}


def ready(status, model, queue=None):
    return {"status": status, "api_version": "v0", "model": model, "queue": queue or QUEUE_IDLE}


def not_ready(status, model):
    return {"status": 503, "headers": {"content-type": CT_JSON, "retry-after": "2"},
            "json": dict(ready(status, model),
                         error={"message": "runtime not ready", "type": "unavailable_error",
                                "param": None, "code": "not_ready"})}


def queue_timeout():
    return err(503, "unavailable_error", "queue_timeout",
               "Request waited longer than the queue timeout.", retry_after="2")


def get(path):
    return {"method": "GET", "path": path}


def _split_auth(request):
    request = dict(request)
    return request, request.pop("auth", "bearer")


def jcase(cid, request, response, **expect):
    request, auth = _split_auth(request)
    return {"id": cid, "kind": "json", "auth": auth, "request": request,
            "response": response, "expect": expect}


def scase(cid, request, raw, **expect):
    request, auth = _split_auth(request)
    return {"id": cid, "kind": "stream", "auth": auth, "request": request,
            "response": {"status": 200, "headers": dict(SSE_HEADERS), "stream_b64": b64(raw)},
            "expect": expect}


POST = {"method": "POST", "path": "/v1/chat/completions", "json": nonstream_req}
STREAM_POST = {"method": "POST", "path": "/v1/chat/completions", "json": chat_req}

CASES = [
    {"id": "T07-health", "kind": "json", "auth": "none", "request": get("/health"),
     "response": {"status": 200, "headers": {"content-type": CT_JSON}, "json": {"status": "ok"}},
     "expect": {"rule": "health"}},
    jcase("T07-ready-ok", get("/ready"),
          {"status": 200, "headers": {"content-type": CT_JSON},
           "json": ready("ready", {"id": MODEL, "loaded": True})}, rule="ready", status="ready"),
    jcase("T07-ready-busy", get("/ready"),
          {"status": 200, "headers": {"content-type": CT_JSON},
           "json": ready("ready", {"id": MODEL, "loaded": True},
                         {"running": 1, "depth": 2, "capacity": 4})}, rule="ready", status="ready"),
    jcase("T07-ready-loading", get("/ready"),
          not_ready("loading", {"id": MODEL, "loaded": False}), rule="ready", status="loading"),
    jcase("T07-ready-no-model", get("/ready"), not_ready("no_model", None),
          rule="ready", status="no_model"),
    jcase("T07-models", get("/v1/models"),
          {"status": 200, "headers": {"content-type": CT_JSON}, "json": models}, rule="models"),
    jcase("T07-models-empty", get("/v1/models"),
          {"status": 200, "headers": {"content-type": CT_JSON}, "json": {"object": "list", "data": []}},
          rule="models"),
    jcase("T01-nonstream-happy", POST,
          {"status": 200, "headers": {"content-type": CT_JSON}, "json": completion},
          rule="completion", content=CONTENT, finish_reason="stop"),
    jcase("T01-nonstream-length", POST,
          {"status": 200, "headers": {"content-type": CT_JSON}, "json": length_completion},
          rule="completion", finish_reason="length"),
    scase("T02-stream-happy", STREAM_POST, "".join(frames()).encode("utf-8"),
          rule="stream", content=CONTENT, reasoning=REASONING, finish_reason="stop", usage=USAGE,
          comments=1),
    scase("T09-stream-plain-no-usage",
          {"method": "POST", "path": "/v1/chat/completions", "json": plain_req},
          "".join(frames(False, False)).encode("utf-8"),
          rule="stream", content=CONTENT, reasoning=REASONING, finish_reason="stop", usage=None,
          comments=0),
    {"id": "T08-missing-key", "kind": "json", "auth": "none", "request": POST,
     "response": err(401, "authentication_error", "invalid_api_key", MISSING_KEY),
     "expect": {"rule": "error", "code": "invalid_api_key"}},
    jcase("T08-wrong-key", dict(POST, auth="wrong"),
          err(401, "authentication_error", "invalid_api_key", "Invalid bearer credential."),
          rule="error", code="invalid_api_key"),
    {"id": "T08-wrong-scheme", "kind": "json", "auth": "basic", "request": POST,
     "response": err(401, "authentication_error", "invalid_api_key", MISSING_KEY),
     "expect": {"rule": "error", "code": "invalid_api_key"}},
    {"id": "T08-ready-no-key", "kind": "json", "auth": "none", "request": get("/ready"),
     "response": err(401, "authentication_error", "invalid_api_key", MISSING_KEY),
     "expect": {"rule": "error", "code": "invalid_api_key"}},
    jcase("T08-bad-host", dict(get("/ready"), host="evil.example:8080"),
          err(403, "permission_error", "host_not_allowed", "Host header not allowed for the local API."),
          rule="error", code="host_not_allowed"),
    {"id": "T10-invalid-json", "kind": "raw", "auth": "bearer",
     "request": {"method": "POST", "path": "/v1/chat/completions", "headers": {"content-type": CT_JSON},
                 "body_b64": b64(b'{"model": "x", ')},
     "response": err(400, "invalid_request_error", "invalid_json", "Request body is not valid JSON."),
     "expect": {"rule": "error", "code": "invalid_json"}},
    jcase("T10-unknown-parameter", dict(POST, json=dict(nonstream_req, temperature_fake=0.5)),
          err(400, "invalid_request_error", "unknown_parameter", "Unknown parameter.",
              param="temperature_fake"),
          rule="error", code="unknown_parameter", param="temperature_fake"),
    jcase("T10-unsupported-parameter",
          dict(POST, json=dict(nonstream_req, tools=[{"type": "function", "function": {"name": "f"}}])),
          err(400, "invalid_request_error", "unsupported_parameter",
              "Parameter is known but not supported by the loaded runtime.", param="tools"),
          rule="error", code="unsupported_parameter", param="tools"),
    jcase("T10-invalid-value", dict(POST, json=dict(nonstream_req, temperature=7)),
          err(400, "invalid_request_error", "invalid_value", "Value out of range.", param="temperature"),
          rule="error", code="invalid_value", param="temperature"),
    jcase("T10-model-not-found", dict(POST, json=dict(nonstream_req, model="gpt-4o-mini")),
          err(404, "not_found_error", "model_not_found", "The requested model is not loaded."),
          rule="error", code="model_not_found"),
    {"id": "T10-wrong-content-type", "kind": "raw", "auth": "bearer",
     "request": {"method": "POST", "path": "/v1/chat/completions", "headers": {"content-type": "text/plain"},
                 "body_b64": b64(json.dumps(nonstream_req).encode("utf-8"))},
     "response": err(415, "invalid_request_error", "unsupported_media_type",
                     "Content-Type must be application/json."),
     "expect": {"rule": "error", "code": "unsupported_media_type"}},
    jcase("T10-method-not-allowed", get("/v1/chat/completions"),
          err(405, "invalid_request_error", "method_not_allowed", "Method not allowed."),
          rule="error", code="method_not_allowed"),
    jcase("T10-route-not-found", get("/v1/nope"),
          err(404, "not_found_error", "not_found", "Unknown route."), rule="error", code="not_found"),
    {"id": "T11-payload-too-large", "kind": "raw", "auth": "bearer",
     "request": {"method": "POST", "path": "/v1/chat/completions", "headers": {"content-type": CT_JSON},
                 "body_b64": "", "oversize": True},
     "response": err(413, "invalid_request_error", "payload_too_large",
                     "Request body exceeds the configured limit."),
     "expect": {"rule": "error", "code": "payload_too_large"}},
    jcase("T11-queue-full", POST,
          err(429, "rate_limit_error", "queue_full", "Queue is full.", retry_after="1"),
          rule="error", code="queue_full", retry_after="1"),
    jcase("T11-queue-timeout-nonstream", POST, queue_timeout(), rule="error", code="queue_timeout"),
    jcase("T19-context-exceeded", dict(POST, json=dict(nonstream_req, max_tokens=4096)),
          err(400, "invalid_request_error", "context_length_exceeded",
              "Prompt plus max_tokens exceeds the effective context.", param="max_tokens",
              prompt_tokens=4090, max_tokens=4096, context_length=4096),
          rule="error", code="context_length_exceeded", param="max_tokens"),
    jcase("T10-engine-error-nonstream", POST,
          err(500, "server_error", "engine_error", "The engine failed while processing the request."),
          rule="error", code="engine_error"),
    # Nothing has been written while a request waits in the queue: a stream request that
    # never starts gets a real HTTP status, exactly like a non-stream one.
    jcase("T18-queue-timeout-stream-request", STREAM_POST, queue_timeout(),
          rule="error", code="queue_timeout", retry_after="2"),
]

ERR500 = {"error": {"message": "The engine failed while processing the request.",
                    "type": "server_error", "param": None, "code": "engine_error"}}
PARTIAL = F_ROLE + frame(envelope({"content": "par"}))


def stream_error(code, type_, message):
    return ": keep-alive\n\n" + frame({"error": {"message": message, "type": type_,
                                                 "param": None, "code": code}}) + F_DONE


CASES += [
    scase("T10-stream-engine-error", STREAM_POST, (PARTIAL + frame(ERR500) + F_DONE).encode("utf-8"),
          rule="stream_error", code="engine_error", content="par"),
    scase("T20-stream-model-unloaded", STREAM_POST,
          stream_error("model_unloaded", "unavailable_error",
                       "The model was unloaded while the request was in flight.").encode("utf-8"),
          rule="stream_error", code="model_unloaded"),
]

# ---- negative controls: the checker must reject each one with the `expect.reject` reason ----
F = frames()
HAPPY_EXPECT = {"rule": "stream", "content": CONTENT, "reasoning": REASONING, "finish_reason": "stop",
                "usage": USAGE, "comments": 1}


def neg(cid, reason, frame_list, headers=None):
    return {"id": cid, "kind": "stream", "auth": "bearer", "request": STREAM_POST,
            "response": {"status": 200, "headers": dict(SSE_HEADERS, **(headers or {})),
                         "stream_b64": b64("".join(frame_list).encode("utf-8"))},
            "expect": dict(HAPPY_EXPECT, reject=reason)}


def negb(cid, reason, raw):
    """Like neg(), for controls whose bytes cannot be expressed as a list of text frames."""
    return {"id": cid, "kind": "stream", "auth": "bearer", "request": STREAM_POST,
            "response": {"status": 200, "headers": dict(SSE_HEADERS), "stream_b64": b64(raw)},
            "expect": dict(HAPPY_EXPECT, reject=reason)}


def swap(old, new):
    out = list(F)
    out[out.index(old)] = new
    return out


# N01: one event carries the first two bytes of a 4-byte emoji and the next one the rest.
_target = frame(envelope({"content": CONTENT_DELTAS[4]})).encode("utf-8")
_head, _tail = _target.split(CONTENT_DELTAS[4].encode("utf-8"))
SPLIT_A = _head + b"\xf0\x9f" + _tail
SPLIT_B = frame(envelope({"content": "@@"})).encode("utf-8").replace(b"@@", b"\xa6\xa4")
SPLIT_FRAMES = [SPLIT_A + SPLIT_B if item.encode("utf-8") == _target else item.encode("utf-8")
                for item in F]

NEG = [
    negb("N01-split-utf8-across-events", "invalid_utf8_in_event", b"".join(SPLIT_FRAMES)),
    neg("N02-missing-done", "missing_done", F[:-1]),
    neg("N03-double-done", "multiple_done", F + [F_DONE]),
    neg("N04-text-after-done", "data_after_done", F + [frame(envelope({"content": "x"}))]),
    neg("N05-missing-finish-chunk", "missing_finish_chunk", [item for item in F if item != F_FINISH]),
    neg("N06-finish-with-delta", "finish_chunk_has_delta",
        swap(F_FINISH, frame(envelope({"content": "x"}, "stop")))),
    neg("N07-invalid-finish-reason", "invalid_finish_reason",
        swap(F_FINISH, frame(envelope({}, "cancelled")))),
    neg("N08-missing-first-role", "missing_role_chunk", [item for item in F if item != F_ROLE]),
    neg("N09-id-changes-mid-stream", "inconsistent_chunk_envelope",
        swap(F_CONTENT[1], F_CONTENT[1].replace(CID, CID2))),
    neg("N10-replacement-char", "replacement_character",
        swap(F_CONTENT[2], frame(envelope({"content": CONTENT_DELTAS[2].replace("\u00fa", "\ufffd")})))),
    neg("N11-event-not-json", "event_not_json",
        swap(F_ROLE, F_ROLE.replace('data: {"id"', "data: {id", 1))),
    negb("N12-frame-with-single-newline", "unterminated_frame", F_ROLE[:-1].encode("utf-8")),
    neg("N13-usage-with-choices", "usage_chunk_has_choices",
        swap(F_USAGE, frame(dict(envelope(choices=[{"index": 0, "delta": {}, "logprobs": None,
                                                     "finish_reason": None}]), usage=USAGE)))),
    neg("N14-wrong-content-type", "wrong_content_type", F, headers={"content-type": "text/plain"}),
    neg("N15-usage-total-mismatch", "usage_total_mismatch",
        swap(F_USAGE, frame(dict(envelope(choices=[]), usage=dict(USAGE, total_tokens=22))))),
    neg("N16-event-field-not-message", "event_field_not_message", ["event: ping\n" + F_ROLE] + F[1:]),
]


def negj(cid, response, rule, reject, **expect):
    return {"id": cid, "kind": "json", "auth": "bearer", "request": POST, "response": response,
            "expect": dict(expect, rule=rule, reject=reject)}


NEG_JSON = [
    negj("N20-error-status-code-mismatch",
         err(404, "not_found_error", "invalid_json", "Request body is not valid JSON."),
         "error", "error_code_status_mismatch", code="invalid_json"),
    negj("N21-error-leaks-internals",
         err(500, "server_error", "engine_error",
             "java.lang.IllegalStateException at com.example.Foo(Foo.kt:12) /data/user/0/app/x.gguf"),
         "error", "error_message_leaks_internals", code="engine_error"),
    negj("N22-completion-usage-mismatch",
         {"status": 200, "headers": {"content-type": CT_JSON},
          "json": dict(completion, usage=dict(USAGE, total_tokens=99))},
         "completion", "usage_total_mismatch", finish_reason="stop"),
    negj("N23-completion-wrong-model",
         {"status": 200, "headers": {"content-type": CT_JSON}, "json": dict(completion, model="other")},
         "completion", "model_mismatch", finish_reason="stop"),
    negj("N24-error-with-null-code",
         err(400, "invalid_request_error", None, "Request body is not valid JSON."),
         "error", "error_code_missing", code=None),
]

CODE_TABLE = {
    "invalid_api_key": [401, "authentication_error"],
    "host_not_allowed": [403, "permission_error"],
    "invalid_json": [400, "invalid_request_error"],
    "unknown_parameter": [400, "invalid_request_error"],
    "unsupported_parameter": [400, "invalid_request_error"],
    "invalid_value": [400, "invalid_request_error"],
    "context_length_exceeded": [400, "invalid_request_error"],
    "model_not_found": [404, "not_found_error"],
    "not_found": [404, "not_found_error"],
    "method_not_allowed": [405, "invalid_request_error"],
    "unsupported_media_type": [415, "invalid_request_error"],
    "payload_too_large": [413, "invalid_request_error"],
    "queue_full": [429, "rate_limit_error"],
    "queue_timeout": [503, "unavailable_error"],
    "not_ready": [503, "unavailable_error"],
    "model_unloaded": [503, "unavailable_error"],
    "engine_error": [500, "server_error"],
}

LIMITS = {"max_request_bytes": 1048576, "max_messages": 256, "queue_capacity": 4,
          "queue_timeout_s": 120, "keepalive_ms": 1000}


def main(argv=None):
    argv = sys.argv[1:] if argv is None else argv
    if len(argv) != 1:
        print(__doc__)
        return 2
    out = {
        "schema": "minicpm-api-contract-fixtures/v0",
        "contract": "docs/API_CONTRACT.md",
        "note": "Golden wire vectors for the proposed contract. They validate parsers and clients; "
                "they are NOT evidence of any server implementation.",
        "model_id": MODEL,
        "error_code_table": CODE_TABLE,
        "limits": LIMITS,
        "cases": CASES + NEG + NEG_JSON,
    }
    with open(argv[0], "w", encoding="utf-8", newline="\n") as handle:
        json.dump(out, handle, ensure_ascii=False, indent=1)
        handle.write("\n")
    print("cases:", len(out["cases"]), "| positive:", len(CASES), "| negative:", len(NEG) + len(NEG_JSON),
          "| stream bytes:", len("".join(frames()).encode("utf-8")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
