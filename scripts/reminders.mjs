// Pengingat jadwal live dari server (dijalankan GitHub Actions setiap ±10 menit, tanpa kunci akun layanan).
// 1) Baca jadwal live di profiles/{uid}.schedule
// 2) Jadwal yang mulai dalam ≤ 20 menit → kirim notifikasi ke semua pengikut (follows/{pengikut}/creators/{kreator})
// 3) Tandai di reminders_sent/{kreator_waktu} supaya tidak terkirim dua kali (koleksi ini tidak bisa dibaca aplikasi).
const PROJECT = process.env.PROJECT || "stream-by-natan-29448";
const TOKEN = process.env.ACCESS_TOKEN;
const DRY = process.env.DRY_RUN === "1";
const WINDOW_MS = 20 * 60_000;
if (!TOKEN) { console.error("ACCESS_TOKEN kosong"); process.exit(1); }

const FS = `https://firestore.googleapis.com/v1/projects/${PROJECT}/databases/(default)/documents`;
const H = { authorization: `Bearer ${TOKEN}`, "content-type": "application/json" };

async function api(url, opts = {}) {
  const r = await fetch(url, { ...opts, headers: { ...H, ...(opts.headers || {}) } });
  const t = await r.text();
  let j = null; try { j = JSON.parse(t); } catch {}
  if (!r.ok) { const e = new Error(`${r.status} ${t.slice(0, 300)}`); e.status = r.status; throw e; }
  return j;
}

// nilai Firestore REST → JS
function val(v) {
  if (!v) return null;
  if ("stringValue" in v) return v.stringValue;
  if ("integerValue" in v) return Number(v.integerValue);
  if ("doubleValue" in v) return v.doubleValue;
  if ("booleanValue" in v) return v.booleanValue;
  if ("timestampValue" in v) return Date.parse(v.timestampValue);
  if ("arrayValue" in v) return (v.arrayValue.values || []).map(val);
  if ("mapValue" in v) return Object.fromEntries(Object.entries(v.mapValue.fields || {}).map(([k, x]) => [k, val(x)]));
  return null;
}
const fields = (doc) => Object.fromEntries(Object.entries(doc.fields || {}).map(([k, x]) => [k, val(x)]));
const idOf = (name) => name.split("/").pop();

async function listAll(path) {
  const out = []; let page = "";
  do {
    const j = await api(`${FS}/${path}?pageSize=300${page ? `&pageToken=${page}` : ""}`);
    out.push(...(j.documents || [])); page = j.nextPageToken || "";
  } while (page);
  return out;
}

async function followersOf() {
  // semua dokumen follows/*/creators/* (collection group tanpa filter → tidak butuh indeks)
  const rows = await api(`${FS}:runQuery`, { method: "POST", body: JSON.stringify({ structuredQuery: { from: [{ collectionId: "creators", allDescendants: true }] } }) });
  const map = new Map();
  for (const r of rows) {
    if (!r.document) continue;
    const parts = r.document.name.split("/");
    const creator = parts.pop(); parts.pop(); const follower = parts.pop();
    if (!map.has(creator)) map.set(creator, new Set());
    map.get(creator).add(follower);
  }
  return map;
}

async function tokenOf(uid) {
  try { return fields(await api(`${FS}/users/${uid}`)).fcmToken || ""; } catch (e) { if (e.status === 404) return ""; throw e; }
}

async function claim(key) {
  // dibuat hanya kalau belum ada (currentDocument.exists=false) → aman walau dua proses jalan bersamaan
  try {
    await api(`${FS}/reminders_sent?documentId=${encodeURIComponent(key)}`, { method: "POST", body: JSON.stringify({ fields: { at: { integerValue: String(Date.now()) } } }) });
    return true;
  } catch (e) { if (e.status === 409) return false; throw e; }
}

async function send(token, data) {
  // pesan data saja: aplikasi menampilkan sendiri & mencegah dobel dengan pemeriksa di HP
  try {
    await api(`https://fcm.googleapis.com/v1/projects/${PROJECT}/messages:send`, {
      method: "POST",
      body: JSON.stringify({ message: { token, data, android: { priority: "HIGH", ttl: "1800s" } } }),
    });
    return true;
  } catch (e) { console.log("  gagal kirim:", e.message.slice(0, 120)); return false; }
}

// Uji izin (tanpa mengirim apa pun ke HP): baca daftar pengikut & coba FCM dengan validate_only
if (process.env.SELF_TEST === "1") {
  const f = await followersOf();
  console.log(`uji: ${f.size} kreator punya pengikut`);
  let tok = "";
  for (const set of f.values()) { for (const u of set) { tok = await tokenOf(u); if (tok) break; } if (tok) break; }
  if (!tok) for (const d of await listAll("users")) { tok = fields(d).fcmToken || ""; if (tok) break; }
  if (!tok) { console.log("uji: belum ada token HP"); process.exit(0); }
  const r = await fetch(`https://fcm.googleapis.com/v1/projects/${PROJECT}/messages:send`, { method: "POST", headers: H,
    body: JSON.stringify({ validate_only: true, message: { token: tok, data: { kind: "test" } } }) });
  console.log(`uji FCM: ${r.status} ${(await r.text()).slice(0, 200)}`);
  process.exit(0);
}

const now = Date.now();
const profiles = await listAll("profiles");
const due = [];
for (const d of profiles) {
  const p = fields(d);
  for (const s of (Array.isArray(p.schedule) ? p.schedule : [])) {
    const at = Number(s && s.at);
    if (at && at - now > 0 && at - now <= WINDOW_MS) due.push({ uid: idOf(d.name), name: p.name || p.username || "Kreator", title: String(s.title || "Live"), at });
  }
}
console.log(`profil: ${profiles.length}, jadwal yang dekat: ${due.length}`);
if (!due.length) process.exit(0);

const followers = await followersOf();
const tokens = new Map();
let sent = 0;
for (const j of due) {
  const key = `${j.uid}_${j.at}`;
  const list = [...(followers.get(j.uid) || [])];
  console.log(`- ${j.name}: "${j.title}", ${Math.round((j.at - now) / 60000)} menit lagi, ${list.length} pengikut`);
  if (!list.length || DRY) continue;
  if (!(await claim(key))) { console.log("  sudah pernah dikirim"); continue; }
  const mins = Math.max(1, Math.round((j.at - now) / 60000));
  for (const f of list) {
    if (!tokens.has(f)) tokens.set(f, await tokenOf(f));
    const t = tokens.get(f);
    if (!t) continue;
    if (await send(t, { kind: "schedule", key: `sch_${key}`, title: `${j.name} segera live`, body: `${j.title}, sekitar ${mins} menit lagi.` })) sent++;
  }
}
console.log(`terkirim: ${sent}`);
