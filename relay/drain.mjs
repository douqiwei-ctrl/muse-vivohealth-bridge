#!/usr/bin/env node
// Muse-side drain: pull pending batches from the relay into a local JSONL
// store, then confirm deletion. Run manually or from a scheduled job later.
// Env: RELAY_URL (https://...), RELAY_ADMIN_TOKEN, HEALTH_STORE (optional path).
import { appendFileSync, existsSync, readFileSync } from "node:fs";
import { dirname } from "node:path";
import { mkdirSync } from "node:fs";

const relayUrl = (process.env.RELAY_URL || "").replace(/\/$/, "");
const token = process.env.RELAY_ADMIN_TOKEN || "";
const storePath = process.env.HEALTH_STORE ||
  new URL("./health-batches.jsonl", import.meta.url).pathname;

if (!relayUrl.startsWith("https://") || !token) {
  console.error("Set RELAY_URL (https://...) and RELAY_ADMIN_TOKEN first.");
  process.exit(1);
}

const headers = { Authorization: `Bearer ${token}` };
const pendingRes = await fetch(`${relayUrl}/v1/relay/pending?limit=200`, { headers });
if (!pendingRes.ok) {
  console.error(`pending failed: HTTP ${pendingRes.status}`);
  process.exit(1);
}
const { batches } = await pendingRes.json();
if (!batches.length) {
  console.log("No pending batches.");
  process.exit(0);
}

// Skip batch_ids already stored (idempotent re-runs).
const seen = new Set();
if (existsSync(storePath)) {
  for (const line of readFileSync(storePath, "utf8").split("\n")) {
    if (!line.trim()) continue;
    try { seen.add(JSON.parse(line).batch_id); } catch { /* ignore */ }
  }
}
mkdirSync(dirname(storePath), { recursive: true });
let stored = 0;
for (const batch of batches) {
  if (!seen.has(batch.batch_id)) {
    appendFileSync(storePath, JSON.stringify(batch.payload) + "\n");
    stored++;
  }
}

// Confirm only after local append succeeded.
const drainedRes = await fetch(`${relayUrl}/v1/relay/drained`, {
  method: "POST",
  headers: { ...headers, "content-type": "application/json" },
  body: JSON.stringify({ row_ids: batches.map((b) => b.row_id) }),
});
if (!drainedRes.ok) {
  console.error(`drained confirm failed: HTTP ${drainedRes.status} (batches kept on relay)`);
  process.exit(1);
}
console.log(`Stored ${stored} new batch(es), confirmed ${batches.length} drained.`);
