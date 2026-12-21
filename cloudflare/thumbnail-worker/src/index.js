/**
 * Natara Studio Live — pembuat latar thumbnail.
 *
 * POST /v1/background
 *   Authorization: Bearer <Firebase ID token pengguna Natara>
 *   Body JSON: { "prompt": "..." }
 *   → 200 image/jpeg (header X-Natara-Remaining = sisa jatah hari ini)
 *   → 401 belum login / token salah, 429 jatah harian habis, 503 jatah Cloudflare habis
 *
 * GET /v1/health → {"ok":true}
 *
 * Ruang tunggu tamu (Durable Object "Room", satu per kode ruang):
 *   GET  /v1/room/{room}/ws?role=guest|host|mod&name=..&token=..   WebSocket: chat bersama, jumlah penunggu,
 *        status siaran (sesi SFU host), perintah moderator → host.
 * Siaran ke ruang tunggu (Cloudflare Realtime SFU, 480p / suara saja):
 *   POST /v1/sfu/publish  (host, token)  {sdp, tracks:[{mid,trackName}]} → {sessionId, sdp}
 *   POST /v1/sfu/pull     {room}  → {sessionId, sdp(offer), mode}     mode: video | audio | off (penghemat jatah)
 *   POST /v1/sfu/answer   {sessionId, sdp}
 *   POST /v1/sfu/beat     {mode}  (tiap 60 detik per penonton) → perkiraan pemakaian bulanan
 * Saweria (webhook):
 *   POST /v1/saweria/{hook}  dari Saweria → diteruskan apa adanya (beserta tanda tangan) ke aplikasi
 *   GET  /v1/hook/{hook}/ws  WebSocket aplikasi host
 * Laporan error otomatis (tanpa data pribadi):
 *   POST /v1/crash  {app, version, device, android, report}
 *   GET  /v1/crash?key=..  (hanya pengembang)

 */

const CREATORS = new Set([
  "natsenterteiment@gmail.com",
  "hebronisland@gmail.com",
  "gurundanatan@gmail.com",
  "pengikutmesias77@gmail.com",
  "gevarielimanuel1@gmail.com",
  "gevarielimanuel884@gmail.com",
  "natanelliaha16@gmail.com",
]);

const JWKS_URL = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const MODEL = "@cf/black-forest-labs/flux-1-schnell";

function json(obj, status = 200, extra = {}) {
  return new Response(JSON.stringify(obj), { status, headers: { "content-type": "application/json", ...extra } });
}

function b64urlToBytes(s) {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  const bin = atob(s);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function b64urlJson(s) {
  return JSON.parse(new TextDecoder().decode(b64urlToBytes(s)));
}

async function googleKeys() {
  const cache = caches.default;
  const req = new Request(JWKS_URL);
  let res = await cache.match(req);
  if (!res) {
    res = await fetch(JWKS_URL);
    if (!res.ok) throw new Error("jwks");
    const body = await res.text();
    res = new Response(body, { headers: { "content-type": "application/json", "cache-control": "max-age=3600" } });
    await cache.put(req, res.clone());
  }
  return (await res.json()).keys || [];
}

/** Memeriksa token login Firebase (RS256) milik proyek Natara. Mengembalikan isi token atau null. */
async function verifyFirebaseToken(token, project) {
  const parts = (token || "").split(".");
  if (parts.length !== 3) return null;
  let header, payload;
  try { header = b64urlJson(parts[0]); payload = b64urlJson(parts[1]); } catch { return null; }
  if (header.alg !== "RS256" || !header.kid) return null;
  const now = Math.floor(Date.now() / 1000);
  if (payload.aud !== project) return null;
  if (payload.iss !== "https://securetoken.google.com/" + project) return null;
  if (!payload.sub || typeof payload.sub !== "string") return null;
  if (!(payload.exp > now) || payload.iat > now + 300) return null;
  const jwk = (await googleKeys()).find((k) => k.kid === header.kid);
  if (!jwk) return null;
  const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
  const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, b64urlToBytes(parts[2]),
    new TextEncoder().encode(parts[0] + "." + parts[1]));
  return ok ? payload : null;
}

/** Penghitung jatah harian per pengguna. */
export class Quota {
  constructor(state) { this.state = state; }
  async fetch(request) {
    const { op, day, limit } = await request.json();
    const key = "c:" + day;
    let used = (await this.state.storage.get(key)) || 0;
    if (op === "take") {
      if (used >= limit) return json({ ok: false, used });
      used += 1;
      await this.state.storage.put(key, used);
      // bersihkan hitungan hari-hari lama
      const all = await this.state.storage.list({ prefix: "c:" });
      for (const k of all.keys()) if (k !== key) await this.state.storage.delete(k);
      return json({ ok: true, used });
    }
    if (op === "refund" && used > 0) { used -= 1; await this.state.storage.put(key, used); }
    return json({ ok: true, used });
  }
}

// ============================================================== ruang tunggu
const RTC = "https://rtc.live.cloudflare.com/v1/apps/";
const cors = { "access-control-allow-origin": "*", "access-control-allow-headers": "authorization, content-type", "access-control-allow-methods": "GET, POST, OPTIONS" };
function cjson(obj, status = 200) { return json(obj, status, cors); }
const ROOM_RE = /^[A-Za-z0-9_-]{4,40}$/;
const HOOK_RE = /^[A-Za-z0-9]{20,64}$/;

async function rtc(env, path, method = "POST", body) {
  const r = await fetch(RTC + env.SFU_APP + path, {
    method, headers: { authorization: "Bearer " + env.SFU_SECRET, "content-type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const t = await r.text();
  let j = {}; try { j = JSON.parse(t); } catch {}
  if (!r.ok || j.errorCode) throw new Error("rtc " + r.status + " " + (j.errorDescription || t.slice(0, 200)));
  return j;
}

function cleanText(s, n) { return String(s || "").replace(/[\u0000-\u001f]/g, " ").trim().slice(0, n); }

/** Satu ruang tamu per kode: WebSocket chat, jumlah penunggu, status siaran SFU, perintah moderator. */
export class Room {
  constructor(state, env) { this.state = state; this.env = env; }
  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === "/state") return json((await this.state.storage.get("sfu")) || null);
    if (request.headers.get("upgrade") !== "websocket") return json({ error: "ws" }, 426);
    const role = url.searchParams.get("role") || "guest";
    const uid = request.headers.get("x-uid") || "";
    const name = cleanText(url.searchParams.get("name"), 40) || (role === "host" ? "Host" : "Tamu");
    if (role === "host") {
      const owner = await this.state.storage.get("owner");
      if (!owner) await this.state.storage.put("owner", uid);
      else if (owner !== uid) return json({ error: "not_owner" }, 403);
    }
    if (this.state.getWebSockets().length >= 120) return json({ error: "full" }, 429);
    const pair = new WebSocketPair();
    this.state.acceptWebSocket(pair[1], [role]);
    pair[1].serializeAttachment({ role, uid, name, last: 0 });
    const chat = (await this.state.storage.get("chat")) || [];
    pair[1].send(JSON.stringify({ t: "hello", state: (await this.state.storage.get("sfu")) || null, chat, count: this.guests() }));
    this.broadcast({ t: "count", n: this.guests() });
    return new Response(null, { status: 101, webSocket: pair[0] });
  }
  guests(except) { return this.state.getWebSockets("guest").filter((w) => w !== except && w.readyState === 1).length; }
  broadcast(msg, tag) {
    const s = JSON.stringify(msg);
    for (const ws of (tag ? this.state.getWebSockets(tag) : this.state.getWebSockets())) { try { ws.send(s); } catch {} }
  }
  async webSocketMessage(ws, raw) {
    let m; try { m = JSON.parse(typeof raw === "string" ? raw : new TextDecoder().decode(raw)); } catch { return; }
    const a = ws.deserializeAttachment() || {};
    const now = Date.now();
    if (m.t === "chat") {
      if (now - (a.last || 0) < 900) return;
      a.last = now; ws.serializeAttachment(a);
      const text = cleanText(m.text, 300);
      if (!text) return;
      const msg = { t: "chat", name: a.role === "host" ? (a.name || "Host") : a.name, role: a.role, text, at: now };
      const chat = (await this.state.storage.get("chat")) || [];
      chat.push(msg); while (chat.length > 40) chat.shift();
      await this.state.storage.put("chat", chat);
      this.broadcast(msg);
    } else if (m.t === "state" && a.role === "host") {
      const st = m.sfu ? { sessionId: cleanText(m.sfu.sessionId, 80), audio: cleanText(m.sfu.audio, 60), video: cleanText(m.sfu.video, 60), at: now } : null;
      await this.state.storage.put("sfu", st);
      this.broadcast({ t: "state", state: st });
    } else if (m.t === "clear" && a.role === "host") {
      await this.state.storage.put("chat", []);
      await this.state.storage.put("sfu", null);
      this.broadcast({ t: "clear" });
    } else if (m.t === "cmd" && a.role === "mod") {
      this.broadcast({ t: "cmd", type: cleanText(m.type, 40), data: m.data && typeof m.data === "object" ? m.data : {}, uid: a.uid, name: a.name, at: now }, "host");
    }
  }
  async webSocketClose(ws) { try { ws.close(); } catch {} this.broadcast({ t: "count", n: this.guests(ws) }); }
  async webSocketError(ws) { this.broadcast({ t: "count", n: this.guests(ws) }); }
}

/** Perkiraan pemakaian Realtime SFU per bulan (MB), supaya tetap di dalam jatah gratis. */
export class Meter {
  constructor(state) { this.state = state; }
  async fetch(request) {
    const { op, mb } = await request.json();
    const key = "m:" + new Date().toISOString().slice(0, 7);
    let used = (await this.state.storage.get(key)) || 0;
    if (op === "add" && mb > 0 && mb < 50) { used += mb; await this.state.storage.put(key, used); }
    return json({ usedMb: used });
  }
}

function sfuMode(env, usedMb) {
  const free = parseFloat(env.SFU_FREE_GB || "1000") * 1024;
  if (usedMb < free * 0.85) return "video";
  if (usedMb < free * 0.95) return "audio";
  return "off";
}
async function meter(env, op = "get", mb = 0) {
  const stub = env.METER.get(env.METER.idFromName("bulanan"));
  return (await (await stub.fetch("https://m/", { method: "POST", body: JSON.stringify({ op, mb }) })).json()).usedMb || 0;
}

/** Penerus webhook Saweria → aplikasi host (WebSocket). Tidak menyimpan kunci apa pun. */
export class Hook {
  constructor(state) { this.state = state; }
  async fetch(request) {
    const url = new URL(request.url);
    if (request.headers.get("upgrade") === "websocket") {
      const pair = new WebSocketPair();
      this.state.acceptWebSocket(pair[1]);
      const ev = ((await this.state.storage.get("ev")) || []).filter((e) => e.at > Date.now() - 3600_000);
      pair[1].send(JSON.stringify({ t: "hello", events: ev }));
      return new Response(null, { status: 101, webSocket: pair[0] });
    }
    const body = await request.text();
    if (body.length > 20000) return json({ error: "big" }, 413);
    const e = { body, sig: request.headers.get("saweria-callback-signature") || "", at: Date.now() };
    const ev = ((await this.state.storage.get("ev")) || []).filter((x) => x.at > Date.now() - 3600_000);
    ev.push(e); while (ev.length > 30) ev.shift();
    await this.state.storage.put("ev", ev);
    const s = JSON.stringify({ t: "donation", ...e });
    for (const ws of this.state.getWebSockets()) { try { ws.send(s); } catch {} }
    return json({ ok: true });
  }
  async webSocketMessage() {}
  async webSocketClose(ws) { try { ws.close(); } catch {} }
}

/** Laporan error otomatis (300 terakhir). */
export class Crash {
  constructor(state) { this.state = state; }
  async fetch(request) {
    if (request.method === "GET") {
      const list = await this.state.storage.list({ prefix: "r:", reverse: true, limit: 100 });
      return json([...list.values()]);
    }
    const r = await request.json();
    const key = "r:" + String(Date.now()).padStart(15, "0") + Math.random().toString(36).slice(2, 6);
    await this.state.storage.put(key, r);
    const all = await this.state.storage.list({ prefix: "r:" });
    if (all.size > 300) { let n = all.size - 300; for (const k of all.keys()) { if (n-- <= 0) break; await this.state.storage.delete(k); } }
    return json({ ok: true });
  }
}

async function userOf(request, env, url) {
  const t = (request.headers.get("authorization") || "").replace(/^Bearer\s+/i, "") || url.searchParams.get("token") || "";
  return t ? await verifyFirebaseToken(t, env.FIREBASE_PROJECT).catch(() => null) : null;
}

async function handleLive(request, env, url) {
  const p = url.pathname;
  if (request.method === "OPTIONS") return new Response(null, { headers: cors });
  let m;
  if ((m = p.match(/^\/v1\/room\/([^/]+)\/ws$/))) {
    if (!ROOM_RE.test(m[1])) return cjson({ error: "room" }, 400);
    const role = url.searchParams.get("role") || "guest";
    const headers = new Headers(request.headers);
    headers.delete("x-uid");
    if (role === "host" || role === "mod") {
      const u = await userOf(request, env, url);
      if (!u) return cjson({ error: "login" }, 401);
      headers.set("x-uid", u.sub);
    } else if (role !== "guest") return cjson({ error: "role" }, 400);
    const stub = env.ROOM.get(env.ROOM.idFromName(m[1]));
    return stub.fetch(new Request(request.url, { headers, method: "GET" }));
  }
  if (p === "/v1/sfu/turn" && request.method === "GET") {
    // Server relay (TURN) Cloudflare untuk sambungan tamu ke host: tanpa ini sambungan lewat jaringan seluler sering gagal.
    if (!env.TURN_KEY_ID || !env.TURN_KEY_TOKEN) return cjson({ iceServers: [] });
    try {
      const r = await fetch("https://rtc.live.cloudflare.com/v1/turn/keys/" + env.TURN_KEY_ID + "/credentials/generate-ice-servers", {
        method: "POST", headers: { authorization: "Bearer " + env.TURN_KEY_TOKEN, "content-type": "application/json" }, body: JSON.stringify({ ttl: 14400 }),
      });
      if (!r.ok) return cjson({ iceServers: [], error: "turn_" + r.status });
      const j = await r.json();
      return cjson({ iceServers: Array.isArray(j.iceServers) ? j.iceServers : [] });
    } catch { return cjson({ iceServers: [] }); }
  }
  if (p === "/v1/sfu/publish" && request.method === "POST") {
    const u = await userOf(request, env, url);
    if (!u) return cjson({ error: "login" }, 401);
    const b = await request.json().catch(() => ({}));
    if (!b.sdp || !Array.isArray(b.tracks) || b.tracks.length > 2) return cjson({ error: "bad_request" }, 400);
    const s = await rtc(env, "/sessions/new");
    const r = await rtc(env, "/sessions/" + s.sessionId + "/tracks/new", "POST", {
      sessionDescription: { type: "offer", sdp: String(b.sdp) },
      tracks: b.tracks.map((t) => ({ location: "local", mid: String(t.mid), trackName: cleanText(t.trackName, 60) })),
    });
    return cjson({ sessionId: s.sessionId, sdp: r.sessionDescription && r.sessionDescription.sdp });
  }
  if (p === "/v1/sfu/pull" && request.method === "POST") {
    const b = await request.json().catch(() => ({}));
    if (!ROOM_RE.test(b.room || "")) return cjson({ error: "room" }, 400);
    const st = await (await env.ROOM.get(env.ROOM.idFromName(b.room)).fetch("https://r/state")).json();
    if (!st || !st.sessionId) return cjson({ error: "not_live" }, 404);
    const mode = sfuMode(env, await meter(env));
    if (mode === "off") return cjson({ error: "quota", mode }, 503);
    const want = b.audioOnly || mode === "audio" ? [st.audio] : [st.audio, st.video];
    const s = await rtc(env, "/sessions/new");
    const r = await rtc(env, "/sessions/" + s.sessionId + "/tracks/new", "POST", {
      tracks: want.filter(Boolean).map((n) => ({ location: "remote", sessionId: st.sessionId, trackName: n })),
    });
    return cjson({ sessionId: s.sessionId, sdp: r.sessionDescription && r.sessionDescription.sdp, mode: b.audioOnly ? "audio" : mode });
  }
  if (p === "/v1/sfu/answer" && request.method === "POST") {
    const b = await request.json().catch(() => ({}));
    if (!b.sessionId || !b.sdp) return cjson({ error: "bad_request" }, 400);
    await rtc(env, "/sessions/" + encodeURIComponent(b.sessionId) + "/renegotiate", "PUT", { sessionDescription: { type: "answer", sdp: String(b.sdp) } });
    return cjson({ ok: true });
  }
  if (p === "/v1/sfu/beat" && request.method === "POST") {
    const b = await request.json().catch(() => ({}));
    const used = await meter(env, "add", b.mode === "audio" ? 0.5 : 6);
    return cjson({ mode: sfuMode(env, used) });
  }
  if ((m = p.match(/^\/v1\/saweria\/([^/]+)$/)) && request.method === "POST") {
    if (!HOOK_RE.test(m[1])) return cjson({ error: "hook" }, 400);
    return env.HOOK.get(env.HOOK.idFromName(m[1])).fetch(new Request("https://h/", { method: "POST", headers: request.headers, body: await request.text() }));
  }
  if ((m = p.match(/^\/v1\/hook\/([^/]+)\/ws$/))) {
    if (!HOOK_RE.test(m[1])) return cjson({ error: "hook" }, 400);
    return env.HOOK.get(env.HOOK.idFromName(m[1])).fetch(request);
  }
  if (p === "/v1/crash") {
    const stub = env.CRASH.get(env.CRASH.idFromName("semua"));
    if (request.method === "GET") {
      if (!env.CRASH_READ_KEY || url.searchParams.get("key") !== env.CRASH_READ_KEY) return cjson({ error: "forbidden" }, 403);
      return stub.fetch(new Request("https://c/", { method: "GET" }));
    }
    const t = await request.text();
    if (t.length > 80000) return cjson({ error: "big" }, 413);
    let r; try { r = JSON.parse(t); } catch { return cjson({ error: "bad_request" }, 400); }
    const rec = { app: cleanText(r.app, 40), version: cleanText(r.version, 20), device: cleanText(r.device, 60), android: cleanText(r.android, 10),
      report: String(r.report || "").slice(0, 60000), at: Date.now() };
    return stub.fetch(new Request("https://c/", { method: "POST", body: JSON.stringify(rec) }));
  }
  return null;
}

const BLOCKED = /\b(nude|naked|nsfw|porn|sex|gore|telanjang|bugil|porno)\b/i;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/v1/health") return json({ ok: true });
    if (url.pathname.startsWith("/v1/room/") || url.pathname.startsWith("/v1/sfu/") || url.pathname.startsWith("/v1/saweria/")
        || url.pathname.startsWith("/v1/hook/") || url.pathname === "/v1/crash") {
      try { return (await handleLive(request, env, url)) || cjson({ error: "not_found" }, 404); }
      catch (e) { return cjson({ error: "server", detail: String((e && e.message) || e).slice(0, 200) }, 502); }
    }
    if (url.pathname !== "/v1/background" || request.method !== "POST") return json({ error: "not_found" }, 404);

    const auth = request.headers.get("authorization") || "";
    const user = await verifyFirebaseToken(auth.replace(/^Bearer\s+/i, ""), env.FIREBASE_PROJECT).catch(() => null);
    if (!user) return json({ error: "login" }, 401);

    let body;
    try { body = await request.json(); } catch { return json({ error: "bad_request" }, 400); }
    const prompt = String(body.prompt || "").trim().slice(0, 1800);
    if (prompt.length < 3) return json({ error: "bad_request" }, 400);
    if (BLOCKED.test(prompt)) return json({ error: "blocked" }, 400);

    const email = (user.email || "").toLowerCase();
    const creator = user.email_verified !== false && CREATORS.has(email);
    const limit = creator ? 100000 : Math.max(1, parseInt(env.DAILY_LIMIT || "5", 10));
    const day = new Date().toISOString().slice(0, 10);
    const stub = env.QUOTA.get(env.QUOTA.idFromName(user.sub));
    const take = await (await stub.fetch("https://q/", { method: "POST", body: JSON.stringify({ op: "take", day, limit }) })).json();
    if (!take.ok) return json({ error: "daily_limit", limit }, 429);

    try {
      const out = await env.AI.run(MODEL, {
        prompt: prompt + ", safe for work, no text, no letters, no watermark",
        steps: 6,
      });
      const bytes = b64urlToBytes((out && out.image) || "");
      if (!bytes.length) throw new Error("empty");
      return new Response(bytes, {
        headers: {
          "content-type": "image/jpeg",
          "x-natara-remaining": creator ? "unlimited" : String(Math.max(0, limit - take.used)),
        },
      });
    } catch (e) {
      await stub.fetch("https://q/", { method: "POST", body: JSON.stringify({ op: "refund", day, limit }) });
      const msg = String((e && e.message) || e);
      // Jatah gratis harian Cloudflare (10.000 neuron) habis
      if (/neuron|quota|limit|4006|capacity/i.test(msg)) return json({ error: "service_quota" }, 503);
      return json({ error: "ai_failed" }, 502);
    }
  },
};
