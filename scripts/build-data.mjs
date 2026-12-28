// Monta web/data.json com todos os vídeos do canal e as playlists dos programas.
// Roda no GitHub Actions a cada 20 min; o site lê esse arquivo em vez de chamar a API do YouTube.
import { writeFileSync, readFileSync } from "node:fs";

const KEY = process.env.YT_API_KEY;
if (!KEY) { console.error("YT_API_KEY ausente"); process.exit(1); }
const CHANNEL = "UCInt-DBgnmwsgPp3A5VtGWA";
const UPLOADS = "UU" + CHANNEL.slice(2);
const PLAYLISTS = [
  "PLX_YZKICimhZsQBe8NkSSe9U_kAvvVZTs", // W2CAST
  "PLRr0bTsi6Tcs",                      // Panorama 360
  "PLfarF31yqk9E",                      // W2 Investigação
  "PLX_YZKICimhatqa4HZ05o1CkqtsZ3i74g", // Entrevistas
];

async function api(path, params) {
  const u = new URL("https://www.googleapis.com/youtube/v3/" + path);
  for (const [k, v] of Object.entries({ ...params, key: KEY })) u.searchParams.set(k, v);
  const r = await fetch(u);
  if (!r.ok) throw new Error(path + " " + r.status + " " + (await r.text()).slice(0, 200));
  return r.json();
}
async function listIds(playlistId, max = 2000) {
  const ids = []; let page = "";
  do {
    const j = await api("playlistItems", { part: "contentDetails", maxResults: 50, playlistId, ...(page ? { pageToken: page } : {}) });
    for (const i of j.items || []) if (i.contentDetails) ids.push(i.contentDetails.videoId);
    page = j.nextPageToken || "";
  } while (page && ids.length < max);
  return ids;
}
const isoDur = (s) => {
  const m = /P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?/.exec(s || "");
  return m ? (+m[1] || 0) * 86400 + (+m[2] || 0) * 3600 + (+m[3] || 0) * 60 + (+m[4] || 0) : 0;
};
async function details(ids) {
  const out = [];
  for (let i = 0; i < ids.length; i += 50) {
    const j = await api("videos", { part: "snippet,statistics,contentDetails,liveStreamingDetails", id: ids.slice(i, i + 50).join(",") });
    for (const o of j.items || []) out.push({
      id: o.id,
      title: o.snippet.title,
      pub: o.snippet.publishedAt,
      views: +(o.statistics && o.statistics.viewCount) || 0,
      dur: isoDur(o.contentDetails && o.contentDetails.duration),
      live: o.snippet.liveBroadcastContent || "none",
      start: (o.liveStreamingDetails && o.liveStreamingDetails.scheduledStartTime) || "",
      // foi transmitido ao vivo (live que já acabou ou está no ar): usado no canal W2TV 24h
      ...(o.liveStreamingDetails && o.liveStreamingDetails.actualStartTime ? { wl: 1 } : {}),
    });
  }
  return out;
}

const videos = await details(await listIds(UPLOADS));
// proteção: se o YouTube devolver a lista vazia (falha passageira), não publica uma lista vazia por cima da boa
if (videos.length < 10) { console.error("lista com só", videos.length, "vídeos — mantendo a anterior"); process.exit(1); }
const known = new Set(videos.map((v) => v.id));
const programs = {};
for (const pl of PLAYLISTS) {
  try {
    const ids = await listIds(pl, 500);
    programs[pl] = ids;
    const missing = ids.filter((id) => !known.has(id));
    for (const v of await details(missing)) { v.x = 1; videos.push(v); known.add(v.id); } // x = vídeo de playlist que não é upload do canal
  } catch (e) { console.error("playlist", pl, e.message); programs[pl] = []; }
}
// patrocinador, aberturas e canal 24h (editáveis em web/app-config.json, sem atualizar o app)
let cfg = {};
try { cfg = JSON.parse(readFileSync("web/app-config.json", "utf8")); } catch (e) { console.error("app-config.json inválido:", e.message); }
writeFileSync("web/data.json", JSON.stringify({ t: Date.now(), videos, programs, cfg }));
console.log("ok:", videos.length, "vídeos,", Object.values(programs).map((a) => a.length).join("/"), "nas playlists");
