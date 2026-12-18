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

const BLOCKED = /\b(nude|naked|nsfw|porn|sex|gore|telanjang|bugil|porno)\b/i;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/v1/health") return json({ ok: true });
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
