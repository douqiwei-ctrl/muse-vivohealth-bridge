// Muse vivo-health relay (Cloudflare Worker + D1). NOT DEPLOYED.
// Phone POSTs batches with the INGEST_TOKEN; Muse drains with ADMIN_TOKEN.
// Rows are deleted only after Muse confirms it stored them.
// Secrets (wrangler secret put): INGEST_TOKEN, ADMIN_TOKEN. Binding: DB (D1).

const MAX_BODY_BYTES = 1024 * 1024;

function json(status, body) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

function bearer(request) {
  const header = request.headers.get("authorization") || "";
  return header.startsWith("Bearer ") ? header.slice(7) : "";
}

async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const now = Date.now();
    try {
      if (request.method === "GET" && url.pathname === "/healthz") {
        return json(200, { ok: true, service: "muse-vivohealth-relay" });
      }

      // Pairing: Muse plants a short-lived 6-digit code hash in D1 via the
      // Cloudflare API; the phone exchanges it once for the ingest token.
      if (request.method === "POST" && url.pathname === "/pair") {
        const body = await request.json().catch(() => null);
        const code = body && typeof body.code === "string" ? body.code : "";
        if (!/^\d{6}$/.test(code)) return json(400, { ok: false, error: "code required" });
        const row = await env.DB.prepare(
          "SELECT code_hash, expires_at, attempts FROM pairing WHERE id = 1"
        ).first();
        if (!row || row.expires_at < now || row.attempts >= 5) {
          return json(401, { ok: false, error: "pairing not available" });
        }
        if ((await sha256Hex(code)) !== row.code_hash) {
          await env.DB.prepare("UPDATE pairing SET attempts = attempts + 1 WHERE id = 1").run();
          return json(401, { ok: false, error: "wrong code" });
        }
        await env.DB.prepare("DELETE FROM pairing WHERE id = 1").run();
        return json(200, { ok: true, token: env.INGEST_TOKEN });
      }

      // Phone ingest.
      if (request.method === "POST" && url.pathname === "/v1/health/batches") {
        if (!env.INGEST_TOKEN || bearer(request) !== env.INGEST_TOKEN) {
          return json(401, { ok: false, error: "unauthorized" });
        }
        const raw = await request.text();
        if (raw.length > MAX_BODY_BYTES) return json(413, { ok: false, error: "too large" });
        let batch;
        try {
          batch = JSON.parse(raw);
        } catch {
          return json(400, { ok: false, error: "invalid json" });
        }
        if (!batch || typeof batch.batch_id !== "string" || !batch.batch_id) {
          return json(400, { ok: false, error: "batch_id required" });
        }
        const hash = await sha256Hex(raw);
        const existing = await env.DB.prepare(
          "SELECT payload_hash FROM batches WHERE batch_id = ?"
        ).bind(batch.batch_id).first();
        if (existing) {
          if (existing.payload_hash !== hash) {
            return json(409, { ok: false, error: "batch_id conflict" });
          }
          return json(200, { ok: true, batch_id: batch.batch_id, replayed: true });
        }
        await env.DB.prepare(
          "INSERT INTO batches (batch_id, received_at, payload_hash, payload) VALUES (?, ?, ?, ?)"
        ).bind(batch.batch_id, now, hash, raw).run();
        return json(202, { ok: true, batch_id: batch.batch_id, replayed: false });
      }

      // Muse drain (admin).
      if (url.pathname.startsWith("/v1/relay/")) {
        if (!env.ADMIN_TOKEN || bearer(request) !== env.ADMIN_TOKEN) {
          return json(401, { ok: false, error: "unauthorized" });
        }
        if (request.method === "GET" && url.pathname === "/v1/relay/pending") {
          const limit = Math.min(Math.max(parseInt(url.searchParams.get("limit") || "50", 10) || 50, 1), 200);
          const rows = await env.DB.prepare(
            "SELECT row_id, batch_id, received_at, payload FROM batches ORDER BY row_id ASC LIMIT ?"
          ).bind(limit).all();
          return json(200, {
            ok: true,
            batches: (rows.results || []).map((row) => ({
              row_id: row.row_id,
              batch_id: row.batch_id,
              received_at: row.received_at,
              payload: JSON.parse(row.payload),
            })),
          });
        }
        if (request.method === "POST" && url.pathname === "/v1/relay/drained") {
          const body = await request.json().catch(() => null);
          if (!body || !Array.isArray(body.row_ids) || body.row_ids.length === 0 ||
              !body.row_ids.every((id) => Number.isSafeInteger(id) && id > 0)) {
            return json(400, { ok: false, error: "row_ids required" });
          }
          const placeholders = body.row_ids.map(() => "?").join(", ");
          const result = await env.DB.prepare(
            `DELETE FROM batches WHERE row_id IN (${placeholders})`
          ).bind(...body.row_ids).run();
          return json(200, { ok: true, deleted: result.meta.changes });
        }
        if (request.method === "GET" && url.pathname === "/v1/relay/status") {
          const row = await env.DB.prepare(
            "SELECT COUNT(*) AS pending, MAX(received_at) AS newest FROM batches"
          ).first();
          return json(200, { ok: true, pending: row.pending, newest_received_at: row.newest });
        }
      }
      return json(404, { ok: false, error: "not found" });
    } catch (e) {
      return json(500, { ok: false, error: "internal" });
    }
  },
};
