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
      return json({ patient: r.patient, meds: r.meds, events: r.events, updated: r.updated, taken: r.taken || [], takenDay: r.takenDay || "", ntfy: r.ntfy });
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

    if (path === "sync" || path === "event") {
      if (!body.secret || String(body.secret).length < 12) return json({ error: "bad_secret" }, 400);
      if (r && r.secret !== body.secret) return json({ error: "forbidden" }, 403);
      if (!r) r = { secret: body.secret, patient: "", meds: [], events: [], subs: [] };
      if (!r.ntfy) r.ntfy = newTopic();

      if (path === "sync") {
        r.patient = String(body.patient || "").slice(0, 60);
        r.meds = (Array.isArray(body.meds) ? body.meds : []).slice(0, 60);
        if (body.day) {
          r.taken = (Array.isArray(body.taken) ? body.taken : []).slice(0, 300)
            .map((t) => ({ med: String(t.med || "").slice(0, 80), time: String(t.time || "").slice(0, 5) }));
          r.takenDay = String(body.day).slice(0, 10);
        }
        r.updated = Date.now();
        await store.setJSON(key, r);
        return json({ ok: true });
      }

      const med = String(body.med || "").slice(0, 80), dose = String(body.dose || "").slice(0, 30), time = String(body.time || "").slice(0, 5);
      const type = body.type === "taken" ? "taken" : "alarm";
      if (type === "taken" && body.day) {
        const day = String(body.day).slice(0, 10);
        if (r.takenDay !== day) { r.takenDay = day; r.taken = []; }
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
