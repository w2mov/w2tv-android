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

/* Todos os vídeos do canal. Vêm prontos do data.json (montado pelo GitHub a cada 20 min),
   então o site não gasta a cota da API do YouTube. Uma cópia fica no aparelho para abrir na hora. */
const DATA = { all: [], byId: {}, programs: {}, lists: {}, t: 0, cfg: {} };
async function fetchData() {
  const r = await fetch("data.json?t=" + Math.floor(Date.now() / 60000), { cache: "no-store" });
  if (!r.ok) throw new Error("data " + r.status);
  const j = await r.json();
  store.set("data", j);
  return j;
}
function useData(j) { DATA.lists = j.programs || {}; DATA.programs = {}; DATA.t = j.t || 0; DATA.cfg = j.cfg || {}; setAll(j.videos || []); renderSponsor(); }

/* ---------- patrocinador (web/app-config.json → data.json) ---------- */
function sponsorHTML() {
  const sp = DATA.cfg.sponsor;
  if (!sp || !sp.on || !sp.img || !/^https:\/\//.test(sp.img)) return "";
  return `<span>${esc(sp.label || "Oferecimento")}</span><img src="${esc(sp.img)}" alt="${esc(sp.name || "Patrocinador")}">`;
}
function renderSponsor() {
  const h = sponsorHTML();
  // selo "Oferecimento" retirado do site (celular e computador)
  for (const el of [$("#sponsor"), $("#p-sponsor")]) { if (!el) continue; el.innerHTML = ""; el.hidden = true; }
}

/* ---------- destaque rotativo da capa (tela larga) ---------- */
const HERO = { slides: [], i: 0, timer: 0 };
function heroMeta(v) {
  const d = v.dur || 0;
  const dur = d >= 3600 ? `${Math.floor(d / 3600)}h ${Math.floor((d % 3600) / 60)}min` : d ? `${Math.floor(d / 60)} min` : "";
  return [dur, v.pub ? fmtDate(v.pub) : ""].filter(Boolean).join("  •  ");
}
function buildSlides() {
  const out = [], seen = new Set();
  const lv = liveNow();
  if (lv) out.push({ k: 0, v: lv, badge: "● AO VIVO AGORA", meta: "Transmissão ao vivo da W2TV", btn: "ASSISTIR AO VIVO" });
  else {
    const n = tv24Now();
    if (n) out.push({ k: 1, v: n.cur, badge: n.name.toUpperCase() + " • NO AR", btn: "ASSISTIR AGORA",
      meta: `Termina em ${n.remain} min` + (n.list[1] ? "  •  A seguir: " + n.list[1].title : "") });
  }
  out.forEach((x) => seen.add(x.v.id));
  const r = recent()[0];
  if (r && !seen.has(r.id)) { seen.add(r.id); out.push({ k: 2, v: r, badge: "NOVO EPISÓDIO", meta: heroMeta(r), btn: "ASSISTIR" }); }
  for (const p of PROGRAMS) {
    if (out.length >= 5) break;
    const ids = DATA.lists[p.list] || [];
    const v = ids.map((id) => DATA.byId[id]).filter((x) => x && x.live === "none" && x.dur > SHORTS_MAX)
      .sort((a, b) => new Date(b.pub) - new Date(a.pub))[0];
    if (v && !seen.has(v.id)) { seen.add(v.id); out.push({ k: 2, v, badge: p.name.toUpperCase(), meta: heroMeta(v), btn: "ASSISTIR" }); }
  }
  return out;
}
function showHero(i) {
  const s = HERO.slides[i]; if (!s || !$("#hero")) return;
  HERO.i = i;
  const b = $("#fbadge"); b.textContent = s.badge; b.classList.toggle("red", s.k === 0);
  $("#ftitle").textContent = s.v.title || "W2TV";
  $("#fmeta").textContent = s.meta;
  $("#fbtn").textContent = s.btn;
  const img = $("#fimg");
  img.classList.add("fade");
  const src = thumb(s.v.id, true);
  const pre = new Image();
  pre.onload = () => { if (HERO.slides[HERO.i] === s) { img.src = src; img.classList.remove("fade"); } };
  pre.onerror = () => { if (HERO.slides[HERO.i] === s) { img.src = thumb(s.v.id); img.classList.remove("fade"); } };
  pre.src = src;
  $("#fdots").innerHTML = HERO.slides.map((_, k) => `<i class="${k === i ? "on" : ""}"></i>`).join("");
}
function startHero() {
  clearInterval(HERO.timer);
  HERO.slides = buildSlides();
  if (!HERO.slides.length) return;
  showHero(0);
  if (HERO.slides.length > 1) HERO.timer = setInterval(() => {
    if (!$("#hero")) return clearInterval(HERO.timer);
    if (!$("#player").hidden || document.hidden) return;
    showHero((HERO.i + 1) % HERO.slides.length);
  }, 8000);
}
function heroAction() {
  const s = HERO.slides[HERO.i];
  if (!s || s.k === 0) { const lv = liveNow(); return lv ? play(lv.id, [lv]) : playTv24(); }
  if (s.k === 1) return playTv24();
  const q = recent(); play(s.v.id, q.some((x) => x.id === s.v.id) ? q : [s.v]);
}

/* ---------- canal W2TV 24h: os últimos episódios em sequência, pelo relógio (igual ao app da TV) ---------- */
const TV24_EPOCH = 1767236400000; // 01/01/2026 00:00 (Brasília)
function tv24Now(at) {
  const cfg = DATA.cfg.tv24 || {};
  if (cfg.on === false) return null;
  at = at || Date.now();
  // só as lives que já passaram (se ainda não tiver pelo menos 2, usa todos os vídeos)
  const base = recent(), lives = base.filter((v) => v.wl);
  const loop = (cfg.lives !== false && lives.length >= 2 ? lives : base).slice(0, Math.max(2, cfg.max || 60)).reverse();
  if (loop.length < 2) return null;
  const total = loop.reduce((a, v) => a + v.dur, 0);
  if (!total) return null;
  let pos = Math.floor((at - TV24_EPOCH) / 1000) % total; if (pos < 0) pos += total;
  let i = 0; while (pos >= loop[i].dur) { pos -= loop[i].dur; i++; }
  const list = [], times = [];
  let t = at - pos * 1000;
  for (let k = 0; k < Math.min(loop.length, 100); k++) {
    const v = loop[(i + k) % loop.length]; list.push(v);
    times.push(k === 0 ? "Agora" : new Date(t).toLocaleTimeString("pt-BR", { hour: "2-digit", minute: "2-digit" }));
    t += v.dur * 1000;
  }
  return { list, times, offset: pos, name: cfg.name || "W2TV 24h", cur: list[0],
    progress: Math.min(1, pos / list[0].dur), remain: Math.max(1, Math.round((list[0].dur - pos) / 60)) };
}
function playTv24() {
  const n = tv24Now();
  if (!n) return play("", [], true);
  play(n.cur.id, n.list, false, { start: n.offset, tv24: n.name, times: n.times });
}

/* ---------- pular abertura: segundos por programa (web/app-config.json) ---------- */
function introFor(title) {
  const it = DATA.cfg.intro || {};
  const t = String(title || "").toUpperCase();
  for (const [k, s] of Object.entries(it.match || {})) if (k && t.includes(k.toUpperCase())) return +s || 0;
  return +it.default || 0;
}
async function loadChannel(force) {
  if (!force && DATA.all.length) return;
  const c = store.get("data", null);
  if (!force && c && c.videos) {
    useData(c);
    if (Date.now() - (c.t || 0) > 20 * 60000) fetchData().then(useData).catch(() => {}); // atualiza por trás
    return;
  }
  try { useData(await fetchData()); }
  catch (e) {
    if (!KEY) throw e;
    setAll(await details(await listIds(UPLOADS))); // plano B: direto na API (só se houver chave)
  }
}
function setAll(v) {
  DATA.all = v; DATA.byId = {};
  v.forEach((x) => (DATA.byId[x.id] = x));
}
const playable = () => DATA.all.filter((v) => v.live !== "upcoming" && (v.live === "live" || v.dur > SHORTS_MAX));
const recent = () => playable().filter((v) => v.live === "none" && !v.x).sort((a, b) => new Date(b.pub) - new Date(a.pub));
const top10 = () => recent().slice().sort((a, b) => b.views - a.views).slice(0, 10);
// LIVE: resultado da checagem direta no YouTube (undefined = ainda não checou; null = não está ao vivo)
let LIVE;
// live: o que o player do YouTube confirmou; se ele não confirmou, vale o data.json (se for recente)
const dataLive = () => (Date.now() - (DATA.t || 0) < 45 * 60000 ? DATA.all.find((v) => v.live === "live" && !v.x) : null);
const liveNow = () => LIVE || dataLive();
const upcoming = () => DATA.all.filter((v) => v.live === "upcoming").sort((a, b) => new Date(a.start) - new Date(b.start));

async function programVideos(p) {
  if (DATA.programs[p.list]) return DATA.programs[p.list];
  const ids = DATA.lists[p.list] || (KEY ? await listIds(p.list, 300) : []);
  const missing = ids.filter((id) => !DATA.byId[id]);
  if (missing.length && KEY) (await details(missing)).forEach((x) => (DATA.byId[x.id] = x));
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
function toggleList(v, silent) {
  let l = myList();
  const has = l.some((x) => x.id === v.id);
  l = has ? l.filter((x) => x.id !== v.id) : [{ id: v.id, title: v.title, pub: v.pub, dur: v.dur }, ...l];
  store.set("mylist", l);
  if (!silent) toast(has ? "Removido da Minha Lista" : "Adicionado à Minha Lista");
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
    ${queue === "cont" || queue === "mine" ? '<button class="optb" data-opt tabindex="-1" aria-label="Opções" title="Opções"><i></i><i></i><i></i></button>' : ""}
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
  // só o nome da fileira, em cima dos cards (estilo Globoplay)
  return `<section class="row ${cls}">
    <div class="rowhead"><h2>${title}</h2></div>
    <div class="track"><button class="arrow l" tabindex="-1">‹</button>
      <div class="scroller">${inner}</div>
      <button class="arrow r" tabindex="-1">›</button></div>
  </section>`;
}
let QUEUES = {};

/* fileiras de 10 em 10: no fim o botão redondo "Mostrar mais" põe mais 10 */
const PAGE = 10;
const moreBtn = (q, from) => `<button class="more" data-nav data-more="${q}" data-from="${from}" tabindex="0"><i>→</i>Mostrar mais</button>`;
function paged(list, q) { return list.slice(0, PAGE).map((v) => videoCard(v, q)).join("") + (list.length > PAGE ? moreBtn(q, PAGE) : ""); }
document.addEventListener("click", (e) => {
  const b = e.target.closest("[data-more]");
  if (!b) return;
  e.preventDefault();
  const q = b.dataset.more, from = +b.dataset.from, list = QUEUES[q] || [];
  const html = list.slice(from, from + PAGE).map((v) => videoCard(v, q)).join("") + (list.length > from + PAGE ? moreBtn(q, from + PAGE) : "");
  const sc = b.parentElement; b.insertAdjacentHTML("afterend", html); b.remove();
  const first = $$(`[data-q="${q}"]`, sc)[from]; if (first) focusEl(first, !document.body.dataset.kbd);
});

/* ---------- telas ---------- */
function loading() { view.innerHTML = '<div class="loading"><div class="spin"></div></div>'; }

async function home() {
  setNav("home");
  if (!DATA.all.length) loading();
  try { await loadChannel(); } catch (e) {
    view.innerHTML = `<div class="msg">Não foi possível carregar os vídeos (${esc(e.message)}). <button class="btn" data-nav onclick="location.reload()">Tentar de novo</button></div>`;
    return;
  }
  const lv = liveNow(), up = upcoming().slice(0, 4), rec = recent(), top = top10();
  const cont = Object.values(watch()).sort((a, b) => b.ts - a.ts).slice(0, 60).map((w) => DATA.byId[w.id] || { id: w.id, title: w.title, pub: "", dur: w.dur, live: "none" });
  const mine = myList().map((m) => DATA.byId[m.id] || { ...m, live: "none" });
  QUEUES = { rec, top, cont, mine, live: lv ? [lv] : [] };

  const tv = lv ? null : tv24Now();
  let liveInner = `<div class="card live" data-nav data-live tabindex="0"><img src="${lv ? thumb(lv.id, true) : "img/live_card.jpg"}" alt="" onerror="this.onerror=null;this.src='${lv ? thumb(lv.id) : "img/live_card.jpg"}'">
      <div class="tv24" ${tv ? "" : "hidden"}><span class="tvb">${esc((tv && tv.name || "W2TV 24h").toUpperCase())} • AGORA</span>
      <b class="tvt">${tv ? esc(tv.cur.title) : ""}</b><i class="tvp"><i style="width:${tv ? Math.round(tv.progress * 100) : 0}%"></i></i></div>
      ${lv ? '<span class="badge live">AO VIVO AGORA</span>' : ""}<div class="play"></div>
      <div class="ttl">${lv ? esc(lv.title) : "Sinal ao vivo da W2TV"}</div></div>`;
  let upInner = "";
  up.forEach((v) => (upInner += `<div class="card" data-nav tabindex="0" data-upcoming="${v.id}"><img loading="lazy" src="${thumb(v.id)}" alt="">
      <span class="badge">EM BREVE • ${new Date(v.start).toLocaleString("pt-BR", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" })}</span>
      <div class="ttl">${esc(v.title)}</div></div>`));

  const wide = false; // capa fixa (o destaque rotativo foi retirado)
  view.innerHTML = (wide ? `
    <div class="hero feat" id="hero"><img class="fimg" id="fimg" alt=""><div class="fcol">
      <span class="fbadge" id="fbadge"></span><h2 id="ftitle">W2TV</h2><div class="fmeta" id="fmeta"></div>
      <button class="livebtn" data-nav data-hero id="livebtn"><i class="ico pi" style="--ico:url(img/ic_play.png)"></i><span id="fbtn">ASSISTIR</span></button>
      <div class="fdots" id="fdots"></div></div></div>
    <div class="rows">` : `
    ${heroHTML()}
    <div class="rows hxrows">`) + `
      ${up.length ? row("live", "Em breve", "As próximas lives da W2TV", upInner) : ""}
      ${row("programs", "Programas", "Nossos programas, podcasts e entrevistas exclusivas",
        PROGRAMS.filter((p) => p.list).map((p, i) => `<a class="card prog" data-nav href="#/programa/${i}" tabindex="0"><picture><source media="(max-width:800px) and (orientation:portrait)" srcset="${p.img.replace("prog_", "poster_")}"><img src="${p.img}" alt="${esc(p.name)}"></picture></a>`).join(""))}
      ${cont.length ? row("play", "Continuar assistindo", "Retome de onde você parou", paged(cont, "cont")) : ""}
      ${row("clapper", "Novos episódios", "Assista aos conteúdos mais recentes da W2TV", paged(rec, "rec"))}
      ${row("play", "Top 10 • Mais Vistos", "Os vídeos mais assistidos do canal W2TV", top.map(topCard).join(""), "toprow")}
      ${mine.length ? row("play", "Minha Lista", "Os vídeos que você salvou", paged(mine, "mine")) : ""}
    </div>`;
  wireRows();
  fillHero();
  if (wide) startHero();
  // no celular (toque) não deixa o botão já selecionado com contorno
  restoreFocus() || (matchMedia("(hover: hover)").matches && focusEl($("#livebtn"), true));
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
        <div class="chips"><span class="chip">Programa</span><span class="chip">${list.length} ${list.length === 1 ? "vídeo" : "vídeos"}</span>${years ? `<span class="chip">${years}</span>` : ""}${latest ? `<span class="chip">Último: ${fmtDate(latest.pub)}</span>` : ""}</div>
        <p class="desc" id="pdesc">${esc(p.desc)}</p>
        <div class="btns"><button class="btn" data-nav id="pplay"><i class="ico pi" style="--ico:url(img/ic_play.png)"></i>${cont ? "Continuar assistindo" : "Assistir o mais recente"}</button>
        <button class="btn ghost" data-nav id="psort">Ordem: ${desc ? "mais recentes" : "mais antigos"}</button>
        <button class="btn ghost" data-nav id="pshare">Compartilhar</button></div></div></div>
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
  $("#pshare").onclick = () => share(p.name + " | W2TV", SITE + "#/programa/" + i);
  focusEl($("#pplay"), true);
}

function myListPage() {
  setNav("list");
  const mine = myList().map((m) => DATA.byId[m.id] || { ...m, live: "none" });
  const cont = Object.values(watch()).sort((a, b) => b.ts - a.ts).map((w) => DATA.byId[w.id] || { id: w.id, title: w.title, pub: "", dur: w.dur, live: "none" });
  QUEUES = { mine, cont };
  const grid = (list, q) => list.map((v) => `<div class="gcard" data-nav tabindex="0" data-vid="${v.id}" data-q="${q}">${videoCard(v, q).replace('data-nav', "").replace('tabindex="0"', "")}
      <h3>${esc(v.title)}</h3><small>${v.pub ? fmtDate(v.pub) : ""}</small></div>`).join("");
  view.innerHTML = `<div class="search"><h2 class="ptitle2">Minha Lista</h2></div>
    ${mine.length ? `<div class="grid">${grid(mine, "mine")}</div>` : '<div class="msg">Você ainda não salvou vídeos. No player, toque em <b>+ Minha Lista</b>.</div>'}
    ${cont.length ? `<div class="search"><h2 class="ptitle2">Continuar assistindo</h2></div><div class="grid">${grid(cont, "cont")}</div>` : ""}`;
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
    if (!sc) return;
    // sem setas quando a fileira inteira já cabe na tela (ex.: Ao Vivo com um card só)
    const fit = () => t.classList.toggle("noscroll", sc.scrollWidth <= sc.clientWidth + 4);
    fit(); setTimeout(fit, 800); addEventListener("resize", fit);
    $(".arrow.l", t).onclick = () => sc.scrollBy({ left: -sc.clientWidth * 0.8, behavior: "smooth" });
    $(".arrow.r", t).onclick = () => sc.scrollBy({ left: sc.clientWidth * 0.8, behavior: "smooth" });
  });
}

/* o player fica em player.js */

/* ---------- cliques ---------- */
document.addEventListener("click", (e) => {
  const c = e.target.closest("[data-vid]");
  if (c && !c.closest("#player")) { e.preventDefault(); rememberFocus(c); return play(c.dataset.vid, QUEUES[c.dataset.q]); }
  const l = e.target.closest("[data-live]");
  const hb = e.target.closest("[data-hero]");
  if (hb) { e.preventDefault(); rememberFocus(hb); return heroAction(); }
  if (l) { e.preventDefault(); rememberFocus(l); const lv = liveNow(); return lv ? play(lv.id, [lv]) : tv24Now() ? playTv24() : play("", [], true); }
  const u = e.target.closest("[data-upcoming]");
  if (u) toast("Essa live ainda vai começar. Volte no horário marcado!");
});


/* ---------- painel de opções (segurar Enter/OK, botão ⋯, clique direito ou toque longo) ---------- */
let OPTS = null;
const HOLD = { t: null, done: false };
document.addEventListener("keyup", (e) => {
  if (e.key !== "Enter") return;
  if (HOLD.t) { clearTimeout(HOLD.t); HOLD.t = null; const el = document.activeElement; if (el && el.matches("[data-vid]")) el.click(); }
  HOLD.done = false;
});
function progOfVideo(id) {
  return PROGRAMS.findIndex((p) => p.list && ((DATA.lists[p.list] || []).includes(id) || (DATA.programs[p.list] || []).some((v) => v.id === id)));
}
function closeOpts(back = true) {
  if (!OPTS) return;
  const { el, ret } = OPTS; OPTS = null;
  el.classList.remove("on"); setTimeout(() => (el.hidden = true), 200);
  if (back && ret && document.body.contains(ret)) focusEl(ret, !document.body.dataset.kbd);
}
function openOpts(card) {
  const id = card.dataset.vid, q = card.dataset.q;
  const fromCont = q === "cont";
  const v = DATA.byId[id] || (QUEUES[q] || []).find((x) => x.id === id) || { id, title: "" };
  const w = watch()[id];
  const resume = w && w.t > 5;
  const pi = progOfVideo(id);
  const prog = pi >= 0 ? PROGRAMS[pi] : null;
  let box = $("#opts");
  if (!box) { box = document.createElement("div"); box.id = "opts"; box.hidden = true; document.body.appendChild(box); }
  const left = w && w.dur ? Math.max(1, Math.ceil((w.dur - w.t) / 60)) : 0;
  const leftTxt = left >= 60 ? `Restam ${Math.floor(left / 60)}h${String(left % 60).padStart(2, "0")}` : `Restam ${left}min`;
  const info = [];
  if (v.pub) info.push(`${v.live === "was" || v.wasLive ? "Transmitido ao vivo" : "Publicado"} em ${fmtDate(v.pub)}.`);
  if (v.dur) info.push(`Duração: ${fmtDur(v.dur)}.`);
  const inList = myList().some((x) => x.id === id);
  const btn = (act, ico, label, primary) => `<button class="obtn${primary ? " pri" : ""}" data-nav data-oact="${act}"><span class="oi">${ico}</span>${label}</button>`;
  const IC = {
    play: '<svg viewBox="0 0 24 24"><path d="M7 4.5v15l12-7.5z" fill="currentColor"/></svg>',
    back: '<svg viewBox="0 0 24 24"><path d="M11 6v12L2.5 12zM21 6v12l-8.5-6z" fill="currentColor"/></svg>',
    info: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9.2" fill="none" stroke="currentColor" stroke-width="2.2"/><path d="M12 10.5v6.5M12 7v.5" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/></svg>',
    plus: '<svg viewBox="0 0 24 24"><path d="M12 5v14M5 12h14" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/></svg>',
    trash: '<svg viewBox="0 0 24 24"><path d="M4 7h16M9.5 7V4.5h5V7M6.5 7l1 13h9l1-13M10 11v6M14 11v6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
  };
  box.innerHTML = `<div class="oback" data-oclose></div><aside class="opanel" role="dialog" aria-label="Opções do vídeo">
    <button class="oclose" data-nav data-oclose aria-label="Fechar">✕</button>
    <h3>${esc(v.title || (w && w.title) || "")}</h3>
    ${prog ? `<div class="osub">${esc(prog.name)}</div>` : ""}
    ${w && w.dur ? `<div class="oprog"><i><b style="width:${Math.max(2, Math.min(100, (w.t / w.dur) * 100))}%"></b></i><span>${leftTxt}</span></div>` : ""}
    ${info.length ? `<p class="oinfo">${info.join(" ")}</p>` : ""}
    <div class="obtns">
      ${btn("play", IC.play, resume ? "Continuar assistindo" : "Assistir", true)}
      ${resume ? btn("restart", IC.back, "Voltar ao início do vídeo") : ""}
      ${prog ? btn("prog", IC.info, "Episódios e informações") : ""}
      ${fromCont ? btn("list", inList ? IC.trash : IC.plus, inList ? "Remover da Minha Lista" : "Adicionar à Minha Lista") : ""}
      ${fromCont ? btn("unwatch", IC.trash, "Remover da fila") : btn("unlist", IC.trash, "Remover da Minha Lista")}
    </div></aside>`;
  OPTS = { el: box, ret: card };
  box.hidden = false; requestAnimationFrame(() => box.classList.add("on"));
  const rerender = () => { const y = scrollY; route(); setTimeout(() => scrollTo(0, y), 50); };
  box.onclick = (e) => {
    if (e.target.closest("[data-oclose]")) return closeOpts();
    const b = e.target.closest("[data-oact]"); if (!b) return;
    const a = b.dataset.oact;
    if (a === "play") { closeOpts(false); rememberFocus(card); play(id, QUEUES[q]); }
    else if (a === "restart") { const ww = watch(); if (ww[id]) { ww[id].t = 0; store.set("watch", ww); } closeOpts(false); rememberFocus(card); play(id, QUEUES[q]); }
    else if (a === "prog") { closeOpts(false); location.hash = "#/programa/" + PROGRAMS.indexOf(prog); }
    else if (a === "list") { toggleList(v); closeOpts(false); rerender(); }
    else if (a === "unwatch") { const ww = watch(); delete ww[id]; store.set("watch", ww); toast("Removido de Continuar assistindo"); closeOpts(false); rerender(); }
    else if (a === "unlist") { toggleList(v); closeOpts(false); rerender(); }
  };
  focusEl($(".obtn", box), !document.body.dataset.kbd);
}
// botão ⋯ do card e clique direito
document.addEventListener("click", (e) => {
  const o = e.target.closest("[data-opt]");
  if (!o) return;
  e.preventDefault(); e.stopImmediatePropagation();
  openOpts(o.closest("[data-vid]"));
}, true);
document.addEventListener("contextmenu", (e) => {
  const c = e.target.closest('[data-q="cont"],[data-q="mine"]');
  if (!c || c.closest("#player")) return;
  e.preventDefault(); openOpts(c);
});
// toque longo no celular
(() => {
  let t = null, sx = 0, sy = 0, fired = 0;
  document.addEventListener("touchstart", (e) => {
    const c = e.target.closest('[data-q="cont"],[data-q="mine"]');
    if (!c || e.target.closest("[data-opt]")) return;
    sx = e.touches[0].clientX; sy = e.touches[0].clientY;
    t = setTimeout(() => { t = null; fired = Date.now(); if (navigator.vibrate) navigator.vibrate(15); openOpts(c); }, 550);
  }, { passive: true });
  document.addEventListener("touchmove", (e) => { if (t && Math.hypot(e.touches[0].clientX - sx, e.touches[0].clientY - sy) > 10) { clearTimeout(t); t = null; } }, { passive: true });
  document.addEventListener("touchend", () => { if (t) { clearTimeout(t); t = null; } }, { passive: true });
  document.addEventListener("click", (e) => { if (fired && Date.now() - fired < 700) { e.preventDefault(); e.stopImmediatePropagation(); fired = 0; } }, true);
})();
// Esc / voltar fecha o painel
document.addEventListener("keydown", (e) => {
  if (!OPTS) return;
  if (e.key === "Escape" || e.key === "Backspace" || e.key === "BrowserBack") {
    e.preventDefault(); e.stopImmediatePropagation(); closeOpts();
  }
}, true);
window.addEventListener("hashchange", () => closeOpts(false));

/* ---------- navegação pelas setas (estilo TV) ---------- */
function focusables() {
  const root = OPTS ? $("#opts") : !$("#drawer").hidden ? $("#drawer") : $("#player").hidden ? document : $("#player");
  return $$("[data-nav]", root).filter((el) => !el.hidden && el.offsetParent !== null);
}
function focusEl(el, quiet) {
  if (!el) return;
  $$(".focus").forEach((x) => x.classList.remove("focus"));
  el.focus({ preventScroll: true });
  if (!quiet || document.body.dataset.kbd) el.classList.add("focus");
  if (el.closest("#player")) return;
  const r = el.getBoundingClientRect();
  if (r.top < 90 || r.bottom > innerHeight - 20) el.scrollIntoView({ block: "center", behavior: "smooth" });
  const sc = el.closest(".scroller");
  if (sc && !el.closest("#player")) {
    // estilo Globoplay: o selecionado fica no começo da fileira; no fim a fileira trava (scrollTo já para no máximo)
    const pad = parseFloat(getComputedStyle(sc).paddingLeft) || 0;
    sc.scrollTo({ left: Math.max(0, el.offsetLeft - pad), behavior: "smooth" });
  }
}
function moveFocus(dir) {
  const cur = document.activeElement && document.activeElement.matches("[data-nav]") ? document.activeElement : null;
  const all = focusables();
  if (!cur) return focusEl(all[0]);
  const a = cur.getBoundingClientRect(), ax = a.left + a.width / 2, ay = a.top + a.height / 2;
  let best = null, bd = Infinity;
  const sideEl = $("#side"), inSide = sideEl && sideEl.contains(cur);
  for (const el of all) {
    if (el === cur) continue;
    if ((dir === "ArrowUp" || dir === "ArrowDown") && sideEl && !inSide && sideEl.contains(el)) continue;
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
  if (!$("#player").hidden) { playerKey(e); return; }
  const k = e.key;
  const typing = document.activeElement && document.activeElement.tagName === "INPUT";
  if (["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"].includes(k)) {
    if (typing && (k === "ArrowLeft" || k === "ArrowRight")) return;
    document.body.dataset.kbd = "1";
    e.preventDefault();
    moveFocus(k);
  } else if (k === "Enter" && !typing) {
    const el = document.activeElement;
    // segurar Enter/OK num vídeo de "Continuar assistindo" ou "Minha Lista" abre as opções
    if (el && !OPTS && el.matches('[data-q="cont"],[data-q="mine"]')) {
      e.preventDefault();
      if (!e.repeat && !HOLD.t) HOLD.t = setTimeout(() => { HOLD.t = null; HOLD.done = true; openOpts(el); }, 600);
      return;
    }
    if (el && el.matches("[data-nav]")) { e.preventDefault(); el.click(); }
  } else if ((k === "Escape" || k === "Backspace" || k === "BrowserBack") && !typing) {
    e.preventDefault();
    if (location.hash && location.hash !== "#/") history.back();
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

/* ---------- compartilhar ---------- */
const SITE = location.origin + location.pathname.replace(/index\.html$/, "");
async function share(title, url) {
  try {
    if (navigator.share) { await navigator.share({ title, text: title + " — assista na W2TV", url }); return; }
  } catch (e) { if (e && e.name === "AbortError") return; }
  try { await navigator.clipboard.writeText(url); toast("Link copiado! É só colar no WhatsApp."); }
  catch (e) { prompt("Copie o link:", url); }
}
const videoLink = (id) => SITE + "#/v/" + id;

/* ---------- rotas ---------- */
/* ---------- menu lateral ---------- */
const DW_ICONS = ["<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><rect x=\"9\" y=\"3\" width=\"6\" height=\"11\" rx=\"3\"/><path d=\"M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21\"/></svg>", "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><rect x=\"3\" y=\"4\" width=\"18\" height=\"13\" rx=\"2\"/><path d=\"M8 21h8M10.5 8.5v5l4-2.5z\"/></svg>", "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><circle cx=\"10.5\" cy=\"10.5\" r=\"6.5\"/><path d=\"m15.5 15.5 5 5M7.8 10.6l1.9 1.9 3.4-3.6\"/></svg>", "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M3.5 5h11v8h-6l-3.5 3v-3H3.5zM14.5 9h6v8h-1.5v3l-3.5-3h-5v-4\"/></svg>"];
function openDrawer(on) {
  const d = $("#drawer");
  if (on) {
    $("#dwprogs").innerHTML = PROGRAMS.map((p, i) => `<a class="dwi sub" data-nav data-dw href="#/programa/${i}">${DW_ICONS[i] || ""}<span>${esc(p.name)}</span></a>`).join("");
    d.hidden = false; requestAnimationFrame(() => d.classList.add("on"));
    focusEl($(".dw .dwi"), true);
  } else {
    d.classList.remove("on"); setTimeout(() => { d.hidden = true; }, 220);
    focusEl($("#hamb"), true);
  }
  $("#hamb").setAttribute("aria-expanded", on);
}
$("#hamb").onclick = () => openDrawer(true);
$("#dwx").onclick = () => openDrawer(false);
$("#dwback").onclick = () => openDrawer(false);
document.addEventListener("click", (e) => { if (e.target.closest("[data-dw]")) openDrawer(false); });
document.addEventListener("keydown", (e) => { if ((e.key === "Escape" || e.key === "Backspace") && !$("#drawer").hidden) { e.preventDefault(); e.stopPropagation(); openDrawer(false); } }, true);

// vindo do conteúdo, o seletor entra no menu sempre pelo "Início"
document.addEventListener("focusin", (e) => {
  const side = $("#side"); if (!side || !side.contains(e.target)) return;
  if (e.relatedTarget && side.contains(e.relatedTarget)) return;
  const home = $("#si-home"); if (e.target !== home && document.body.dataset.kbd) focusEl(home);
});
$("#si-progs") && ($("#si-progs").onclick = (e) => {
  e.preventDefault();
  const go = () => { const c = $(".card.prog"); if (c) focusEl(c); };
  if (location.hash && location.hash !== "#/") { location.hash = "#/"; setTimeout(go, 600); } else go();
});
function setNav(w) {
  ["home", "search", "list"].forEach((k) => { const s = $("#si-" + k); if (s) s.classList.toggle("on", w === k); });
  ["home", "search", "list"].forEach((k) => { const t = $("#tab-" + k); if (t) t.classList.toggle("on", w === k); });
  $("#nav-home").classList.toggle("on", w === "home");
  $("#nav-search").classList.toggle("on", w === "search");
}
function route() {
  const h = location.hash || "#/";
  const m = /^#\/programa\/(\d+)/.exec(h);
  const v = /^#\/v\/([A-Za-z0-9_-]{11})/.exec(h);
  window.scrollTo(0, 0);
  if (v) {
    // link direto de um vídeo: abre a capa por trás e já toca o vídeo
    history.replaceState(null, "", "#/");
    home().then(() => { const x = DATA.byId[v[1]]; play(v[1], x ? [x] : [{ id: v[1], title: "" }]); });
    return;
  }
  if (h.startsWith("#/lista")) { myListPage(); return; }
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

// No Android (TV ou celular) o botão leva para o APK do app da TV, em vez de instalar a versão web.
const APK_URL = "https://github.com/w2mov/w2tv-android/releases/download/beta-latest/W2TV-beta.apk";
const UA = navigator.userAgent || "";
const IS_TV = /Android.*(TV|AFT|BRAVIA|SMART-TV|SmartTV|GoogleTV|Chromecast|MiBOX|Tizen|Web0S)|(\bTV\b.*Android)/i.test(UA) ||
  (/Android/i.test(UA) && matchMedia("(pointer: none)").matches);
const IS_ANDROID = /Android/i.test(UA);
if (IS_ANDROID) {
  const b = $("#install");
  b.hidden = false;
  b.textContent = IS_TV ? "Instalar app da TV" : "Baixar app Android";
  b.onclick = () => { location.href = APK_URL; toast("Baixando o W2TV… depois abra o arquivo para instalar."); };
}

// botão "Instalar app" (Edge/Chrome no Windows)
let installEvt = null;
window.addEventListener("beforeinstallprompt", (e) => { e.preventDefault(); if (IS_ANDROID) return; installEvt = e; $("#install").hidden = false; });
if (!IS_ANDROID) $("#install").onclick = async () => { if (!installEvt) return; installEvt.prompt(); await installEvt.userChoice; installEvt = null; $("#install").hidden = true; };
if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});

/* Live na hora: abre (escondido e sem som) o player "ao vivo do canal" do YouTube e vê se tem
   transmissão agora. Não gasta a cota da API. Roda ao abrir o site e a cada 2 minutos. */
function checkLiveNow() {
  return loadYT().then(() => new Promise((res) => {
    const box = document.createElement("div");
    box.style.cssText = "position:fixed;left:-10000px;top:0;width:320px;height:180px;opacity:0;pointer-events:none";
    const ifr = document.createElement("iframe");
    ifr.src = `https://www.youtube.com/embed/live_stream?channel=${CHANNEL}&enablejsapi=1&mute=1&autoplay=0&origin=${encodeURIComponent(location.origin)}`;
    ifr.allow = "autoplay; encrypted-media";
    box.appendChild(ifr); document.body.appendChild(box);
    let done = false, pl = null;
    const fin = (v) => { if (done) return; done = true; try { pl && pl.destroy(); } catch (e) {} box.remove(); res(v); };
    // lê os dados do vídeo; se o ID ainda não veio, dá play (sem som e escondido) para o YouTube carregar a live
    const judge = (final) => {
      let d = {}; try { d = pl.getVideoData() || {}; } catch (e) {}
      const id = d.video_id;
      if (!id) { if (final) fin(null); return false; }
      const known = DATA.byId[id];
      // só aceita vídeo que já conhecemos do canal ou live confirmada de autor do canal W2
      // (antes um vídeo desconhecido, como uma recomendação de outro canal, contava como live)
      const ours = !!known || /w2/i.test(d.author || "");
      const isLive = ours && (d.isLive === true || (known && known.live === "live"));
      fin(isLive ? { id, title: d.title || (known && known.title) || "W2TV ao vivo", live: "live", pub: "", dur: 0 } : null);
      return true;
    };
    try {
      pl = new YT.Player(ifr, { events: {
        onReady: () => {
          if (judge(false)) return;
          try { pl.mute(); pl.playVideo(); } catch (e) {}
          setTimeout(() => judge(true), 8000);
        },
        onStateChange: (ev) => { if (ev.data === 1 || ev.data === 3) { try { pl.pauseVideo(); } catch (e) {} judge(false); } },
        onError: () => fin(null),
      } });
    } catch (e) { fin(undefined); }
    setTimeout(() => fin(undefined), 15000); // sem resposta: mantém o que o data.json diz
  }));
}
async function refreshLive() {
  const had = !!liveNow();
  const r = await checkLiveNow();
  if (r === undefined) return;
  LIVE = r;
  if (r && !DATA.byId[r.id]) DATA.byId[r.id] = r;
  updateLiveUI();
  if (!had && r) toast("A W2TV está AO VIVO agora!");
}
/* ---------- capa: card grande com o que está passando agora (live ou W2TV 24h) ---------- */
function heroHTML() {
  return `<section class="hc" id="hx"><div class="hcwrap">
    <div class="hcpeek l" id="hcpeekl" hidden></div>
    <div class="hcc" data-nav tabindex="0" id="livebtn" role="button" aria-label="Destaque">
      <div class="hcimg" id="hcimg"></div><div class="hcshade"></div>
      <div class="hct" id="hct">
        <div class="hctags"><span class="hctag red" id="hctag">W2TV</span><span class="hctag blue" id="hcprog" hidden></span><span class="hctag" id="hchour" hidden></span></div>
        <h1 id="hctitle">Carregando…</h1>
        <div class="hcsub" id="hcsub"></div>
        <div class="hcbar" id="hcbarw" hidden><i id="hcbar"></i></div>
        <div class="hchint" id="hchint"></div>
      </div>
      <div class="hcdots" id="hcdots"></div>
      <button class="hcarr l" id="hcprev" tabindex="-1" aria-label="Anterior">‹</button><button class="hcarr r" id="hcnext" tabindex="-1" aria-label="Próximo">›</button>
    </div>
    <div class="hcpeek" id="hcpeek" hidden></div>
  </div></section>`;
}
// "GERALDO RODRIGUES - W2CAST" → título "GERALDO RODRIGUES", programa "W2CAST"
function progOf(v) {
  for (let i = 0; i < PROGRAMS.length; i++) { const ids = DATA.lists[PROGRAMS[i].list] || []; if (ids.includes(v.id)) return i; }
  return -1;
}
function splitTitle(v) {
  const t = (v.title || "").trim(), k = Math.max(t.lastIndexOf(" - "), t.lastIndexOf(" | "));
  const pi = progOf(v);
  if (k > 3) return { t: t.slice(0, k), p: pi >= 0 ? PROGRAMS[pi].name : t.slice(k + 3), pi };
  return { t, p: pi >= 0 ? PROGRAMS[pi].name : "W2TV", pi };
}
const hhmm = (ms) => new Date(ms).toLocaleTimeString("pt-BR", { hour: "2-digit", minute: "2-digit" });
/* ---------- destaque estilo Globoplay: slides (programação ao vivo, live agendada, última live) ---------- */
let HX = null, HC = { slides: [], i: 0, timer: 0 };
function buildHeroSlides() {
  const out = [], lv = liveNow();
  if (lv) {
    const s = splitTitle(lv);
    out.push({ k: 0, v: lv, tag: "● Ao vivo agora", red: true, prog: s.p, hour: "", title: s.t, sub: "Transmissão ao vivo no canal da W2TV", pct: -1 });
  } else {
    const n = tv24Now();
    if (n) {
      const s = splitTitle(n.cur), start = Date.now() - n.offset * 1000, end = start + n.cur.dur * 1000, nx = n.list[1];
      out.push({ k: 0, v: n.cur, tag: "● Agora no " + n.name, red: true, prog: s.p, hour: hhmm(start) + " – " + hhmm(end), title: s.t,
        sub: nx ? `A seguir, às ${hhmm(end)}: ${splitTitle(nx).t}` : "Programação ao vivo da W2TV", pct: n.progress });
    }
  }
  const now = Date.now();
  const soon = !lv && upcoming().find((v) => { const st = new Date(v.start).getTime(); return st > now - 600000 && st - now < 2 * 3600000; });
  if (soon) {
    const s = splitTitle(soon), st = new Date(soon.start).getTime(), m = Math.max(0, Math.round((st - now) / 60000));
    out.push({ k: 1, v: soon, tag: "Live agendada", red: true, prog: s.p, hour: "Hoje às " + hhmm(st), title: s.t,
      sub: (m <= 0 ? "Começa agora" : m >= 60 ? `Começa em ${Math.floor(m / 60)}h ${m % 60}min` : `Começa em ${m} min`) + " • ao vivo no canal da W2TV", pct: -1 });
  }
  const ok = recent();
  // só transmissões ao vivo: as 3 últimas lives gravadas
  const lives = ok.filter((v) => v.wl && (!lv || v.id !== lv.id)).slice(0, 3);
  lives.forEach((v, n) => {
    const s = splitTitle(v);
    out.push({ k: n === 0 ? 2 : 3, v, tag: "Última live", red: false, prog: s.p, hour: fmtDate(v.pub), title: s.t,
      sub: ["Gravado ao vivo", v.dur ? fmtDur(v.dur) : ""].filter(Boolean).join(" • "), pct: -1 });
  });
  // ordem estilo Globoplay: última live à esquerda, AO VIVO no meio, agendada e lives anteriores à direita
  const by = (k) => out.filter((x) => x.k === k);
  return [...by(2), ...by(0), ...by(1), ...by(3)];
}
function fillHero() {
  if (!$("#hx")) return;
  const list = buildHeroSlides(), same = list.map((x) => x.k).join() === HC.slides.map((x) => x.k).join();
  HC.slides = list;
  const mid = Math.max(0, list.findIndex((x) => x.k === 0));
  showHeroSlide(same ? Math.min(HC.i, list.length - 1) : mid, false);
  clearInterval(HC.timer);
  HC.timer = setInterval(() => {
    const c = $(".hcc");
    if (!c || !document.contains(c)) return clearInterval(HC.timer);
    if (HC.slides.length > 1 && !c.matches(":hover") && document.activeElement !== c && $("#player").hidden) showHeroSlide((HC.i + 1) % HC.slides.length, true);
  }, 9000);
}
function showHeroSlide(i, anim) {
  const s = HC.slides[i];
  if (!s || !$("#hct")) return;
  HC.i = i; HX = s.v;
  const apply = () => {
    // etiquetas só no destaque ao vivo / W2TV 24h ("Agora no…" e horário); nos outros, só o nome
    const isLive = s.k === 0;
    const tg = $("#hctag"); tg.textContent = s.tag; tg.className = "hctag" + (s.red ? " red" : ""); tg.hidden = !isLive;
    $("#hcprog").textContent = s.prog; $("#hcprog").hidden = true;
    $("#hchour").textContent = s.hour; $("#hchour").hidden = !isLive || !s.hour;
    $(".hctags").hidden = !isLive;
    $("#hctitle").textContent = s.title;
    $("#hcsub").textContent = s.sub; $("#hcsub").hidden = !s.sub;
    $("#hcbarw").hidden = !isLive || s.pct < 0; if (s.pct >= 0) $("#hcbar").style.width = Math.round(s.pct * 100) + "%";
    $("#hchint").textContent = (s.k === 1 ? "OK • Ver quando começa" : s.k === 0 ? "OK • Assistir agora" : "OK • Assistir") + (HC.slides.length > 1 ? "   ◀ ▶ trocar" : "");
    const img = $("#hcimg");
    if (img.dataset.id !== s.v.id) {
      img.dataset.id = s.v.id;
      const want = thumb(s.v.id, true), im = new Image();
      im.onload = () => { if (img.dataset.id === s.v.id) img.style.backgroundImage = `url(${im.naturalWidth > 200 ? want : thumb(s.v.id)})`; };
      im.onerror = () => { if (img.dataset.id === s.v.id) img.style.backgroundImage = `url(${thumb(s.v.id)})`; };
      im.src = want;
    }
    const nx = HC.slides.length > 1 ? HC.slides[(i + 1) % HC.slides.length] : null;
    $("#hcpeek").hidden = !nx; if (nx) $("#hcpeek").style.backgroundImage = `url(${thumb(nx.v.id)})`;
    const pv = HC.slides.length > 1 ? HC.slides[(i - 1 + HC.slides.length) % HC.slides.length] : null;
    $("#hcpeekl").hidden = !pv; if (pv) $("#hcpeekl").style.backgroundImage = `url(${thumb(pv.v.id)})`;
    $("#hcdots").innerHTML = HC.slides.length > 1 ? HC.slides.map((_, k) => `<i class="${k === i ? "on" : ""}"></i>`).join("") : "";
  };
  if (!anim) return apply();
  const tx = $("#hct"); tx.classList.add("out");
  setTimeout(() => { apply(); tx.classList.remove("out"); }, 160);
}
function heroGo(d) { if (HC.slides.length > 1) showHeroSlide((HC.i + d + HC.slides.length) % HC.slides.length, true); }
function heroAction() {
  const s = HC.slides[HC.i];
  if (!s) return liveNow() ? play(liveNow().id, [liveNow()]) : tv24Now() ? playTv24() : play("", [], true);
  if (s.k === 0) { const lv = liveNow(); return lv ? play(lv.id, [lv]) : tv24Now() ? playTv24() : play("", [], true); }
  if (s.k === 1) return toast("A live começa " + s.hour.toLowerCase() + ". Volte no horário!");
  play(s.v.id, [s.v]);
}
document.addEventListener("click", (e) => {
  if (e.target.closest("#hcprev")) { e.preventDefault(); e.stopPropagation(); return heroGo(-1); }
  if (e.target.closest("#hcnext")) { e.preventDefault(); e.stopPropagation(); return heroGo(1); }
  if (e.target.closest(".hcc")) { e.preventDefault(); rememberFocus($(".hcc")); return heroAction(); }
  if (e.target.closest("#hcpeek")) { e.preventDefault(); return heroGo(1); }
  if (e.target.closest("#hcpeekl")) { e.preventDefault(); return heroGo(-1); }
}, true);
// setas no destaque: ▶ troca; ◀ volta (no 1º slide vai para o menu)
document.addEventListener("keydown", (e) => {
  if (!$("#player").hidden || document.activeElement !== $(".hcc")) return;
  if (e.key === "ArrowRight" && HC.slides.length > 1) { e.preventDefault(); e.stopPropagation(); heroGo(1); }
  else if (e.key === "ArrowLeft" && HC.i > 0) { e.preventDefault(); e.stopPropagation(); heroGo(-1); }
}, true);
// celular: arrastar para o lado troca o slide
(() => {
  let x0 = null;
  document.addEventListener("touchstart", (e) => { x0 = e.target.closest(".hcc") ? e.touches[0].clientX : null; }, { passive: true });
  document.addEventListener("touchend", (e) => {
    if (x0 === null) return; const dx = e.changedTouches[0].clientX - x0; x0 = null;
    if (Math.abs(dx) > 45) { heroGo(dx < 0 ? 1 : -1); HC.swiped = Date.now(); }
  }, { passive: true });
  document.addEventListener("click", (e) => { if (HC.swiped && Date.now() - HC.swiped < 400 && e.target.closest(".hcc")) { e.preventDefault(); e.stopImmediatePropagation(); } }, true);
})();

// botão da capa: "AO VIVO AGORA" na live; fora dela, o nome do canal 24h
function liveBtnLabel() {
  if (liveNow()) return "AO VIVO AGORA";
  return tv24Now() ? "ASSISTIR " + ((DATA.cfg.tv24 || {}).name || "W2TV 24h").toUpperCase() : "ASSISTIR AO VIVO";
}
function updateLiveUI() {
  const lv = liveNow();
  fillHero();
  const tag = $(".hero .tag");
  if (tag) tag.textContent = lv ? "Ao vivo agora: " + lv.title : "Sinal ao vivo da W2TV";
  const card = $(".card.live[data-live]");
  if (card) {
    const b = $(".badge.live", card);
    if (lv && !b) card.insertAdjacentHTML("afterbegin", '<span class="badge live">AO VIVO AGORA</span>');
    if (!lv && b) b.remove();
    const t = $(".ttl", card); if (t) t.textContent = lv ? lv.title : "Sinal ao vivo da W2TV";
    const img = $("img", card);
    if (img) {
      const want = lv ? thumb(lv.id, true) : "img/live_card.jpg";
      if (img.dataset.src !== want) {
        img.dataset.src = want;
        img.onerror = lv ? () => { img.onerror = null; img.src = thumb(lv.id); } : null;
        img.src = want;
      }
    }
  }
  if (QUEUES) QUEUES.live = lv ? [lv] : [];
  if (card) { const tb = $(".tv24", card); if (tb) tb.hidden = !!lv || !tv24Now(); }
  if ($("#hero") && (!!lv) !== (HERO.slides[0] && HERO.slides[0].k === 0)) startHero();
}
setTimeout(() => refreshLive().catch(() => {}), 1500);
setInterval(() => { if ($("#player").hidden) refreshLive().catch(() => {}); }, 120000);

// a cada 5 min pega o data.json de novo (o GitHub atualiza a cada 20 min) para ver se a live começou
async function refreshRecent() {
  useData(await fetchData());
  updateLiveUI();
}
setInterval(() => { refreshRecent().catch(() => {}); }, 300000);
// card do canal 24h: atualiza o que está passando a cada minuto
setInterval(() => {
  fillHero();
  const b = $(".card.live .tv24"); if (!b || liveNow()) return;
  const n = tv24Now(); if (!n) return;
  $(".tvt", b).textContent = n.cur.title; $(".tvp i", b).style.width = Math.round(n.progress * 100) + "%";
}, 60000);

route();
