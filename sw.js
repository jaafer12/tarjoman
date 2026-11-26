// Service worker: caches the app shell per version so it works offline.
// A new version waits until the user taps "حدّث الآن" (message: skipWaiting).
const VERSION = "1.1.0";
const CACHE = "tarjoman-" + VERSION;
const FONT_CACHE = "tarjoman-fonts";
const OCR_CACHE = "tarjoman-ocr";
const ASSETS = [
  "./", "index.html", "css/app.css", "js/version.js", "js/phrases.js", "js/app.js",
  "manifest.webmanifest", "version.json",
  "icons/icon-192.png", "icons/icon-512.png", "icons/maskable-512.png"
];

self.addEventListener("install", e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(ASSETS.map(u => new Request(u, { cache: "reload" })))));
});

self.addEventListener("activate", e => {
  e.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys.filter(k => k.startsWith("tarjoman-") && k !== CACHE && k !== FONT_CACHE && k !== OCR_CACHE).map(k => caches.delete(k)));
    await self.clients.claim();
  })());
});

self.addEventListener("message", e => { if (e.data === "skipWaiting") self.skipWaiting(); });

self.addEventListener("fetch", e => {
  const req = e.request;
  if (req.method !== "GET") return;
  const url = new URL(req.url);

  // Google Fonts: stale-while-revalidate
  if (url.hostname === "fonts.googleapis.com" || url.hostname === "fonts.gstatic.com") {
    e.respondWith((async () => {
      const c = await caches.open(FONT_CACHE);
      const hit = await c.match(req);
      const net = fetch(req).then(r => { if (r.ok || r.type === "opaque") c.put(req, r.clone()); return r; }).catch(() => hit);
      return hit || net;
    })());
    return;
  }
  // OCR engine + language files (jsDelivr, version-pinned): cache first, so photo reading works offline
  if (url.hostname === "cdn.jsdelivr.net") {
    e.respondWith((async () => {
      const c = await caches.open(OCR_CACHE);
      const hit = await c.match(req);
      if (hit) return hit;
      const r = await fetch(req);
      if (r.ok) c.put(req, r.clone());
      return r;
    })());
    return;
  }
  if (url.origin !== location.origin) return; // translation APIs go straight to the network

  // version.json: always ask the network first so update checks are real
  if (url.pathname.endsWith("/version.json")) {
    e.respondWith(fetch(req, { cache: "no-store" }).catch(() => caches.match("version.json")));
    return;
  }

  // App shell: cache first
  e.respondWith((async () => {
    const hit = await caches.match(req, { ignoreSearch: true });
    if (hit) return hit;
    try { return await fetch(req); }
    catch { return req.mode === "navigate" ? caches.match("index.html") : Response.error(); }
  })());
});
