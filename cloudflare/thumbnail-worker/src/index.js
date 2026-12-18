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
 * GET /v1/tiktok-chat?uniqueId=<username>   (WebSocket)
 *   Komentar TikTok lewat Euler Stream KHUSUS pengguna pembaca layar (tunanetra).
 *   Kunci Euler milik pembuat disimpan di server ini dan TIDAK pernah dikirim ke HP pengguna:
 *   Worker menyambung ke Euler, lalu meneruskan isinya ke aplikasi.
 *   Header: Authorization: Bearer <token Firebase>, X-Natara-Access: screen-reader
 *
 * POST /v1/admin/euler-key   (khusus email pembuat yang terverifikasi)
 *   Body JSON: { "key": "..." }  → menyimpan / mengganti kunci Euler di server.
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
    const { op, day, limit, name, value } = await request.json();
    if (op === "kv_get") return json({ value: (await this.state.storage.get("kv:" + name)) || "" });
    if (op === "kv_put") { await this.state.storage.put("kv:" + name, String(value || "")); return json({ ok: true }); }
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

// ------------------------------------------------------------------ Euler Stream (khusus pembaca layar)
function vault(env) { return env.QUOTA.get(env.QUOTA.idFromName("vault")); }

async function vaultGet(env, name) {
  const r = await vault(env).fetch("https://q/", { method: "POST", body: JSON.stringify({ op: "kv_get", name }) });
  return (await r.json()).value || "";
}

async function userFrom(request, env) {
  const auth = request.headers.get("authorization") || "";
  return verifyFirebaseToken(auth.replace(/^Bearer\s+/i, ""), env.FIREBASE_PROJECT).catch(() => null);
}

function isCreator(user) {
  return user && user.email_verified === true && CREATORS.has(String(user.email || "").toLowerCase());
}

async function saveEulerKey(request, env) {
  const user = await userFrom(request, env);
  if (!user) return json({ error: "login" }, 401);
  if (!isCreator(user)) return json({ error: "forbidden" }, 403);
  let body;
  try { body = await request.json(); } catch { return json({ error: "bad_request" }, 400); }
  const key = String(body.key || "").trim();
  if (key.length < 10 || key.length > 400) return json({ error: "bad_request" }, 400);
  await vault(env).fetch("https://q/", { method: "POST", body: JSON.stringify({ op: "kv_put", name: "euler", value: key }) });
  return json({ ok: true });
}

async function tiktokChat(request, env, url) {
  if ((request.headers.get("upgrade") || "").toLowerCase() !== "websocket") return json({ error: "websocket_only" }, 426);
  const user = await userFrom(request, env);
  if (!user) return json({ error: "login" }, 401);
  const creator = isCreator(user);
  // hanya untuk aplikasi yang sedang dipakai dengan pembaca layar (diperiksa terus-menerus oleh aplikasi)
  if (!creator && (request.headers.get("x-natara-access") || "") !== "screen-reader") return json({ error: "screen_reader_only" }, 403);
  const uniqueId = String(url.searchParams.get("uniqueId") || "").replace(/^@/, "").trim();
  if (!/^[A-Za-z0-9._]{2,40}$/.test(uniqueId)) return json({ error: "bad_request" }, 400);
  // batas sambungan per hari per akun (sambung ulang otomatis ikut dihitung)
  if (!creator) {
    const day = new Date().toISOString().slice(0, 10);
    const stub = env.QUOTA.get(env.QUOTA.idFromName("ws:" + user.sub));
    const take = await (await stub.fetch("https://q/", { method: "POST", body: JSON.stringify({ op: "take", day, limit: parseInt(env.WS_DAILY_LIMIT || "80", 10) }) })).json();
    if (!take.ok) return json({ error: "daily_limit" }, 429);
  }
  const key = await vaultGet(env, "euler");
  if (!key) return json({ error: "not_configured" }, 503);

  const upstreamUrl = "https://ws.eulerstream.com/?uniqueId=" + encodeURIComponent(uniqueId) +
    "&apiKey=" + encodeURIComponent(key) + "&features.bundleEvents=true";
  let up;
  try { up = await fetch(upstreamUrl, { headers: { Upgrade: "websocket" } }); } catch { return json({ error: "upstream" }, 502); }
  const upstream = up.webSocket;
  if (!upstream) return json({ error: "upstream", status: up.status }, 502);
  upstream.accept();

  const pair = new WebSocketPair();
  const [client, server] = Object.values(pair);
  server.accept();
  const safeCode = (c) => (c === 1000 || (c >= 3000 && c <= 4999)) ? c : 1011;
  upstream.addEventListener("message", (e) => { try { server.send(e.data); } catch {} });
  server.addEventListener("message", (e) => { try { upstream.send(e.data); } catch {} });
  upstream.addEventListener("close", (e) => { try { server.close(safeCode(e.code), String(e.reason || "").slice(0, 120)); } catch {} });
  server.addEventListener("close", (e) => { try { upstream.close(safeCode(e.code), "client"); } catch {} });
  upstream.addEventListener("error", () => { try { server.close(1011, "upstream"); } catch {} });
  server.addEventListener("error", () => { try { upstream.close(1011, "client"); } catch {} });
  return new Response(null, { status: 101, webSocket: client });
}

const BLOCKED = /\b(nude|naked|nsfw|porn|sex|gore|telanjang|bugil|porno)\b/i;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/v1/health") return json({ ok: true });
    if (url.pathname === "/v1/tiktok-chat") return tiktokChat(request, env, url);
    if (url.pathname === "/v1/admin/euler-key" && request.method === "POST") return saveEulerKey(request, env);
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
