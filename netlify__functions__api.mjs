import { getStore } from "@netlify/blobs";
import webpush from "web-push";
import { randomUUID } from "node:crypto";

const store = getStore("remedios");
const json = (o, s = 200) =>
  new Response(JSON.stringify(o), { status: s, headers: { "content-type": "application/json", "cache-control": "no-store" } });
const okCode = (c) => typeof c === "string" && /^[a-z0-9]{6,32}$/.test(c);

async function vapid() {
  let k = await store.get("vapid", { type: "json" });
  if (!k) { k = webpush.generateVAPIDKeys(); await store.setJSON("vapid", k); }
  webpush.setVapidDetails("mailto:aviso@remedios.app", k.publicKey, k.privateKey);
  return k.publicKey;
}

const MT = ["pa", "gl", "bpm", "spo2"];
const okM = (m) => m && MT.includes(m.type) && Number.isFinite(+m.v1) && +m.v1 > 0 && Number.isFinite(+m.at) && +m.at > 0;
const cleanM = (m) => ({ id: String(m.id).slice(0, 40), type: m.type, v1: +m.v1, v2: Number.isFinite(+m.v2) ? +m.v2 : 0, at: +m.at });

const newTopic = () => "remedios-" + randomUUID().replace(/-/g, "");

// Aviso pelo app ntfy (funciona bem no iPhone). O nome do tópico é o segredo de quem acompanha.
async function ntfy(r, payload) {
  if (!r.ntfy) return;
  try {
    await fetch("https://ntfy.sh", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ topic: r.ntfy, title: payload.title, message: payload.body, priority: payload.priority || 3, tags: payload.tags || ["pill"], click: payload.url }),
    });
  } catch (_) {}
}

async function notify(r, key, payload) {
  const nt = ntfy(r, payload);
  await vapid();
  const dead = new Set();
  await Promise.allSettled((r.subs || []).map(async (s) => {
    try { await webpush.sendNotification(s, JSON.stringify(payload), { TTL: 3600, urgency: "high" }); }
    catch (e) { if (e.statusCode === 404 || e.statusCode === 410) dead.add(s.endpoint); }
  }));
  if (dead.size) { r.subs = r.subs.filter((s) => !dead.has(s.endpoint)); await store.setJSON(key, r); }
  await nt;
}

export default async (req) => {
  const url = new URL(req.url);
  const path = url.pathname.replace(/^\/api\/?/, "");
  try {
    if (req.method === "GET" && path === "vapid") return json({ key: await vapid() });

    if (req.method === "GET" && path === "manifest") {
      const c = (url.searchParams.get("c") || "").toLowerCase();
      const start = okCode(c) ? "/?c=" + c : "/";
      return new Response(JSON.stringify({
        name: "Remédios", short_name: "Remédios", start_url: start, scope: "/", display: "standalone",
        background_color: "#F4F7F6", theme_color: "#0F766E",
        icons: [{ src: "/icon.png", sizes: "512x512", type: "image/png", purpose: "any" }],
      }), { headers: { "content-type": "application/manifest+json" } });
    }

    if (req.method === "GET" && path === "room") {
      const c = (url.searchParams.get("c") || "").toLowerCase();
      if (!okCode(c)) return json({ error: "bad_code" }, 400);
      const r = await store.get("room:" + c, { type: "json" });
      if (!r) return json({ error: "not_found" }, 404);
      if (!r.ntfy) { r.ntfy = newTopic(); await store.setJSON("room:" + c, r); }
      return json({ patient: r.patient, meds: r.meds, events: r.events, updated: r.updated, taken: r.taken || [], takenDay: r.takenDay || "", remote: r.remote || [], measures: r.measures || [], mremote: r.mremote || [], ntfy: r.ntfy });
    }

    if (req.method !== "POST") return json({ error: "not_found" }, 404);
    const body = await req.json();
    const c = body.code;
    if (!okCode(c)) return json({ error: "bad_code" }, 400);
    const key = "room:" + c;
    let r = await store.get(key, { type: "json" });

    if (path === "subscribe") {
      if (!r) return json({ error: "not_found" }, 404);
      if (!body.sub || !body.sub.endpoint) return json({ error: "bad_sub" }, 400);
      r.subs = (r.subs || []).filter((s) => s.endpoint !== body.sub.endpoint);
      r.subs.push(body.sub);
      await store.setJSON(key, r);
      return json({ ok: true });
    }

    if (path === "test") {
      if (!r) return json({ error: "not_found" }, 404);
      await notify(r, key, { title: "✅ Avisos funcionando", body: "Você vai receber os lembretes dos remédios aqui.", url: url.origin + "/?c=" + c, tags: ["white_check_mark"] });
      return json({ ok: true });
    }

    if (path === "take") {
      if (!r) return json({ error: "not_found" }, 404);
      const med = String(body.med || "").slice(0, 80), time = String(body.time || "").slice(0, 5);
      const day = String(body.day || "").slice(0, 10);
      const m = (r.meds || []).find((x) => x.name === med && (x.times || []).includes(time));
      if (!m || !day) return json({ error: "bad_dose" }, 400);
      if (r.takenDay !== day) { r.takenDay = day; r.taken = []; r.remote = []; }
      r.taken = r.taken || []; r.remote = r.remote || [];
      if (r.taken.some((t) => t.med === med && t.time === time)) return json({ ok: true });
      r.taken.push({ med, time });
      r.remote.push({ med, time });
      r.events = [{ type: "taken", med, dose: m.dose || "", time, at: Date.now(), by: "acompanhante" }, ...(r.events || [])].slice(0, 30);
      await store.setJSON(key, r);
      return json({ ok: true });
    }

    if (path === "measure") {
      if (!r) return json({ error: "not_found" }, 404);
      const m = body.m || {};
      if (!okM({ ...m, at: m.at > 0 ? m.at : Date.now() }) || (m.type === "pa" && !(+m.v2 > 0))) return json({ error: "bad_measure" }, 400);
      const rec = cleanM({ id: "w" + Date.now() + Math.floor(Math.random() * 1000), type: m.type, v1: m.v1, v2: m.type === "pa" ? m.v2 : 0, at: m.at > 0 ? m.at : Date.now() });
      r.measures = [rec, ...(r.measures || [])].sort((a, b) => b.at - a.at).slice(0, 400);
      r.mremote = [...(r.mremote || []), rec].slice(-100);
      await store.setJSON(key, r);
      return json({ ok: true });
    }

    if (path === "ack") {
      if (!r || !body.secret || r.secret !== body.secret) return json({ error: "forbidden" }, 403);
      const items = Array.isArray(body.items) ? body.items : [];
      r.remote = (r.remote || []).filter((x) => !items.some((t) => t.med === x.med && t.time === x.time));
      if (Array.isArray(body.mids)) r.mremote = (r.mremote || []).filter((x) => !body.mids.includes(x.id));
      await store.setJSON(key, r);
      return json({ ok: true });
    }

    if (path === "sync" || path === "event") {
      if (!body.secret || String(body.secret).length < 12) return json({ error: "bad_secret" }, 400);
      if (r && r.secret !== body.secret) return json({ error: "forbidden" }, 403);
      if (!r) r = { secret: body.secret, patient: "", meds: [], events: [], subs: [] };
      if (!r.ntfy) r.ntfy = newTopic();

      if (path === "sync") {
        r.patient = String(body.patient || "").slice(0, 60);
        r.meds = (Array.isArray(body.meds) ? body.meds : []).slice(0, 60);
        if (body.day) {
          const day = String(body.day).slice(0, 10);
          const local = (Array.isArray(body.taken) ? body.taken : []).slice(0, 300)
            .map((t) => ({ med: String(t.med || "").slice(0, 80), time: String(t.time || "").slice(0, 5) }));
          const remote = r.takenDay === day ? (r.remote || []) : [];
          r.taken = [...local, ...remote.filter((x) => !local.some((t) => t.med === x.med && t.time === x.time))];
          r.remote = remote;
          r.takenDay = day;
        }
        if (Array.isArray(body.measures)) {
          const local = body.measures.filter((m) => okM(m) && m.id).slice(0, 300).map(cleanM);
          const mremote = r.mremote || [];
          r.measures = [...local, ...mremote.filter((x) => !local.some((m) => m.id === x.id))].sort((a, b) => b.at - a.at);
          r.mremote = mremote;
        }
        r.updated = Date.now();
        await store.setJSON(key, r);
        return json({ ok: true });
      }

      const med = String(body.med || "").slice(0, 80), dose = String(body.dose || "").slice(0, 30), time = String(body.time || "").slice(0, 5);
      const type = body.type === "taken" ? "taken" : "alarm";
      if (type === "taken" && body.day) {
        const day = String(body.day).slice(0, 10);
        if (r.takenDay !== day) { r.takenDay = day; r.taken = []; r.remote = []; }
        r.taken = r.taken || [];
        if (!r.taken.some((t) => t.med === med && t.time === time)) r.taken.push({ med, time });
      }
      r.events = [{ type, med, dose, time, at: Date.now() }, ...(r.events || [])].slice(0, 30);
      await store.setJSON(key, r);
      const who = r.patient || "O paciente";
      await notify(r, key, type === "taken"
        ? { title: "✅ Remédio tomado", body: `${who} tomou ${med} (${dose}).`, url: url.origin + "/?c=" + c, tags: ["white_check_mark"] }
        : { title: "💊 Hora do remédio", body: `${who} deve tomar ${med} (${dose}) às ${time}.`, url: url.origin + "/?c=" + c, priority: 5, tags: ["pill"] });
      return json({ ok: true });
    }
    return json({ error: "not_found" }, 404);
  } catch (e) {
    return json({ error: String(e && e.message || e) }, 500);
  }
};

export const config = { path: "/api/*" };
