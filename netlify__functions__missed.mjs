import { store, notify } from "./lib/shared.mjs";

const p2 = (n) => String(n).padStart(2, "0");

// Avisa quem acompanha quando uma dose não foi registrada depois do tempo de tolerância.
export async function check(key, now = Date.now()) {
  const r = await store.get(key, { type: "json" });
  if (!r || !(r.grace > 0) || typeof r.tz !== "number" || !Array.isArray(r.meds)) return 0;
  const loc = new Date(now + r.tz * 60000);
  const day = `${loc.getUTCFullYear()}-${p2(loc.getUTCMonth() + 1)}-${p2(loc.getUTCDate())}`;
  const dow = loc.getUTCDay();
  const mins = loc.getUTCHours() * 60 + loc.getUTCMinutes();
  const taken = new Set((r.takenDay === day ? r.taken || [] : []).map((t) => t.med + "|" + t.time));
  const sent = new Set(r.missedDay === day ? r.missed || [] : []);
  const late = [];
  for (const m of r.meds) {
    if (!m.enabled) continue;
    if (Array.isArray(m.days) && !m.days.includes(dow)) continue;
    if (m.end && day > m.end) continue;
    for (const t of m.times || []) {
      const [h, mi] = t.split(":").map(Number);
      const diff = mins - (h * 60 + mi);
      const k = m.name + "|" + t;
      if (diff >= r.grace && diff <= r.grace + 90 && !taken.has(k) && !sent.has(k)) late.push({ m, t, k });
    }
  }
  if (!late.length) return 0;
  r.missedDay = day;
  r.missed = [...sent, ...late.map((l) => l.k)];
  r.events = [...late.map((l) => ({ type: "missed", med: l.m.name, dose: l.m.dose || "", time: l.t, at: now })), ...(r.events || [])].slice(0, 30);
  await store.setJSON(key, r);
  const who = r.patient || "O paciente";
  const lista = late.map((l) => `${l.m.name} (${l.m.dose || ""}) das ${l.t}`).join("; ");
  await notify(r, key, {
    title: "⚠️ Dose não registrada",
    body: `${who} ainda não tomou: ${lista}.`,
    url: (process.env.URL || "") + "/?c=" + key.slice(5),
    priority: 5,
    tags: ["warning"],
  });
  return late.length;
}

export default async () => {
  const { blobs } = await store.list({ prefix: "room:" });
  for (const b of blobs) {
    try { await check(b.key); } catch (_) {}
  }
};

export const config = { schedule: "*/5 * * * *" };
