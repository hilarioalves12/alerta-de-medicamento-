import { getStore } from "@netlify/blobs";
import webpush from "web-push";
import { randomUUID } from "node:crypto";

export const store = getStore("remedios");

export async function vapid() {
  let k = await store.get("vapid", { type: "json" });
  if (!k) { k = webpush.generateVAPIDKeys(); await store.setJSON("vapid", k); }
  webpush.setVapidDetails("mailto:aviso@remedios.app", k.publicKey, k.privateKey);
  return k.publicKey;
}

export const newTopic = () => "remedios-" + randomUUID().replace(/-/g, "");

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

export async function notify(r, key, payload) {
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
