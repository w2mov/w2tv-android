/* W2TV para computador (PWA). Funciona com mouse e com as setas do teclado/controle. */
"use strict";

const CFG = window.W2TV_CONFIG || {};
const KEY = CFG.apiKey || "";
const CHANNEL = "UCInt-DBgnmwsgPp3A5VtGWA";
const UPLOADS = "UU" + CHANNEL.slice(2);
const PROGRAMS = [
  { name: "W2CAST", list: "PLX_YZKICimhZsQBe8NkSSe9U_kAvvVZTs", img: "img/prog_w2cast.jpg",
    desc: "O podcast da W2TV. Bate-papo sobre política, cultura e empreendedorismo." },
  { name: "Panorama 360", list: "PLRr0bTsi6Tcs", img: "img/prog_panorama.jpg",
    desc: "Programa semanal de análise política e notícias, ao vivo no YouTube." },
  { name: "W2 Investigação", list: "PLfarF31yqk9E", img: "img/prog_investigacao.jpg",
    desc: "Os vídeos do programa W2 Investigação, direto do canal W2TV." },
  { name: "Entrevistas", list: "PLX_YZKICimhatqa4HZ05o1CkqtsZ3i74g", img: "img/prog_entrevistas.jpg",
    desc: "As entrevistas exclusivas do canal W2TV." },
];
const SHORTS_MAX = 60;

const $ = (s, el = document) => el.querySelector(s);
const $$ = (s, el = document) => [...el.querySelectorAll(s)];
const view = $("#view");
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const thumb = (id, hq) => `https://i.ytimg.com/vi/${id}/${hq ? "maxresdefault" : "hqdefault"}.jpg`;

/* ---------- armazenamento local ---------- */
const store = {
  get(k, d) { try { const v = localStorage.getItem("w2tv_" + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem("w2tv_" + k, JSON.stringify(v)); } catch (e) {} },
};

/* ---------- YouTube Data API ---------- */
async function api(path, params) {
  const u = new URL("https://www.googleapis.com/youtube/v3/" + path);
  Object.entries({ ...params, key: KEY }).forEach(([k, v]) => u.searchParams.set(k, v));
  const r = await fetch(u);
  if (!r.ok) throw new Error("API " + r.status);
  return r.json();
}
function isoDur(s) {
  const m = /P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?/.exec(s || "");
  return m ? (+m[1] || 0) * 86400 + (+m[2] || 0) * 3600 + (+m[3] || 0) * 60 + (+m[4] || 0) : 0;
}
function fmtDur(t) {
  if (!t) return "";
  const h = Math.floor(t / 3600), m = Math.floor((t % 3600) / 60), s = t % 60;
  return (h ? h + ":" + String(m).padStart(2, "0") : m) + ":" + String(s).padStart(2, "0");
}
function fmtDate(iso) {
  const d = new Date(iso);
  return isNaN(d) ? "" : d.toLocaleDateString("pt-BR");
}
function ago(iso) {
  const d = (Date.now() - new Date(iso)) / 86400000;
  if (isNaN(d)) return "";
  if (d < 1) return "hoje";
  if (d < 2) return "ontem";
  if (d < 30) return `há ${Math.floor(d)} dias`;
  if (d < 365) { const m = Math.floor(d / 30); return m === 1 ? "há 1 mês" : `há ${m} meses`; }
  const y = Math.floor(d / 365); return y === 1 ? "há 1 ano" : `há ${y} anos`;
}

async function listIds(playlistId, max = 1000) {
  const ids = []; let page = "";
  do {
    const j = await api("playlistItems", { part: "contentDetails", maxResults: 50, playlistId, ...(page ? { pageToken: page } : {}) });
    (j.items || []).forEach((i) => i.contentDetails && ids.push(i.contentDetails.videoId));
    page = j.nextPageToken || "";
  } while (page && ids.length < max);
  return ids;
}
async function details(ids) {
  const out = [];
  for (let i = 0; i < ids.length; i += 50) {
    const j = await api("videos", { part: "snippet,statistics,contentDetails,liveStreamingDetails", id: ids.slice(i, i + 50).join(",") });
    (j.items || []).forEach((o) => out.push({
      id: o.id,
      title: o.snippet.title,
      pub: o.snippet.publishedAt,
      views: +(o.statistics && o.statistics.viewCount) || 0,
      dur: isoDur(o.contentDetails && o.contentDetails.duration),
      live: o.snippet.liveBroadcastContent || "none",
      start: (o.liveStreamingDetails && o.liveStreamingDetails.scheduledStartTime) || "",
    }));
  }
  return out;
}

/* Todos os vídeos do canal (guardados por 30 min para abrir rápido). */
const DATA = { all: [], byId: {}, programs: {} };
async function loadChannel(force) {
  const c = store.get("cache", null);
  if (!force && c && Date.now() - c.t < 3 * 3600000) { setAll(c.v); return; }
  const v = await details(await listIds(UPLOADS));
  store.set("cache", { t: Date.now(), v });
  setAll(v);
}
function setAll(v) {
  DATA.all = v; DATA.byId = {};
  v.forEach((x) => (DATA.byId[x.id] = x));
}
const playable = () => DATA.all.filter((v) => v.live !== "upcoming" && (v.live === "live" || v.dur > SHORTS_MAX));
const recent = () => playable().filter((v) => v.live === "none").sort((a, b) => new Date(b.pub) - new Date(a.pub));
const top10 = () => recent().slice().sort((a, b) => b.views - a.views).slice(0, 10);
const liveNow = () => DATA.all.find((v) => v.live === "live");
const upcoming = () => DATA.all.filter((v) => v.live === "upcoming").sort((a, b) => new Date(a.start) - new Date(b.start));

async function programVideos(p) {
  if (DATA.programs[p.list]) return DATA.programs[p.list];
  const ids = await listIds(p.list, 300);
  const missing = ids.filter((id) => !DATA.byId[id]);
  if (missing.length) (await details(missing)).forEach((x) => (DATA.byId[x.id] = x));
  const vids = ids.map((id) => DATA.byId[id]).filter((v) => v && v.live !== "upcoming" && (v.live === "live" || v.dur > SHORTS_MAX));
  return (DATA.programs[p.list] = vids);
}

/* ---------- continuar assistindo / minha lista ---------- */
const watch = () => store.get("watch", {});
function saveWatch(v, t, dur) {
  const w = watch();
  if (dur && t > dur - 30) delete w[v.id];
  else if (t > 15) w[v.id] = { id: v.id, title: v.title, t: Math.floor(t), dur: Math.floor(dur), ts: Date.now() };
  store.set("watch", w);
}
const myList = () => store.get("mylist", []);
function toggleList(v) {
  let l = myList();
  const has = l.some((x) => x.id === v.id);
  l = has ? l.filter((x) => x.id !== v.id) : [{ id: v.id, title: v.title, pub: v.pub, dur: v.dur }, ...l];
  store.set("mylist", l);
  toast(has ? "Removido da Minha Lista" : "Adicionado à Minha Lista");
  return !has;
}

/* ---------- componentes ---------- */
function videoCard(v, queue, extra = "") {
  const w = watch()[v.id];
  const pct = w && w.dur ? Math.min(100, (w.t / w.dur) * 100) : 0;
  const isNew = Date.now() - new Date(v.pub) < 3 * 86400000;
  return `<div class="card ${extra}" data-nav data-vid="${v.id}" data-q="${queue}" tabindex="0">
    <img loading="lazy" src="${thumb(v.id)}" alt="">
    ${v.live === "live" ? '<span class="badge live">AO VIVO</span>' : isNew ? '<span class="badge">NOVO</span>' : ""}
    ${v.dur && v.live === "none" ? `<span class="dur">${fmtDur(v.dur)}</span>` : ""}
    <div class="play"></div>
    <div class="ttl">${esc(v.title)}</div>
    ${pct ? `<div class="prog" style="width:${pct}%"></div>` : ""}
  </div>`;
}
function topCard(v, i) {
  return `<div class="card top" data-nav data-vid="${v.id}" data-q="top" tabindex="0">
    <img loading="lazy" src="${thumb(v.id)}" alt="">
    <div class="shade"></div><div class="play"></div>
    <div class="rank"><div class="num">${i + 1}</div>
      <div class="meta"><b>${esc(v.title)}</b><span>${fmtDate(v.pub)}</span></div></div>
  </div>`;
}
function row(icon, title, sub, inner, cls = "") {
  return `<section class="row ${cls}">
    <div class="rowhead"><h2><i>${icon}</i>${title}</h2><p>${sub}</p></div>
    <div class="track"><button class="arrow l" tabindex="-1">‹</button>
      <div class="scroller">${inner}</div>
      <button class="arrow r" tabindex="-1">›</button></div>
  </section>`;
}
let QUEUES = {};

/* ---------- telas ---------- */
function loading() { view.innerHTML = '<div class="loading"><div class="spin"></div></div>'; }

async function home() {
  setNav("home");
  if (!DATA.all.length) loading();
  try { await loadChannel(); if (!home.fresh) { home.fresh = 1; await refreshRecent(); } } catch (e) {
    view.innerHTML = `<div class="msg">Não foi possível carregar os vídeos (${esc(e.message)}). <button class="btn" data-nav onclick="location.reload()">Tentar de novo</button></div>`;
    return;
  }
  const lv = liveNow(), up = upcoming().slice(0, 4), rec = recent(), top = top10();
  const cont = Object.values(watch()).sort((a, b) => b.ts - a.ts).slice(0, 12).map((w) => DATA.byId[w.id] || { id: w.id, title: w.title, pub: "", dur: w.dur, live: "none" });
  const mine = myList().map((m) => DATA.byId[m.id] || { ...m, live: "none" });
  QUEUES = { rec, top, cont, mine, live: lv ? [lv] : [] };

  let liveInner = `<div class="card live" data-nav data-live tabindex="0"><img src="img/live_card.jpg" alt="">
      ${lv ? '<span class="badge live">AO VIVO AGORA</span>' : ""}<div class="play"></div>
      <div class="ttl">${lv ? esc(lv.title) : "Sinal ao vivo da W2TV"}</div></div>`;
  up.forEach((v) => (liveInner += `<div class="card" data-nav tabindex="0" data-upcoming="${v.id}"><img loading="lazy" src="${thumb(v.id)}" alt="">
      <span class="badge">EM BREVE • ${new Date(v.start).toLocaleString("pt-BR", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" })}</span>
      <div class="ttl">${esc(v.title)}</div></div>`));

  view.innerHTML = `
    <div class="hero"><div class="act">
      <button class="livebtn" data-nav data-live id="livebtn">▶ ASSISTIR AO VIVO</button>
      <span class="tag">${lv ? "Ao vivo agora: " + esc(lv.title) : "Sinal ao vivo da W2TV"}</span></div></div>
    <div class="rows">
      ${row("📡", "Ao Vivo", "Acompanhe nossa programação em tempo real", liveInner)}
      ${row("▣", "Programas", "Nossos programas, podcasts e entrevistas exclusivas",
        PROGRAMS.filter((p) => p.list).map((p, i) => `<a class="card prog" data-nav href="#/programa/${i}" tabindex="0"><img src="${p.img}" alt="${esc(p.name)}"></a>`).join(""))}
      ${cont.length ? row("⏵", "Continuar assistindo", "De onde você parou", cont.map((v) => videoCard(v, "cont")).join("")) : ""}
      ${row("🎬", "Últimos Vídeos", "Os conteúdos mais recentes da W2TV", rec.slice(0, 40).map((v) => videoCard(v, "rec")).join(""))}
      ${row("▶", "Top 10 • Mais Vistos", "Os vídeos mais assistidos do canal W2TV", top.map(topCard).join(""), "toprow")}
      ${mine.length ? row("+", "Minha Lista", "Os vídeos que você salvou", mine.map((v) => videoCard(v, "mine")).join("")) : ""}
    </div>`;
  wireRows();
  restoreFocus() || focusEl($("#livebtn"), true);
}

async function program(i) {
  setNav("");
  const p = PROGRAMS[i];
  if (!p) return (location.hash = "#/");
  loading();
  let vids;
  try { await loadChannel(); vids = await programVideos(p); } catch (e) {
    view.innerHTML = `<div class="msg">Não foi possível carregar o programa.</div>`; return;
  }
  const desc = store.get("sortDesc", true);
  const list = vids.slice().sort((a, b) => (desc ? 1 : -1) * (new Date(b.pub) - new Date(a.pub)));
  QUEUES = { prog: list };
  const latest = list.slice().sort((a, b) => new Date(b.pub) - new Date(a.pub))[0];
  const w = watch();
  const cont = list.find((v) => w[v.id]);
  let shown = 12;
  const years = latest ? new Date(latest.pub).getFullYear() : "";

  view.innerHTML = `
    <div class="phero"><div class="img" id="pimg" style="background-image:url(${latest ? thumb(latest.id, true) : p.img})"></div>
      <a class="back" data-nav href="#/" tabindex="0">←</a>
      <div class="txt"><h1>${esc(p.name)}</h1>
        <div class="chips"><span class="chip">Programa</span><span class="chip">${list.length} vídeos</span>${years ? `<span class="chip">${years}</span>` : ""}${latest ? `<span class="chip">Último: ${fmtDate(latest.pub)}</span>` : ""}</div>
        <p class="desc" id="pdesc">${esc(p.desc)}</p>
        <div class="btns"><button class="btn" data-nav id="pplay">▶ ${cont ? "Continuar assistindo" : "Assistir o mais recente"}</button>
        <button class="btn ghost" data-nav id="psort">Ordem: ${desc ? "mais recentes" : "mais antigos"}</button></div></div></div>
    <div class="tabs">Vídeos</div>
    <div class="grid" id="grid"></div><div class="more" id="more"></div>`;

  const grid = $("#grid"), more = $("#more");
  const draw = () => {
    grid.innerHTML = list.slice(0, shown).map((v, k) => {
      const ep = desc ? list.length - k : k + 1;
      return `<div class="gcard" data-nav tabindex="0" data-vid="${v.id}" data-q="prog">${videoCard(v, "prog").replace('data-nav', "").replace('tabindex="0"', "")}
        <h3>${esc(v.title)}</h3><small>Ep. ${ep} • ${fmtDate(v.pub)} • ${ago(v.pub)}</small></div>`;
    }).join("");
    more.innerHTML = list.length > shown ? `<button class="btn ghost" data-nav id="pmore">Ver mais vídeos (${list.length - shown} restantes)</button>` : "";
    const b = $("#pmore");
    if (b) b.onclick = () => { const k = shown; shown += 12; draw(); focusEl(grid.children[k], true); };
  };
  draw();
  grid.addEventListener("focusin", (e) => {
    const g = e.target.closest(".gcard"); if (!g) return;
    const v = DATA.byId[g.dataset.vid];
    if (v) { $("#pimg").style.backgroundImage = `url(${thumb(v.id, true)})`; $("#pdesc").textContent = v.title; }
  });
  $("#pplay").onclick = () => { const v = cont || latest; if (v) play(v.id, list); };
  $("#psort").onclick = () => { store.set("sortDesc", !desc); program(i); };
  focusEl($("#pplay"), true);
}

function search() {
  setNav("search");
  view.innerHTML = `<div class="search"><input id="q" data-nav placeholder="Buscar vídeos da W2TV…" autocomplete="off">
    <div class="hist" id="hist"></div></div><div class="grid" id="res"></div>`;
  const q = $("#q"), res = $("#res"), hist = $("#hist");
  const norm = (s) => s.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase();
  const showHist = () => {
    const h = store.get("hist", []);
    hist.innerHTML = h.map((t) => `<button class="navbtn" data-nav>${esc(t)}</button>`).join("") + (h.length ? '<button class="navbtn" data-nav data-clear>Limpar</button>' : "");
    $$("button", hist).forEach((b) => (b.onclick = () => {
      if (b.dataset.clear != null) { store.set("hist", []); showHist(); return; }
      q.value = b.textContent; run(); q.focus();
    }));
  };
  const run = () => {
    const t = norm(q.value.trim());
    if (!t) { res.innerHTML = ""; return; }
    const r = playable().filter((v) => norm(v.title).includes(t)).sort((a, b) => new Date(b.pub) - new Date(a.pub)).slice(0, 60);
    QUEUES = { res: r };
    res.innerHTML = r.length ? r.map((v) => `<div class="gcard" data-nav tabindex="0" data-vid="${v.id}" data-q="res">${videoCard(v, "res").replace('data-nav', "").replace('tabindex="0"', "")}
      <h3>${esc(v.title)}</h3><small>${fmtDate(v.pub)} • ${ago(v.pub)}</small></div>`).join("") : '<div class="msg">Nenhum vídeo encontrado.</div>';
  };
  const save = () => {
    const t = q.value.trim(); if (!t) return;
    store.set("hist", [t, ...store.get("hist", []).filter((x) => x !== t)].slice(0, 8)); showHist();
  };
  q.oninput = run;
  q.onkeydown = (e) => { if (e.key === "Enter") { save(); const f = res.querySelector("[data-nav]"); if (f) focusEl(f); } };
  res.addEventListener("click", save);
  showHist();
  loadChannel().then(run).catch(() => {});
  q.focus();
}

/* ---------- fileiras: setas do mouse e carrossel do Top 10 ---------- */
function wireRows() {
  $$(".track").forEach((t) => {
    const sc = $(".scroller", t);
    $(".arrow.l", t).onclick = () => sc.scrollBy({ left: -sc.clientWidth * 0.8, behavior: "smooth" });
    $(".arrow.r", t).onclick = () => sc.scrollBy({ left: sc.clientWidth * 0.8, behavior: "smooth" });
  });
  const tr = $(".toprow .scroller");
  if (tr) {
    const cards = $$(".card", tr);
    const set = (c) => {
      const i = cards.indexOf(c);
      tr.classList.add("carousel");
      cards.forEach((x, j) => { x.classList.toggle("cur", j === i); x.classList.toggle("near", Math.abs(j - i) === 1); });
      tr.scrollTo({ left: Math.max(0, c.offsetLeft - 70), behavior: "smooth" });
    };
    tr.addEventListener("focusin", (e) => { const c = e.target.closest(".card"); if (c) set(c); });
    tr.addEventListener("focusout", () => setTimeout(() => { if (!tr.contains(document.activeElement)) tr.classList.remove("carousel"); }, 50));
  }
}

/* ---------- player ---------- */
const P = { yt: null, queue: [], i: 0, v: null, timer: 0, idle: 0, ready: false, pending: null };
function loadYT() {
  if (window.YT && YT.Player) return Promise.resolve();
  return new Promise((res) => {
    window.onYouTubeIframeAPIReady = res;
    const s = document.createElement("script"); s.src = "https://www.youtube.com/iframe_api"; document.head.appendChild(s);
  });
}
async function play(id, queue, live) {
  P.queue = queue && queue.length ? queue : [DATA.byId[id] || { id, title: "" }];
  P.i = Math.max(0, P.queue.findIndex((v) => v.id === id));
  $("#player").hidden = false;
  document.body.style.overflow = "hidden";
  history.pushState({ player: 1 }, "");
  P.live = !!live;
  clearInterval(P.timer);
  if (P.yt) { P.yt.destroy(); P.yt = null; }
  if (live) {
    // sem id da live: usa o endereço do YouTube que sempre aponta para a transmissão atual do canal
    $("#yt").innerHTML = `<iframe src="https://www.youtube.com/embed/live_stream?channel=${CHANNEL}&autoplay=1&rel=0" allow="autoplay; fullscreen; encrypted-media" allowfullscreen></iframe>`;
    updateBar(); poke(); focusEl($("#p-back"), false);
    return;
  }
  await loadYT();
  const vars = { autoplay: 1, rel: 0, cc_load_policy: 0, iv_load_policy: 3, playsinline: 1, modestbranding: 1, hl: "pt-BR" };
  $("#yt").innerHTML = '<div id="ytp"></div>';
  P.ready = false;
  P.yt = new YT.Player("ytp", {
    width: "100%", height: "100%",
    videoId: id, playerVars: vars,
    events: {
      onReady: (e) => {
        P.ready = true;
        const w = watch()[P.queue[P.i].id]; if (w && w.t > 15 && P.queue[P.i].live !== "live") e.target.seekTo(w.t, true);
        e.target.playVideo();
        try { e.target.unloadModule("captions"); } catch (x) {}
      },
      onStateChange: (e) => { if (e.data === 0) step(1); },
      onError: () => { toast("Este vídeo não pode tocar aqui. Abrindo no YouTube…"); window.open("https://www.youtube.com/watch?v=" + P.queue[P.i].id, "_blank"); },
    },
  });
  updateBar();
  P.timer = setInterval(() => {
    if (!P.ready || P.live) return;
    try { const v = P.queue[P.i]; saveWatch(v, P.yt.getCurrentTime(), P.yt.getDuration()); } catch (x) {}
  }, 5000);
  poke();
  focusEl($("#p-back"), false);
}
function updateBar() {
  const v = P.queue[P.i] || {};
  $("#p-title").textContent = P.live ? "W2TV ao vivo" : v.title || "";
  $("#p-sub").textContent = P.live ? "Sinal ao vivo" : P.queue.length > 1 ? `${P.i + 1} de ${P.queue.length}` : "";
  $("#p-prev").hidden = $("#p-next").hidden = P.live || P.queue.length < 2;
  $("#p-list").hidden = P.live;
  $("#p-list").textContent = myList().some((x) => x.id === v.id) ? "✓ Minha Lista" : "+ Minha Lista";
}
function step(d) {
  const n = P.i + d;
  if (n < 0 || n >= P.queue.length) return;
  P.i = n;
  P.yt.loadVideoById(P.queue[n].id);
  updateBar();
}
function closePlayer(fromPop) {
  if ($("#player").hidden) return false;
  try { const v = P.queue[P.i]; if (!P.live) saveWatch(v, P.yt.getCurrentTime(), P.yt.getDuration()); } catch (x) {}
  clearInterval(P.timer);
  if (P.yt) { P.yt.destroy(); P.yt = null; }
  $("#player").hidden = true;
  document.body.style.overflow = "";
  $("#yt").innerHTML = "";
  if (!fromPop) history.back();
  route();
  return true;
}
function poke() {
  const pl = $("#player");
  pl.classList.remove("idle");
  clearTimeout(P.idle);
  P.idle = setTimeout(() => pl.classList.add("idle"), 3500);
}
$("#player").addEventListener("mousemove", poke);
$("#p-back").onclick = () => closePlayer();
$("#p-prev").onclick = () => step(-1);
$("#p-next").onclick = () => step(1);
$("#p-list").onclick = () => { toggleList(P.queue[P.i]); updateBar(); };
window.addEventListener("popstate", () => { if (!$("#player").hidden) closePlayer(true); });

/* ---------- cliques ---------- */
document.addEventListener("click", (e) => {
  const c = e.target.closest("[data-vid]");
  if (c && !c.closest("#player")) { e.preventDefault(); rememberFocus(c); return play(c.dataset.vid, QUEUES[c.dataset.q]); }
  const l = e.target.closest("[data-live]");
  if (l) { e.preventDefault(); rememberFocus(l); const lv = liveNow(); return lv ? play(lv.id, [lv]) : play("", [], true); }
  const u = e.target.closest("[data-upcoming]");
  if (u) toast("Essa live ainda vai começar. Volte no horário marcado!");
});

/* ---------- navegação pelas setas (estilo TV) ---------- */
function focusables() {
  const root = $("#player").hidden ? document : $("#player");
  return $$("[data-nav]", root).filter((el) => !el.hidden && el.offsetParent !== null);
}
function focusEl(el, quiet) {
  if (!el) return;
  $$(".focus").forEach((x) => x.classList.remove("focus"));
  el.focus({ preventScroll: true });
  if (!quiet || document.body.dataset.kbd) el.classList.add("focus");
  const r = el.getBoundingClientRect();
  if (r.top < 90 || r.bottom > innerHeight - 20) el.scrollIntoView({ block: "center", behavior: "smooth" });
  const sc = el.closest(".scroller");
  if (sc && !sc.parentElement.closest(".toprow")) {
    const a = el.offsetLeft - sc.scrollLeft;
    if (a < 0 || a + el.offsetWidth > sc.clientWidth) sc.scrollTo({ left: el.offsetLeft - 40, behavior: "smooth" });
  }
}
function moveFocus(dir) {
  const cur = document.activeElement && document.activeElement.matches("[data-nav]") ? document.activeElement : null;
  const all = focusables();
  if (!cur) return focusEl(all[0]);
  const a = cur.getBoundingClientRect(), ax = a.left + a.width / 2, ay = a.top + a.height / 2;
  let best = null, bd = Infinity;
  for (const el of all) {
    if (el === cur) continue;
    const b = el.getBoundingClientRect(), bx = b.left + b.width / 2, by = b.top + b.height / 2;
    const dx = bx - ax, dy = by - ay;
    let main, side;
    if (dir === "ArrowRight") { if (b.left < a.right - 4 && dx <= 0) continue; main = dx; side = dy; }
    else if (dir === "ArrowLeft") { if (b.right > a.left + 4 && dx >= 0) continue; main = -dx; side = dy; }
    else if (dir === "ArrowDown") { if (b.top < a.bottom - 4) continue; main = dy; side = dx; }
    else { if (b.bottom > a.top + 4) continue; main = -dy; side = dx; }
    if (main <= 0) continue;
    // na horizontal: mesma fileira primeiro; na vertical: perto do mesmo ponto
    const d = dir === "ArrowRight" || dir === "ArrowLeft" ? main + Math.abs(side) * 4 : main + Math.abs(side) * 0.6;
    if (d < bd) { bd = d; best = el; }
  }
  if (best) focusEl(best);
}
document.addEventListener("keydown", (e) => {
  const k = e.key;
  const typing = document.activeElement && document.activeElement.tagName === "INPUT";
  if (!$("#player").hidden) poke();
  if (["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"].includes(k)) {
    if (typing && (k === "ArrowLeft" || k === "ArrowRight")) return;
    document.body.dataset.kbd = "1";
    e.preventDefault();
    moveFocus(k);
  } else if (k === "Enter" && !typing) {
    const el = document.activeElement;
    if (el && el.matches("[data-nav]")) { e.preventDefault(); el.click(); }
  } else if ((k === "Escape" || k === "Backspace" || k === "BrowserBack") && !typing) {
    e.preventDefault();
    if (closePlayer()) return;
    if (location.hash && location.hash !== "#/") history.back();
  } else if (k === " " && !$("#player").hidden && P.yt && P.ready) {
    e.preventDefault();
    P.yt.getPlayerState() === 1 ? P.yt.pauseVideo() : P.yt.playVideo();
  }
});
document.addEventListener("mousedown", () => { delete document.body.dataset.kbd; $$(".focus").forEach((x) => x.classList.remove("focus")); });

/* lembra onde estava o seletor ao voltar do player/programa */
let lastFocus = null;
function rememberFocus(el) { lastFocus = el.dataset.vid ? `[data-vid="${el.dataset.vid}"][data-q="${el.dataset.q}"]` : el.id ? "#" + el.id : null; }
function restoreFocus() {
  const el = lastFocus && $(lastFocus); lastFocus = null;
  if (el) { focusEl(el, true); return true; }
  return false;
}

/* ---------- rotas ---------- */
function setNav(w) {
  $("#nav-home").classList.toggle("on", w === "home");
  $("#nav-search").classList.toggle("on", w === "search");
}
function route() {
  const h = location.hash || "#/";
  const m = /^#\/programa\/(\d+)/.exec(h);
  window.scrollTo(0, 0);
  if (m) program(+m[1]);
  else if (h.startsWith("#/busca")) search();
  else home();
}
window.addEventListener("hashchange", () => { if ($("#player").hidden) route(); });

/* ---------- extras ---------- */
function toast(t) {
  const el = $("#toast"); el.textContent = t; el.hidden = false;
  clearTimeout(toast.t); toast.t = setTimeout(() => (el.hidden = true), 2600);
}
setInterval(() => ($("#clock").textContent = new Date().toLocaleTimeString("pt-BR", { hour: "2-digit", minute: "2-digit" })), 1000);

// botão "Instalar app" (Edge/Chrome no Windows)
let installEvt = null;
window.addEventListener("beforeinstallprompt", (e) => { e.preventDefault(); installEvt = e; $("#install").hidden = false; });
$("#install").onclick = async () => { if (!installEvt) return; installEvt.prompt(); await installEvt.userChoice; installEvt = null; $("#install").hidden = true; };
if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});

// a cada 5 min confere só os 50 vídeos mais novos (barato na cota) para ver se a live começou
async function refreshRecent() {
  const had = !!liveNow();
  const fresh = await details(await listIds(UPLOADS, 50));
  const ids = new Set(fresh.map((v) => v.id));
  setAll([...fresh, ...DATA.all.filter((v) => !ids.has(v.id))]);
  const c = store.get("cache", null); if (c) store.set("cache", { t: c.t, v: DATA.all });
  if (!had && liveNow()) toast("A W2TV está AO VIVO agora!");
}
setInterval(() => { refreshRecent().catch(() => {}); }, 300000);

if (!KEY) view.innerHTML = '<div class="msg">Chave da API ausente no build.</div>';
else route();
