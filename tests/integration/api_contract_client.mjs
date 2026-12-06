#!/usr/bin/env node
// Client-compatibility run for the MiniCPM local API contract (docs/API_CONTRACT.md, v0)
// with the fetch() and TextDecoder of Node. No third-party dependency.
//
// Starts the wire-level test double (api_contract_mock.py) on 127.0.0.1 and replays the
// golden vectors through real HTTP. A pass proves that the vectors are accepted by a
// streaming fetch client and that SSE frames, UTF-8 and error events arrive as documented.
// It proves nothing about a real server, model or device. The negative controls (N*) are
// replayed, not asserted: the last table records what such a client sees when a server
// violates the contract.
//
// Usage: node api_contract_client.mjs   (PYTHON may name the interpreter of the double)
// Exit codes: 0 pass, 1 failure.

import { spawn } from "node:child_process";
import { readFileSync } from "node:fs";
import { dirname, join, normalize } from "node:path";
import { fileURLToPath } from "node:url";
import { createInterface } from "node:readline";

const HERE = dirname(fileURLToPath(import.meta.url));
const FIXTURES = normalize(join(HERE, "..", "fixtures", "api_contract_v0.json"));
const TOKEN = "contract-test-placeholder"; // accepted by the double; not a credential
const doc = JSON.parse(readFileSync(FIXTURES, "utf8"));
const cases = new Map(doc.cases.map((item) => [item.id, item]));
const gold = cases.get("T01-nonstream-happy").response.json;
const GOLD = {
  content: gold.choices[0].message.content,
  reasoning: gold.choices[0].message.reasoning_content,
  usage: gold.usage,
};
const results = [];

function check(name, condition, detail = "") {
  results.push(condition);
  console.log(`${condition ? "pass  " : "FAIL  "} ${name}${condition ? "" : `  [${detail}]`}`);
}

function totals(usage) {
  return usage ? [usage.prompt_tokens, usage.completion_tokens, usage.total_tokens] : null;
}

function sameList(a, b) {
  return JSON.stringify(a) === JSON.stringify(b);
}

function flags(observed) {
  const out = [];
  if (observed.raised) out.push(`raised ${observed.raised}`);
  if (observed.content !== GOLD.content) out.push("content differs");
  if (observed.reasoning !== GOLD.reasoning) out.push("reasoning differs");
  if (observed.finish !== "stop") out.push(`finish_reason=${observed.finish}`);
  if (observed.role !== "assistant") out.push("role missing");
  if (!sameList(totals(observed.usage), totals(GOLD.usage))) out.push(`usage=${totals(observed.usage)}`);
  if (observed.done !== 1) out.push(`[DONE] count=${observed.done}`);
  if (observed.leftover) out.push(`unterminated tail of ${observed.leftover} chars`);
  return out.join(", ") || "nothing visible";
}

async function startDouble() {
  const child = spawn(process.env.PYTHON || "python", [
    join(HERE, "api_contract_mock.py"), "--fixtures", FIXTURES, "--port", "0", "--delay-ms", "2",
  ]);
  const line = await new Promise((resolve, reject) => {
    createInterface({ input: child.stdout }).once("line", resolve);
    child.once("exit", (code) => reject(new Error(`the double exited with ${code}`)));
  });
  const words = line.split(" ");
  if (words[0] !== "LISTENING") throw new Error(`unexpected output from the double: ${line}`);
  return { child, base: `http://${words[1]}:${words[2]}` };
}

function headersFor(item, json) {
  const headers = { "x-test-case": item.id };
  if (json) headers["content-type"] = "application/json";
  if (item.auth === "bearer" || item.auth === "wrong") {
    headers.authorization = `Bearer ${item.auth === "bearer" ? TOKEN : "0".repeat(TOKEN.length)}`;
  }
  if ("host" in item.request) headers.host = item.request.host;
  return headers;
}

async function consume(base, item) {
  // Stream one case the way a typical fetch consumer does. Characterises, never throws.
  const observed = { raised: null, status: null, content: "", reasoning: "", finish: null, role: null,
    usage: null, events: 0, done: 0, leftover: 0, httpError: null, firstTextMs: null };
  const started = performance.now();
  const errorEvent = Symbol("error event");
  const handle = (frame) => {
    for (const line of frame.split("\n")) {
      if (!line.startsWith("data:")) continue;
      const data = line.slice(5).trimStart();
      if (data === "[DONE]") { observed.done += 1; continue; }
      const event = JSON.parse(data);
      if (event.error) {
        observed.raised = "error event";
        observed.errorCode = event.error.code;
        throw errorEvent;
      }
      observed.events += 1;
      if (!event.choices.length) { observed.usage = event.usage ?? null; continue; }
      const { delta, finish_reason: finish } = event.choices[0];
      observed.role ||= delta.role ?? null;
      if (delta.content) {
        observed.firstTextMs ??= performance.now() - started;
        observed.content += delta.content;
      }
      observed.reasoning += delta.reasoning_content ?? "";
      observed.finish = finish ?? observed.finish;
    }
  };
  try {
    const response = await fetch(base + item.request.path, {
      method: "POST", headers: headersFor(item, true), body: JSON.stringify(item.request.json),
    });
    observed.status = response.status;
    if (response.status !== 200) {
      observed.httpError = (await response.json()).error;
      return observed;
    }
    const decoder = new TextDecoder("utf-8"); // { stream: true } keeps a partial sequence across chunks
    let buffer = "";
    for await (const chunk of response.body) {
      buffer += decoder.decode(chunk, { stream: true });
      for (let cut = buffer.indexOf("\n\n"); cut !== -1; cut = buffer.indexOf("\n\n")) {
        handle(buffer.slice(0, cut));
        buffer = buffer.slice(cut + 2);
      }
    }
    buffer += decoder.decode();
    observed.leftover = buffer.length;
  } catch (error) {
    if (error !== errorEvent) observed.raised = error.name;
  }
  observed.totalMs = performance.now() - started;
  return observed;
}

async function main() {
  console.log(`node ${process.version}`);
  const { child, base } = await startDouble();
  try {
    const health = await fetch(`${base}/health`, { headers: headersFor(cases.get("T07-health"), false) });
    check("T07-health via fetch", health.status === 200 && (await health.json()).status === "ok");

    const models = await fetch(`${base}/v1/models`, { headers: headersFor(cases.get("T07-models"), false) });
    const list = await models.json();
    check("T07-models via fetch", models.status === 200 && list.data.length === 1
      && list.data[0].id === doc.model_id && list.data[0].capabilities.tools === false);

    const item = cases.get("T01-nonstream-happy");
    const completion = await fetch(base + item.request.path, {
      method: "POST", headers: headersFor(item, true), body: JSON.stringify(item.request.json),
    });
    const body = await completion.json();
    check("T01-nonstream-happy via fetch", completion.status === 200
      && body.choices[0].message.content === GOLD.content
      && body.choices[0].message.reasoning_content === GOLD.reasoning
      && body.choices[0].finish_reason === "stop" && sameList(totals(body.usage), totals(GOLD.usage)));

    for (const [id, withUsage] of [["T02-stream-happy", true], ["T09-stream-plain-no-usage", false]]) {
      const observed = await consume(base, cases.get(id));
      check(`${id} via fetch`, observed.raised === null && observed.content === GOLD.content
        && observed.reasoning === GOLD.reasoning && observed.finish === "stop"
        && observed.done === 1 && observed.leftover === 0
        && (withUsage ? sameList(totals(observed.usage), totals(GOLD.usage)) : observed.usage === null),
      flags(observed));
      if (withUsage) {
        check("T02-stream-happy arrives incrementally", observed.firstTextMs !== null
          && observed.firstTextMs < 0.8 * observed.totalMs,
        `first text at ${observed.firstTextMs} ms of ${observed.totalMs} ms`);
      }
    }

    for (const id of ["T10-stream-engine-error", "T20-stream-model-unloaded"]) {
      const item = cases.get(id);
      const observed = await consume(base, item);
      check(`${id} via fetch`, observed.raised === "error event"
        && observed.errorCode === item.expect.code && observed.finish === null
        && observed.content === (item.expect.content ?? ""),
      `raised=${observed.raised} code=${observed.errorCode}`);
    }

    const missing = await fetch(`${base}/ready`, { headers: { "x-test-case": "T08-ready-no-key" } });
    const denied = await missing.json();
    check("T08-ready-no-key via fetch", missing.status === 401 && denied.error.code === "invalid_api_key"
      && denied.error.type === "authentication_error" && Object.keys(denied).length === 1);

    console.log("\nNegative controls through fetch (characterisation, not asserted):");
    for (const item of doc.cases) {
      if (item.kind === "stream" && item.expect.reject) {
        console.log(`  ${item.id.padEnd(40)} ${flags(await consume(base, item))}`);
      }
    }
  } finally {
    child.kill();
  }
  const failed = results.filter((value) => !value).length;
  console.log(`RESULT pass=${results.length - failed} failed=${failed}`);
  process.exit(failed ? 1 : 0);
}

main().catch((error) => {
  console.error(error);
  process.exit(2);
});
