const ROOM_RE = /^\d{6}$/;
const ROLES = new Set(["viewer", "camera"]);
const TYPES = new Set(["offer", "answer", "candidate", "control"]);
const MAX_MESSAGE_SIZE = 64_000;
const MESSAGE_TTL_SECONDS = 600;

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "access-control-allow-origin": "*" }
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") {
      return new Response(null, { headers: {
        "access-control-allow-origin": "*",
        "access-control-allow-methods": "GET,POST,OPTIONS",
        "access-control-allow-headers": "content-type"
      }});
    }

    const match = url.pathname.match(/^\/signal\/(\d{6})$/);
    if (!match) return json({ ok: true, service: "webrtc-signal", mode: "d1-polling", database: env.DB ? "connected" : "missing" });

    if (!env.DB) return json({ error: "D1 binding DB belum dikonfigurasi" }, 500);

    const room = match[1];
    if (!ROOM_RE.test(room)) return json({ error: "Invalid room" }, 400);

    const role = url.searchParams.get("role");
    if (!ROLES.has(role)) return json({ error: "Invalid role" }, 400);

    if (request.method === "POST") {
      let body;
      try { body = await request.json(); }
      catch { return json({ error: "Invalid JSON" }, 400); }

      if (!TYPES.has(body?.type)) return json({ error: "Invalid message type" }, 400);
      const raw = JSON.stringify(body.data ?? null);
      if (raw.length > MAX_MESSAGE_SIZE) return json({ error: "Message too large" }, 413);

      const target = role === "viewer" ? "camera" : "viewer";
      // Offer awal dari kamera memulai sesi baru: buang signaling lama di room ini.
      if (role === "camera" && body.type === "offer") {
        await env.DB.prepare("DELETE FROM signal_messages WHERE created_at < unixepoch() - ?").bind(MESSAGE_TTL_SECONDS).run();
        await env.DB.prepare("DELETE FROM signal_messages WHERE room_id = ?").bind(room).run();
      }
      const result = await env.DB.prepare(
        "INSERT INTO signal_messages (room_id, sender, target, type, payload, created_at) VALUES (?, ?, ?, ?, ?, unixepoch())"
      ).bind(room, role, target, body.type, raw).run();

      return json({ ok: true, id: result.meta.last_row_id });
    }

    if (request.method === "GET") {
      const after = Math.max(0, Number(url.searchParams.get("after") || 0));
      if (!Number.isSafeInteger(after)) return json({ error: "Invalid cursor" }, 400);

      const result = await env.DB.prepare(
        "SELECT id, sender, type, payload, created_at FROM signal_messages WHERE room_id = ? AND target = ? AND id > ? AND created_at >= unixepoch() - ? ORDER BY id ASC LIMIT 100"
      ).bind(room, role, after, MESSAGE_TTL_SECONDS).all();

      const messages = (result.results || []).map(row => ({
        id: row.id,
        from: row.sender,
        type: row.type,
        data: JSON.parse(row.payload)
      }));

      return json({ ok: true, messages, cursor: messages.length ? messages[messages.length - 1].id : after });
    }

    return json({ error: "Method not allowed" }, 405);
  }
};
