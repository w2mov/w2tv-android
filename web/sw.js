// Guarda as telas do app para abrir rápido. Vídeos e dados vêm sempre da internet.
const V = "w2tv-web-v14";
const FILES = ["./", "index.html", "app.css", "app.js", "player.js", "config.js", "manifest.webmanifest",
  "img/hero_banner.jpg", "img/live_card.jpg", "img/w2tv_logo.png", "img/icon-192.png", "img/ic_live.png", "img/ic_programs.png", "img/ic_clapper.png", "img/ic_play.png", "img/ic_home.png", "img/ic_search.png",
  "img/prog_w2cast.jpg", "img/prog_panorama.jpg", "img/prog_investigacao.jpg", "img/prog_entrevistas.jpg", "img/patrocinador.png"];
self.addEventListener("install", (e) => { e.waitUntil(caches.open(V).then((c) => c.addAll(FILES)).catch(() => {})); self.skipWaiting(); });
self.addEventListener("activate", (e) => {
  e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k !== V).map((k) => caches.delete(k)))));
  self.clients.claim();
});
self.addEventListener("fetch", (e) => {
  if (e.request.method !== "GET") return;
  const u = new URL(e.request.url);
  if (u.origin !== location.origin || u.pathname.endsWith("data.json")) return;
  // rede primeiro (pega a versão nova), cache se estiver sem internet
  e.respondWith(fetch(e.request).then((r) => {
    // só guarda respostas boas (nunca um erro 404/500 no lugar da tela)
    if (r.ok) { const copy = r.clone(); caches.open(V).then((c) => c.put(e.request, copy)); }
    return r;
  }).catch(() => caches.match(e.request, { ignoreSearch: true })
    .then((m) => m || (e.request.mode === "navigate" ? caches.match("index.html") : Response.error()))));
});
