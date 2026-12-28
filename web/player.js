/* Player do W2TV para computador: mesmas opções do app da TV
   (Voltar, Minha Lista, Legenda, Velocidade, Opções, Anterior/Próximo,
   -10 / Play / +10, barra de tempo com bolinha, AO VIVO). */
"use strict";

const P = { opts: {}, yt: null, queue: [], i: 0, ready: false, live: false, raw: false, timer: 0, idle: 0,
  dur: 0, cur: 0, scrub: -1, rate: 1, cc: false, ccTracks: [], pendingSeek: 0, lastId: "" };
const S = {
  get skip() { return store.get("skip", 10); },
  get autoNext() { return store.get("autoNext", true); },
  get quality() { return store.get("quality", "auto"); },
};
const QUALITIES = [["auto", "Automática"], ["hd1080", "1080p"], ["hd720", "720p"], ["large", "480p"], ["medium", "360p"]];
const RATES = [0.5, 0.75, 1, 1.25, 1.5, 2];

function loadYT() {
  if (window.YT && YT.Player) return Promise.resolve();
  return new Promise((res) => {
    window.onYouTubeIframeAPIReady = res;
    const s = document.createElement("script"); s.src = "https://www.youtube.com/iframe_api"; document.head.appendChild(s);
  });
}

async function play(id, queue, liveRaw, opts) {
  P.opts = opts || {};
  P.queue = queue && queue.length ? queue : [DATA.byId[id] || { id, title: "" }];
  P.i = Math.max(0, P.queue.findIndex((v) => v.id === id));
  P.raw = !!liveRaw;
  const pl = $("#player");
  pl.hidden = false;
  document.body.classList.add("playing");
  document.body.style.overflow = "hidden";
  history.pushState({ player: 1 }, "");
  closeMenu();
  clearInterval(P.timer);
  if (P.yt) { try { P.yt.destroy(); } catch (x) {} P.yt = null; }
  $("#pload").classList.remove("off");

  if (P.raw) {
    // sem o id da live: endereço do YouTube que sempre aponta para a transmissão atual (controles do próprio YouTube)
    $("#yt").innerHTML = `<iframe src="https://www.youtube.com/embed/live_stream?channel=${CHANNEL}&autoplay=1&rel=0" allow="autoplay; fullscreen; encrypted-media" allowfullscreen></iframe>`;
    $("#pclick").hidden = true; $("#pui").hidden = true;
    $("#pload").classList.add("off");
    setTimeout(() => toast("Esc ou Voltar para sair da live"), 800);
    return;
  }
  $("#pclick").hidden = false; $("#pui").hidden = false;
  await loadYT();
  $("#yt").innerHTML = '<div id="ytp"></div>';
  P.ready = false;
  P.yt = new YT.Player("ytp", {
    width: "100%", height: "100%", videoId: P.queue[P.i].id,
    playerVars: { autoplay: 1, controls: 0, disablekb: 1, fs: 0, rel: 0, iv_load_policy: 3, cc_load_policy: 0, playsinline: 1, modestbranding: 1, hl: "pt-BR", cc_lang_pref: "pt" },
    events: {
      onReady: onReady,
      onStateChange: onState,
      onError: (e) => {
        const v = P.queue[P.i];
        if (P.queue.length > 1 && P.i + 1 < P.queue.length) { toast("Este vídeo não pode tocar aqui. Indo para o próximo…"); step(1); }
        else { toast("Este vídeo não pode tocar aqui. Abrindo no YouTube…"); window.open("https://www.youtube.com/watch?v=" + v.id, "_blank"); closePlayer(); }
      },
    },
  });
  updateBar();
  show(true);
  focusEl($("#p-play"), true);
}

function onReady(e) {
  P.ready = true;
  P.rate = 1;
  startVideo();
  P.timer = setInterval(tick, 250);
}
function startVideo() {
  const v = P.queue[P.i];
  P.lastId = v.id;
  P.cc = false;
  const w = watch()[v.id];
  if (P.opts.start > 0) { P.yt.seekTo(P.opts.start, true); P.opts.start = 0; }
  else if (!P.opts.tv24 && w && w.t > 15 && v.live !== "live") P.yt.seekTo(w.t, true);
  P.yt.playVideo();
  if (S.quality !== "auto") { try { P.yt.setPlaybackQuality(S.quality); } catch (x) {} }
}
function onState(e) {
  if (e.data === 1 && !(P.queue[P.i] || {}).title) setTimeout(updateBar, 300);
  if (e.data === 1) { $("#pload").classList.add("off"); applyCC(); try { P.yt.setPlaybackRate(P.rate); } catch (x) {} }
  if (e.data === 0) {
    const v = P.queue[P.i]; if (v) saveWatch(v, P.dur, P.dur);
    if ((S.autoNext || P.opts.tv24) && P.i + 1 < P.queue.length) step(1);
    else show(true);
  }
  if (e.data === 2) show(true);
  updatePlayBtn();
}
function applyCC() {
  try {
    if (P.cc) { P.yt.loadModule("captions"); P.yt.setOption("captions", "track", { languageCode: "pt" }); }
    else { P.yt.unloadModule("captions"); P.yt.unloadModule("cc"); }
  } catch (x) {}
}

let saveCount = 0;
function tick() {
  if (!P.ready || !P.yt || !P.yt.getCurrentTime) return;
  const v = P.queue[P.i];
  P.cur = P.yt.getCurrentTime() || 0;
  P.dur = P.yt.getDuration() || 0;
  const live = v && v.live === "live";
  const shown = P.scrub >= 0 ? P.scrub : P.cur;
  const pct = P.dur ? Math.min(100, (shown / P.dur) * 100) : 0;
  $("#p-fill").style.width = pct + "%";
  $("#p-knob").style.left = pct + "%";
  $("#p-buf").style.width = ((P.yt.getVideoLoadedFraction() || 0) * 100) + "%";
  $("#p-cur").textContent = fmtT(shown);
  $("#p-tip").textContent = fmtT(shown);
  $("#p-dur").textContent = live ? "" : fmtT(P.dur);
  $("#p-golive").hidden = !live;
  $("#p-golive").classList.toggle("behind", live && P.dur - P.cur > 30);
  if (++saveCount % 20 === 0 && v && !live) saveWatch(v, P.cur, P.dur); // também no canal 24h
  // "Pular abertura" nos primeiros segundos (tempo por programa, vindo do site)
  if (v && P.introId !== v.id) { P.introId = v.id; P.intro = live ? 0 : introFor(v.title || ""); }
  $("#p-skip").hidden = !(P.intro > 0 && P.cur >= 0.5 && P.cur < P.intro - 1);
}
function fmtT(t) {
  t = Math.max(0, Math.floor(t));
  const h = Math.floor(t / 3600), m = Math.floor((t % 3600) / 60), s = t % 60;
  return (h ? h + ":" + String(m).padStart(2, "0") : m) + ":" + String(s).padStart(2, "0");
}

function updateBar() {
  const v = P.queue[P.i] || {};
  if (!v.title && P.yt && P.ready && P.yt.getVideoData) { try { v.title = P.yt.getVideoData().title || ""; } catch (x) {} }
  $("#p-title").textContent = v.title || "";
  const nx = P.queue[P.i + 1], nt = (P.opts.times || [])[P.i + 1];
  $("#p-sub").textContent = P.opts.tv24 ? `● ${P.opts.tv24}` + (nx ? `  •  A seguir: ${nx.title}` + (nt ? ` às ${nt}` : "") : "")
    : v.live === "live" ? "Ao vivo agora" : P.queue.length > 1 ? `${P.i + 1} de ${P.queue.length}` : (v.pub ? fmtDate(v.pub) : "");
  $("#p-prev").hidden = P.i <= 0;
  $("#p-next").hidden = P.i + 1 >= P.queue.length;
  const inList = myList().some((x) => x.id === v.id);
  $("#p-list").classList.toggle("on", inList);
  $("#p-list i").textContent = inList ? "✓" : "+";
  $("#p-cc").textContent = "Legenda: " + (P.cc ? "Português" : "Desativada");
  $("#p-rate").textContent = "Velocidade: " + (P.rate === 1 ? "Normal" : P.rate + "x");
  $("#p-back10").textContent = "-" + S.skip;
  $("#p-fwd10").textContent = "+" + S.skip;
  updatePlayBtn();
  renderRel();
}

/* ---------- fileira "vídeos desta lista" ---------- */
function relSource() {
  const v = P.queue[P.i] || {};
  if (P.queue.length > 1) return { list: P.queue, own: true, label: P.opts.tv24 ? "Grade do " + P.opts.tv24 : "Vídeos desta lista" };
  return { list: recent(), own: false, label: "Últimos vídeos" };
}
function renderRel() {
  const box = $("#p-rel"); if (!box) return;
  const v = P.queue[P.i] || {};
  const src = relSource();
  const sig = (src.own ? "q" : "r") + src.list.length + "|" + v.id + "|" + (P.opts.tv24 || "");
  if (box.dataset.sig === sig) return;
  box.dataset.sig = sig;
  const cur = src.list.findIndex((x) => x.id === v.id);
  if (src.list.length < 2) { box.hidden = true; return; }
  const from = Math.max(0, cur - 3), to = Math.min(src.list.length, from + 60);
  $("#p-rel-t").textContent = src.label;
  let h = "";
  for (let i = from; i < to; i++) {
    const x = src.list[i];
    const tm = P.opts.tv24 && src.own ? (P.opts.times || [])[i] : "";
    h += `<button class="rc${i === cur ? " cur" : ""}" data-nav data-pnav data-ri="${i}"><div class="th"><img loading="lazy" src="${thumb(x.id)}" alt="">${i === cur ? '<span class="now">ASSISTINDO</span>' : ""}</div><div class="t">${tm ? "<b>" + esc(tm) + "</b> • " : ""}${esc(x.title || "")}</div></button>`;
  }
  $("#p-relrow").innerHTML = h;
  box.hidden = false;
  const c = $(".rc.cur", box);
  requestAnimationFrame(() => { if (c) $("#p-relrow").scrollLeft = Math.max(0, c.offsetLeft - 32); });
}
function relPlay(i) {
  const src = relSource();
  if (P.opts.tv24) { P.opts = {}; $("#p-rel").dataset.sig = ""; } // escolheu outro vídeo: sai da grade
  if (!src.own) { P.queue = src.list.slice(); P.i = -1; }
  $("#player").classList.remove("relopen");
  goTo(i);
  focusEl($("#p-play"));
}
function skipIntro() { if (!P.ready || !(P.intro > 0)) return; P.yt.seekTo(P.intro, true); P.cur = P.intro; $("#p-skip").hidden = true; }
$("#p-skip").addEventListener("click", (e) => { e.stopPropagation(); skipIntro(); });
$("#p-rel-l").onclick = (e) => { e.stopPropagation(); const r = $("#p-relrow"); r.scrollBy({ left: -r.clientWidth * 0.8, behavior: "smooth" }); show(true); };
$("#p-rel-r").onclick = (e) => { e.stopPropagation(); const r = $("#p-relrow"); r.scrollBy({ left: r.clientWidth * 0.8, behavior: "smooth" }); show(true); };
$("#p-relrow").addEventListener("click", (e) => { const b = e.target.closest(".rc"); if (b) { e.stopPropagation(); relPlay(+b.dataset.ri); } });
$("#p-rel").addEventListener("focusin", (e) => {
  $("#player").classList.add("relopen");
  const b = e.target.closest(".rc"); if (b) b.scrollIntoView({ inline: "nearest", block: "nearest" });
});
$("#p-rel").addEventListener("focusout", () => setTimeout(() => {
  if (!document.activeElement || !document.activeElement.closest("#p-rel")) $("#player").classList.remove("relopen");
}, 0));
function updatePlayBtn() {
  const playing = P.yt && P.ready && P.yt.getPlayerState && P.yt.getPlayerState() === 1;
  $("#p-play").innerHTML = playing ? '<i class="pause"></i>' : '<i class="ico pi" style="--ico:url(img/ic_play.png)"></i>';
  // pausado: cobre o vídeo com a capa, pra não aparecer o título, o "Mais vídeos" e o botão do YouTube
  const st = P.yt && P.ready && P.yt.getPlayerState ? P.yt.getPlayerState() : -1;
  const v = P.queue[P.i];
  if (v && /^[\w-]{11}$/.test(v.id)) $("#pcover").style.backgroundImage = `url(https://i.ytimg.com/vi/${v.id}/hqdefault.jpg)`;
  $("#player").classList.toggle("paused", st === 2 || st === 0);
}

function step(d) { goTo(P.i + d); }
function goTo(n) {
  if (n < 0 || n >= P.queue.length || !P.yt) return;
  const v = P.queue[P.i]; if (v && P.ready) saveWatch(v, P.cur, P.dur);
  P.i = n;
  $("#pload").classList.remove("off");
  // continua de onde parou (menos no canal 24h, onde o próximo da grade sempre começa do início)
  const w = watch()[P.queue[n].id];
  const start = !P.opts.tv24 && w && w.t > 15 ? w.t : 0;
  P.yt.loadVideoById({ videoId: P.queue[n].id, startSeconds: start });
  updateBar();
  show(true);
}
function toggle() {
  if (!P.ready) return;
  P.yt.getPlayerState() === 1 ? P.yt.pauseVideo() : P.yt.playVideo();
  setTimeout(updatePlayBtn, 150);
  show(true);
}
function seekBy(d) {
  if (!P.ready) return;
  const t = Math.max(0, Math.min(P.dur || 1e9, P.cur + d));
  P.yt.seekTo(t, true);
  P.cur = t;
  toast((d > 0 ? "+" : "−") + Math.abs(d) + " s");
}

function closePlayer(fromPop) {
  if ($("#player").hidden) return false;
  try { const v = P.queue[P.i]; if (P.ready && v && v.live !== "live") saveWatch(v, P.cur, P.dur); } catch (x) {}
  clearInterval(P.timer);
  if (P.yt) { try { P.yt.destroy(); } catch (x) {} P.yt = null; }
  P.ready = false;
  $("#yt").innerHTML = "";
  $("#player").classList.remove("paused", "pmoreon");
  $("#p-more").classList.remove("on");
  closeMenu();
  $("#player").hidden = true;
  document.body.classList.remove("playing");
  document.body.style.overflow = "";
  if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
  if (!fromPop) history.back();
  route();
  return true;
}
window.addEventListener("popstate", () => { if (!$("#player").hidden) closePlayer(true); });

/* mostra os controles e esconde depois de 4 s sem mexer */
function show(keep) {
  const pl = $("#player");
  pl.classList.remove("idle");
  clearTimeout(P.idle);
  P.idle = setTimeout(() => {
    const paused = P.yt && P.ready && P.yt.getPlayerState() !== 1;
    if (paused || !$("#pmenu").hidden || P.scrub >= 0) return;
    pl.classList.add("idle");
    document.activeElement && document.activeElement.blur();
  }, keep ? 4000 : 3000);
}
const uiVisible = () => !$("#player").classList.contains("idle");

/* ---------- menus (Legenda, Velocidade, Opções) ---------- */
function openMenu(title, items, back) {
  $("#pm-title").textContent = title;
  const box = $("#pm-items");
  box.innerHTML = "";
  items.forEach((it) => {
    const b = document.createElement("button");
    b.className = "pmi" + (it.sel ? " sel" : "");
    b.setAttribute("data-nav", ""); b.setAttribute("data-pmenu", "");
    b.innerHTML = `<span>${esc(it.label)}</span>${it.value ? `<small>${esc(it.value)}</small>` : ""}`;
    b.onclick = () => it.run();
    box.appendChild(b);
  });
  const m = $("#pmenu"), wasOpen = !m.hidden;
  m.hidden = false;
  m.dataset.back = back || "";
  // abre "saindo" do botão Opções, logo acima dele
  const o = $("#p-opts").getBoundingClientRect(), pr = $("#player").getBoundingClientRect();
  if (o.width && innerWidth > 800) {
    m.style.right = Math.max(12, pr.right - o.right) + "px";
    m.style.bottom = Math.max(12, pr.bottom - o.top + 12) + "px";
    m.style.top = "auto";
    m.style.transformOrigin = `calc(100% - ${o.width / 2}px) calc(100% + ${12 + o.height / 2}px)`;
  }
  if (!wasOpen) { m.classList.remove("pop"); void m.offsetWidth; m.classList.add("pop"); }
  show(true);
  focusEl(box.querySelector(".sel") || box.firstChild, false);
}
function closeMenu() {
  if ($("#pmenu").hidden) return false;
  $("#pmenu").hidden = true;
  return true;
}
function menuCC() {
  openMenu("Legenda", [
    { label: "Desativada", sel: !P.cc, run: () => { P.cc = false; applyCC(); done("Legenda desativada", "#p-cc"); } },
    { label: "Português", sel: P.cc, run: () => { P.cc = true; applyCC(); done("Legenda em português (quando o vídeo tiver)", "#p-cc"); } },
  ]);
}
function menuRate() {
  openMenu("Velocidade", RATES.map((r) => ({
    label: r === 1 ? "Normal" : r + "x", sel: P.rate === r,
    run: () => { P.rate = r; try { P.yt.setPlaybackRate(r); } catch (x) {} done("Velocidade: " + (r === 1 ? "Normal" : r + "x"), "#p-rate"); },
  })));
}
function menuOpts() {
  const q = QUALITIES.find((x) => x[0] === S.quality);
  openMenu("Opções", [
    { label: "Legenda", value: P.cc ? "Português" : "Desativada", run: () => openMenu("Legenda", [
      { label: "Desativada", sel: !P.cc, run: () => { P.cc = false; applyCC(); done("Legenda desativada", "#p-opts"); } },
      { label: "Português", sel: P.cc, run: () => { P.cc = true; applyCC(); done("Legenda em português (quando o vídeo tiver)", "#p-opts"); } },
    ], "opts") },
    { label: "Velocidade", value: P.rate === 1 ? "Normal" : P.rate + "x", run: () => openMenu("Velocidade", RATES.map((r) => ({
      label: r === 1 ? "Normal" : r + "x", sel: P.rate === r,
      run: () => { P.rate = r; try { P.yt.setPlaybackRate(r); } catch (x) {} done("Velocidade: " + (r === 1 ? "Normal" : r + "x"), "#p-opts"); } })), "opts") },
    { label: "Pulo das setas", value: S.skip + " segundos", run: () => openMenu("Pulo das setas", [5, 10, 15, 30].map((n) => ({
      label: n + " segundos", sel: S.skip === n, run: () => { store.set("skip", n); done("Pulo das setas: " + n + " s", "#p-opts"); } })), "opts") },
    { label: "Próximo vídeo automático", value: S.autoNext ? "Ligado" : "Desligado", run: () => { store.set("autoNext", !S.autoNext); menuOpts(); } },
    { label: "Qualidade", value: q ? q[1] : "Automática", run: () => openMenu("Qualidade", QUALITIES.map(([k, l]) => ({
      label: l, sel: S.quality === k, run: () => {
        store.set("quality", k);
        try { P.yt.setPlaybackQuality(k === "auto" ? "default" : k); } catch (x) {}
        done("Qualidade: " + l + (k === "auto" ? "" : " (o YouTube ajusta pela internet)"), "#p-opts");
      } })), "opts") },
    { label: "Tela cheia", value: document.fullscreenElement ? "Ligada" : "Desligada", run: () => { fullscreen(); closeMenu(); } },
    { label: "Fechar", run: () => { closeMenu(); focusEl($("#p-opts")); } },
  ]);
}
function done(msg, focusSel) { closeMenu(); updateBar(); toast(msg); focusEl($(focusSel)); }
function fullscreen() {
  if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
  else $("#player").requestFullscreen().then(() => {
    // no celular: gira para deitado em tela cheia
    try { screen.orientation && screen.orientation.lock && screen.orientation.lock("landscape").catch(() => {}); } catch (e) {}
  }).catch(() => {});
}

/* ---------- botões e mouse ---------- */
$("#p-back").onclick = () => closePlayer();
// pulou de vídeo na mão: sai da grade do 24h (os horários de "A seguir" deixam de valer)
function leaveTv24() { if (P.opts.tv24) { P.opts = {}; $("#p-rel").dataset.sig = ""; } }
$("#p-prev").onclick = () => { leaveTv24(); step(-1); };
$("#p-next").onclick = () => { leaveTv24(); step(1); };
$("#p-list").onclick = () => { const v = P.queue[P.i]; if (!v || !v.id) return; toggleList(v, true); updateBar(); successMorph(); };
/* animação "Success Morph" no Minha Lista: afunda, estoura raios, desenha o ícone e troca o texto por uns segundos */
let morphT = 0;
function successMorph() {
  const b = $("#p-list"), sp = $("span", b), on = b.classList.contains("on");
  if (!b.dataset.w) b.dataset.w = 1, (b.style.width = b.offsetWidth + "px"); // não muda o tamanho do botão
  b.classList.remove("morph"); void b.offsetWidth; b.classList.add("morph");
  const swap = (t) => { sp.classList.add("out"); setTimeout(() => { sp.textContent = t; sp.classList.remove("out"); sp.classList.add("in"); void sp.offsetWidth; sp.classList.remove("in"); }, 130); };
  swap(on ? "Adicionado!" : "Removido!");
  clearTimeout(morphT); morphT = setTimeout(() => swap("Minha Lista"), 2500);
}
$("#p-share").onclick = () => { const v = P.queue[P.i]; if (v) share(v.title || "W2TV", videoLink(v.id)); };
$("#p-cc").onclick = menuCC;
$("#p-rate").onclick = menuRate;
$("#p-opts").onclick = menuOpts;
$("#p-play").onclick = toggle;
$("#p-back10").onclick = () => seekBy(-S.skip);
$("#p-fwd10").onclick = () => seekBy(S.skip);
$("#p-fs").onclick = fullscreen;
// celular em pé: botão ⋯ mostra/esconde Minha Lista, Compartilhar e Opções
$("#p-more").onclick = () => {
  const on = $("#player").classList.toggle("pmoreon");
  $("#p-more").setAttribute("aria-expanded", on);
  $("#p-more").classList.toggle("on", on);
};
$("#p-golive").onclick = () => { if (P.ready) { P.yt.seekTo(P.dur + 60, true); toast("Indo para o ao vivo"); } };

let clickT = 0;
$("#pclick").addEventListener("click", () => {
  if (closeMenu()) return;
  clearTimeout(clickT);
  clickT = setTimeout(toggle, 220); // espera para ver se é clique duplo
});
$("#pclick").addEventListener("dblclick", () => { clearTimeout(clickT); fullscreen(); });
$("#player").addEventListener("mousemove", () => show(false));

// barra de tempo: clicar ou arrastar
const track = $("#p-track");
function trackAt(ev) {
  const r = track.getBoundingClientRect();
  return Math.max(0, Math.min(1, (ev.clientX - r.left) / r.width)) * (P.dur || 0);
}
track.addEventListener("pointerdown", (ev) => {
  if (!P.ready || !P.dur) return;
  track.setPointerCapture(ev.pointerId);
  P.scrub = trackAt(ev); track.classList.add("scrub"); tick();
  const move = (e2) => { P.scrub = trackAt(e2); tick(); };
  const up = (e2) => {
    track.removeEventListener("pointermove", move);
    track.removeEventListener("pointerup", up);
    P.yt.seekTo(trackAt(e2), true); P.cur = trackAt(e2);
    P.scrub = -1; track.classList.remove("scrub"); show(true);
  };
  track.addEventListener("pointermove", move);
  track.addEventListener("pointerup", up);
});

/* ---------- teclado / controle (igual ao app da TV) ---------- */
function playerKey(e) {
  const k = e.key;
  const ae = document.activeElement;
  const onTrack = ae === track;
  if (P.raw) { if (k === "Escape" || k === "Backspace" || k === "BrowserBack") { e.preventDefault(); closePlayer(); } return; }

  // menu aberto: setas só dentro do menu
  if (!$("#pmenu").hidden) {
    if (k === "ArrowUp" || k === "ArrowDown") {
      e.preventDefault();
      const items = $$("#pm-items .pmi"); let i = items.indexOf(ae);
      i = k === "ArrowDown" ? Math.min(items.length - 1, i + 1) : Math.max(0, i - 1);
      focusEl(items[i]);
    } else if (k === "Enter" || k === " ") { e.preventDefault(); ae && ae.click(); }
    else if (k === "Escape" || k === "Backspace" || k === "BrowserBack" || k === "ArrowLeft") {
      e.preventDefault();
      if ($("#pmenu").dataset.back === "opts") menuOpts(); else { closeMenu(); focusEl($("#p-opts")); }
    }
    show(true);
    return;
  }

  // barra de tempo com a bolinha: ← → movem, OK confirma, Voltar cancela
  if (onTrack && uiVisible() && (k === "ArrowLeft" || k === "ArrowRight")) {
    e.preventDefault();
    if (P.scrub < 0) P.scrub = P.cur;
    const stepS = Math.max(S.skip, Math.round((P.dur || 600) / 100));
    P.scrub = Math.max(0, Math.min(P.dur, P.scrub + (k === "ArrowRight" ? stepS : -stepS)));
    track.classList.add("scrub"); tick(); show(true);
    return;
  }
  if (onTrack && P.scrub >= 0 && (k === "Enter" || k === " ")) {
    e.preventDefault(); P.yt.seekTo(P.scrub, true); P.cur = P.scrub; P.scrub = -1; track.classList.remove("scrub"); tick(); show(true); return;
  }
  if (onTrack && P.scrub >= 0 && (k === "Escape" || k === "Backspace" || k === "BrowserBack")) {
    e.preventDefault(); P.scrub = -1; track.classList.remove("scrub"); tick(); return;
  }

  if ((k === "Escape" || k === "Backspace" || k === "BrowserBack") && ae && ae.closest && ae.closest("#p-rel")) {
    e.preventDefault(); focusEl($("#p-play")); show(true); return;
  }
  if (k === "Escape" || k === "Backspace" || k === "BrowserBack") {
    e.preventDefault();
    closePlayer(); return;
  }
  if (k === " " || k === "MediaPlayPause" || k === "k") { e.preventDefault(); toggle(); return; }
  if (k === "f") { fullscreen(); return; }

  if (k === "Enter" && !$("#p-skip").hidden && (!uiVisible() || !ae || !ae.closest("#pui"))) { e.preventDefault(); skipIntro(); return; }
  if (!uiVisible() || !ae || ae === document.body || !ae.closest("#pui")) {
    // controles escondidos: ← → pulam, ↑ abre o topo, ↓ abre o play, OK pausa
    if (k === "ArrowLeft" || k === "ArrowRight") { e.preventDefault(); seekBy(k === "ArrowRight" ? S.skip : -S.skip); show(false); return; }
    if (k === "ArrowUp") { e.preventDefault(); show(true); focusEl($("#p-back")); return; }
    if (k === "ArrowDown") { e.preventDefault(); show(true); focusEl($("#p-play")); return; }
    if (k === "Enter") { e.preventDefault(); toggle(); return; }
    return;
  }
  // fileira de vídeos: ↓ dos botões de baixo entra no vídeo atual; ↑ volta ao Play
  const inRel = ae.closest("#p-rel");
  if (k === "ArrowDown" && !inRel && ae.closest(".pctl") && !$("#p-rel").hidden) {
    e.preventDefault(); document.body.dataset.kbd = "1";
    focusEl($("#p-rel .rc.cur") || $("#p-rel .rc")); show(true); return;
  }
  if (inRel && (k === "ArrowUp" || k === "ArrowDown")) {
    e.preventDefault(); if (k === "ArrowUp") focusEl($("#p-play")); show(true); return;
  }
  // controles visíveis: setas andam entre os botões
  if (["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"].includes(k)) {
    e.preventDefault(); document.body.dataset.kbd = "1"; moveFocus(k); show(true); return;
  }
  if (k === "Enter") { e.preventDefault(); ae.click(); show(true); }
}
