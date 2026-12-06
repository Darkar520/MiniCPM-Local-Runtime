#!/usr/bin/env python3
"""Client-compatibility run for the MiniCPM local API contract (docs/API_CONTRACT.md, v0).

Starts the wire-level test double (api_contract_mock.py) on 127.0.0.1 and drives the
golden vectors through real third-party clients:
  * openai Python SDK  (reference client of the OpenAI wire contract)
  * httpx              (plain HTTP client, for requests the SDK cannot express)

A pass proves that the vectors are accepted by those clients and that the SDK exposes the
documented fields and error codes. It proves nothing about a real server, model or device.
The negative controls (N*) are replayed, not asserted: the run records how the SDK behaves
when a server violates the contract (last table of the output).

Requires `openai` and `httpx`. Exit codes: 0 pass, 1 failure, 3 dependencies missing.
"""

import base64
import json
import os
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
FIXTURES = os.path.normpath(os.path.join(HERE, "..", "fixtures", "api_contract_v0.json"))
sys.path.insert(0, HERE)
import api_contract_check as checker  # noqa: E402
import api_contract_mock as mock  # noqa: E402
TOKEN = "contract-test-placeholder"  # accepted by the double; not a credential
SDK_PARAMS = {"model", "messages", "stream", "stream_options", "max_tokens", "temperature", "top_p"}
SDK_ERROR_CASES = (
    "T08-wrong-key", "T10-unknown-parameter", "T10-unsupported-parameter", "T10-invalid-value",
    "T10-model-not-found", "T11-queue-full", "T11-queue-timeout-nonstream",
    "T18-queue-timeout-stream-request", "T19-context-exceeded", "T10-engine-error-nonstream",
)
STREAM_ERROR_CASES = ("T10-stream-engine-error", "T20-stream-model-unloaded")
HTTPX_CASES = (
    "T07-health", "T07-ready-ok", "T07-ready-busy", "T07-ready-loading", "T07-ready-no-model",
    "T07-models", "T07-models-empty", "T08-missing-key", "T08-ready-no-key", "T08-wrong-scheme",
    "T08-bad-host", "T10-invalid-json", "T10-wrong-content-type", "T10-method-not-allowed",
    "T10-route-not-found", "T11-payload-too-large",
)
RESULTS = []


class Double:
    """Runs the wire-level test double as a child process."""

    def __enter__(self):
        self.process, self.base = mock.start(FIXTURES, delay_ms=2)
        return self

    def __exit__(self, *exc_info):
        self.process.terminate()
        self.process.wait(timeout=10)


def check(name, condition, detail=""):
    RESULTS.append(condition)
    print(f"{'pass  ' if condition else 'FAIL  '} {name}" + ("" if condition else f"  [{detail}]"))


def headers_for(case):
    headers = {"x-test-case": case["id"]}
    if case.get("auth") == "wrong":
        headers["Authorization"] = "Bearer " + "0" * len(TOKEN)
    return headers


def params_for(case):
    body = dict(case["request"]["json"])
    extra_body = {key: body.pop(key) for key in list(body) if key not in SDK_PARAMS}
    return dict(body, extra_body=extra_body)


def sdk_consume(client, case):
    """Stream one case the way a typical SDK consumer does. Characterises, never raises."""
    observed = {"raised": None, "content": "", "reasoning": "", "finish": None, "role": None,
                "usage": None, "events": 0, "first_text_s": None}
    started = time.perf_counter()
    try:
        stream = client.chat.completions.create(extra_headers=headers_for(case), **params_for(case))
        for chunk in stream:
            observed["events"] += 1
            if not chunk.choices:
                observed["usage"] = chunk.usage
                continue
            delta = chunk.choices[0].delta
            observed["role"] = observed["role"] or delta.role
            if delta.content:
                if observed["first_text_s"] is None:
                    observed["first_text_s"] = time.perf_counter() - started
                observed["content"] += delta.content
            observed["reasoning"] += getattr(delta, "reasoning_content", None) or ""
            observed["finish"] = chunk.choices[0].finish_reason or observed["finish"]
    except Exception as exc:  # third-party behaviour is observed here, not assumed
        observed["raised"] = type(exc).__name__
        observed["exception"] = exc
    observed["total_s"] = time.perf_counter() - started
    return observed


def error_of(exc):
    body = getattr(exc, "body", None) if exc is not None else None
    return body.get("error", body) if isinstance(body, dict) else {}


def totals(usage):
    if usage is None:
        return None
    if isinstance(usage, dict):
        return usage["prompt_tokens"], usage["completion_tokens"], usage["total_tokens"]
    return usage.prompt_tokens, usage.completion_tokens, usage.total_tokens


def flags(observed, happy):
    """What differs from the happy path, as a typical consumer would (or would not) notice."""
    out = []
    if observed["raised"]:
        out.append("raised " + observed["raised"])
    for key, label in (("content", "content differs"), ("reasoning", "reasoning differs")):
        if observed[key] != happy[key]:
            out.append(label)
    if observed["finish"] != "stop":
        out.append(f"finish_reason={observed['finish']}")
    if observed["role"] != "assistant":
        out.append("role missing")
    if totals(observed["usage"]) != totals(happy["usage"]):
        out.append(f"usage={totals(observed['usage'])}")
    return ", ".join(out) or "nothing visible"


def build_httpx_request(client, case, limits):
    headers = {"x-test-case": case["id"]}
    auth = case.get("auth", "bearer")
    if auth in ("bearer", "wrong"):
        headers["Authorization"] = "Bearer " + (TOKEN if auth == "bearer" else "0" * len(TOKEN))
    elif auth == "basic":
        headers["Authorization"] = "Basic " + base64.b64encode(b"user:placeholder").decode("ascii")
    if "host" in case["request"]:
        headers["Host"] = case["request"]["host"]
    request = case["request"]
    content = None
    if "json" in request:
        headers["Content-Type"] = "application/json"
        content = json.dumps(request["json"], ensure_ascii=False).encode("utf-8")
    elif "body_b64" in request:
        headers.update(request.get("headers", {}))
        content = base64.b64decode(request["body_b64"])
    elif request.get("oversize"):
        headers["Content-Type"] = "application/json"
        content = b" " * (limits["max_request_bytes"] + 1)
    return client.build_request(request["method"], case["request"]["path"], headers=headers, content=content)


def main():
    try:
        import httpx
        import openai
    except ImportError as exc:
        print(f"skipped: {exc}")
        return 3

    with open(FIXTURES, encoding="utf-8") as handle:
        doc = json.load(handle)
    code_table, limits = doc["error_code_table"], doc["limits"]
    cases = {case["id"]: case for case in doc["cases"]}
    gold = cases["T01-nonstream-happy"]["response"]["json"]
    gold_message = gold["choices"][0]["message"]
    GOLD = {"content": gold_message["content"], "reasoning": gold_message["reasoning_content"],
            "usage": gold["usage"]}
    print(f"openai {openai.__version__} | httpx {httpx.__version__} | python {sys.version.split()[0]}")

    with Double() as double:
        client = openai.OpenAI(base_url=double.base + "/v1", api_key=TOKEN, max_retries=0, timeout=60.0)

        case = cases["T07-models"]
        want = case["response"]["json"]["data"][0]
        page = client.models.list(extra_headers=headers_for(case))
        check("T07-models via SDK", [model.id for model in page.data] == [want["id"]]
              and page.data[0].capabilities == want["capabilities"])

        for case_id in ("T01-nonstream-happy", "T01-nonstream-length"):
            case = cases[case_id]
            want = case["response"]["json"]
            got = client.chat.completions.create(extra_headers=headers_for(case), **params_for(case))
            message = got.choices[0].message
            check(case_id + " via SDK", got.model == want["model"]
                  and message.content == want["choices"][0]["message"]["content"]
                  and message.reasoning_content == want["choices"][0]["message"]["reasoning_content"]
                  and got.choices[0].finish_reason == want["choices"][0]["finish_reason"]
                  and totals(got.usage) == totals(want["usage"])
                  and got.usage.prompt_tokens_details.cached_tokens
                  == want["usage"]["prompt_tokens_details"]["cached_tokens"]
                  and got.usage.completion_tokens_details.reasoning_tokens
                  == want["usage"]["completion_tokens_details"]["reasoning_tokens"],
                  f"finish={got.choices[0].finish_reason} usage={totals(got.usage)}")

        happy = sdk_consume(client, cases["T02-stream-happy"])
        check("T02-stream-happy via SDK", happy["raised"] is None
              and happy["content"] == gold_message["content"]
              and happy["reasoning"] == gold_message["reasoning_content"]
              and happy["finish"] == "stop" and happy["role"] == "assistant"
              and totals(happy["usage"]) == totals(gold["usage"]) and happy["events"] == 11,
              f"{flags(happy, GOLD)} events={happy['events']}")
        check("T02-stream-happy arrives incrementally", happy["first_text_s"] is not None
              and happy["first_text_s"] < 0.8 * happy["total_s"],
              f"first text at {happy['first_text_s']}s of {happy['total_s']}s")
        plain = sdk_consume(client, cases["T09-stream-plain-no-usage"])
        check("T09-stream-plain-no-usage via SDK", plain["raised"] is None
              and plain["content"] == gold_message["content"] and plain["finish"] == "stop"
              and plain["usage"] is None, flags(plain, happy))

        for case_id in STREAM_ERROR_CASES:
            case = cases[case_id]
            observed = sdk_consume(client, case)
            err = error_of(observed.get("exception"))
            check(case_id + " via SDK", observed["raised"] is not None
                  and err.get("code") == case["expect"]["code"]
                  and observed["content"] == case["expect"].get("content", "")
                  and observed["finish"] is None,
                  f"raised={observed['raised']} code={err.get('code')} content={observed['content']!r}")

        for case_id in SDK_ERROR_CASES:
            case = cases[case_id]
            want = case["response"]
            try:
                client.chat.completions.create(extra_headers=headers_for(case), **params_for(case))
                check(case_id + " via SDK", False, "no exception raised")
            except Exception as exc:
                err = error_of(exc)
                check(case_id + " via SDK", getattr(exc, "status_code", None) == want["status"]
                      and err.get("code") == want["json"]["error"]["code"]
                      and err.get("type") == want["json"]["error"]["type"],
                      f"{type(exc).__name__} status={getattr(exc, 'status_code', None)} code={err.get('code')}")

        plain_client = httpx.Client(base_url=double.base, timeout=60.0)
        try:
            for case_id in HTTPX_CASES:
                case = cases[case_id]
                response = plain_client.send(build_httpx_request(plain_client, case, limits))
                verdict, reason, _ = checker.evaluate(case, {"status": response.status_code,
                                                             "headers": dict(response.headers),
                                                             "body": response.content}, code_table,
                                                      strict=True)
                check(case_id + " via httpx", verdict == "pass", reason)
        finally:
            plain_client.close()

        print("\nNegative controls through the openai SDK (characterisation, not asserted):")
        for case in doc["cases"]:
            if case["kind"] == "stream" and case["expect"].get("reject"):
                print(f"  {case['id']:40} {flags(sdk_consume(client, case), happy)}")

    failed = RESULTS.count(False)
    print(f"RESULT pass={RESULTS.count(True)} failed={failed}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
