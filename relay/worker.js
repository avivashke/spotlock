// SpotLock relay.
//
// One Durable Object per pairing code. The Android app pushes its state and
// collects commands. The browser page reads the state and writes commands.
// The relay never stores anything it is not handed, and a room with no
// traffic is dropped by Cloudflare on its own.

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
  "Access-Control-Allow-Headers": "content-type",
  "Access-Control-Max-Age": "86400",
};

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json", ...CORS },
  });
}

function goodCode(code) {
  return typeof code === "string" && /^[A-Z0-9]{6,12}$/.test(code);
}

export class Room {
  constructor(state) {
    this.state = state;
    this.data = null;
  }

  async load() {
    if (this.data) return this.data;
    const saved = await this.state.storage.get("room");
    this.data = saved || {
      spots: [],
      activeId: null,
      running: false,
      message: null,
      lastSeen: 0,
      commands: [],
      seq: 0,
    };
    return this.data;
  }

  async save() {
    await this.state.storage.put("room", this.data);
  }

  async fetch(request) {
    const url = new URL(request.url);
    const room = await this.load();

    // The Android app: send my state, take my commands.
    if (url.pathname === "/sync" && request.method === "POST") {
      const body = await request.json().catch(() => ({}));

      const acked = Array.isArray(body.acked) ? body.acked : [];
      if (acked.length) {
        room.commands = room.commands.filter((c) => !acked.includes(c.id));
      }

      const st = body.state;
      if (st && typeof st === "object") {
        room.spots = Array.isArray(st.spots) ? st.spots.slice(0, 200) : room.spots;
        room.activeId = st.activeId ?? null;
        room.running = !!st.running;
        room.message = st.message ?? null;
        room.lastSeen = Date.now();
      }

      await this.save();
      return json({ commands: room.commands });
    }

    // The browser: read the state.
    if (url.pathname === "/view" && request.method === "GET") {
      return json({
        spots: room.spots,
        activeId: room.activeId,
        running: room.running,
        message: room.message,
        online: Date.now() - (room.lastSeen || 0) < 20000,
        lastSeen: room.lastSeen,
      });
    }

    // The browser: queue a command.
    if (url.pathname === "/command" && request.method === "POST") {
      const body = await request.json().catch(() => null);
      if (!body || typeof body.type !== "string") {
        return json({ error: "bad command" }, 400);
      }
      room.seq = (room.seq || 0) + 1;
      room.commands.push({ ...body, id: `${Date.now().toString(36)}-${room.seq}` });
      // Keep the queue short so a dead phone cannot pile up old orders.
      if (room.commands.length > 50) room.commands = room.commands.slice(-50);
      await this.save();
      return json({ ok: true });
    }

    return json({ error: "not found" }, 404);
  }
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS });
    }

    const url = new URL(request.url);
    const code = (url.searchParams.get("code") || "").toUpperCase();

    if (url.pathname === "/") {
      return json({ ok: true, service: "spotlock-relay" });
    }

    if (!goodCode(code)) {
      return json({ error: "bad code" }, 400);
    }

    const id = env.ROOM.idFromName(code);
    return env.ROOM.get(id).fetch(request);
  },
};
