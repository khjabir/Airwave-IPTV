// Turns the raw iptv-org lists into the catalogue the screens show.
// This is the same logic as the Android app's CatalogBuilder.kt; keep the two in step.
// It has no browser dependencies, so it also runs under Node for the tests.

export const MALAYALAM = "Malayalam";
export const INDIA = "IN";
const ENGLISH = "English";
const MAX_BACKUPS = 4;

export const SECTION_INDIA = "from India";
export const SECTION_WORLD = "around the world";
export const UNCATEGORISED = "Uncategorised";

// ------------------------------------------------------------------ parsing

/** One #EXTINF entry of an iptv-org playlist. Malformed entries are skipped: the list is community-edited. */
export function parseM3u(text) {
  const out = [];
  let attrs = null, rawName = "", ua = null, ref = null;
  for (const rawLine of text.split("\n")) {
    const line = rawLine.trim();
    if (!line) continue;
    if (line.startsWith("#EXTINF")) {
      attrs = {};
      rawName = readInfo(line, attrs);
      ua = attrs["http-user-agent"] || attrs["user-agent"] || null;
      ref = attrs["http-referrer"] || attrs["referrer"] || null;
    } else if (line.startsWith("#EXTVLCOPT:")) {
      const eq = line.indexOf("=");
      if (eq > 0) {
        const key = line.slice(11, eq), value = line.slice(eq + 1);
        if (key === "http-user-agent") ua = value; else if (key === "http-referrer") ref = value;
      }
    } else if (line[0] !== "#") {
      if (attrs) {
        const name = cleanName(rawName);
        if (name) {
          out.push({
            id: attrs["tvg-id"] || "",
            name,
            logo: (attrs["tvg-logo"] || "").startsWith("http") ? attrs["tvg-logo"] : null,
            group: attrs["group-title"] || "",
            url: line,
            ua: ua && ua.trim() ? ua : null,
            ref: ref && ref.trim() ? ref : null,
            geo: /\[geo-blocked\]/i.test(rawName),
            part: /\[not 24\/7\]/i.test(rawName),
          });
        }
      }
      attrs = null; ua = null; ref = null;
    }
  }
  return out;
}

/** Fills `out` with the key="value" pairs of an #EXTINF line and returns the display name. */
function readInfo(line, out) {
  let i = line.indexOf(" ");
  if (i < 0) { const c = line.indexOf(","); return c < 0 ? "" : line.slice(c + 1); }
  const n = line.length;
  while (i < n) {
    while (i < n && line[i] === " ") i++;
    if (i >= n) break;
    if (line[i] === ",") return line.slice(i + 1).trim();
    const eq = line.indexOf("=", i), comma = line.indexOf(",", i);
    if (eq < 0 || (comma >= 0 && comma < eq)) return comma >= 0 ? line.slice(comma + 1).trim() : "";
    const key = line.slice(i, eq);
    if (line[eq + 1] === '"') {
      const end = line.indexOf('"', eq + 2);
      if (end < 0) return "";
      out[key] = line.slice(eq + 2, end);
      i = end + 1;
    } else {
      let end = eq + 1;
      while (end < n && line[end] !== " " && line[end] !== ",") end++;
      out[key] = line.slice(eq + 1, end);
      i = end;
    }
  }
  return "";
}

/** "Asianet HD (1080p) [Geo-blocked]" -> "Asianet HD". */
export function cleanName(raw) {
  let s = (raw || "").trim();
  for (;;) {
    const next = s.replace(/\s*\[[^\]]*]\s*$/, "");
    if (next === s) break;
    s = next;
  }
  return s.replace(/\s*\(\d{3,4}[pi]\)\s*$/, "").trim();
}

/** "Asianet.in@HD" -> "IN". iptv-org writes the United Kingdom as "uk". */
export function countryOf(id) {
  const base = id.split("@")[0];
  const dot = base.lastIndexOf(".");
  if (dot < 0 || base.length - dot - 1 !== 2) return "";
  const cc = base.slice(dot + 1).toUpperCase();
  if (!/^[A-Z]{2}$/.test(cc)) return "";
  return cc === "UK" ? "GB" : cc;
}

let regionNames = null;
export function countryName(code) {
  if (!code) return "Other";
  try {
    regionNames ||= new Intl.DisplayNames(["en"], { type: "region" });
    const name = regionNames.of(code);
    return name && name !== code ? name : code;
  } catch { return code; }
}

export function flag(code) {
  if (!code || code.length !== 2) return null;
  const base = 0x1f1e6 - 65;
  return String.fromCodePoint(base + code.charCodeAt(0), base + code.charCodeAt(1));
}

/** The list uses catalogue spellings ("Panjabi", "Oriya (macrolanguage)"); show the everyday ones. */
export function languageName(raw) {
  const plain = raw.split(" (")[0].trim();
  return plain === "Panjabi" ? "Punjabi" : plain === "Oriya" ? "Odia" : plain;
}

// -------------------------------------------------------------------- merge

/** Language index: stream address -> language names. */
export function languagesByUrl(entries) {
  const map = new Map();
  for (const e of entries) {
    if (!e.group || /^undefined$/i.test(e.group)) continue;
    const name = languageName(e.group);
    const list = map.get(e.url) || [];
    if (!list.includes(name)) list.push(name);
    map.set(e.url, list);
  }
  return map;
}

function channel(fields) {
  return { youtube: null, ...fields, key: fields.name.toLowerCase() };
}

/** Joins the playlist, the language index and streams.json (parsed) into channels. */
export function merge(main, languages = new Map(), records = []) {
  const backups = new Map(), unlinked = new Map();
  for (const r of records) {
    if (!r || !r.url) continue;
    if (!r.channel) {
      const name = cleanName(r.title || "");
      if (name) { const k = name.toLowerCase(); (unlinked.get(k) || unlinked.set(k, []).get(k)).push(r); }
    } else {
      const k = r.feed ? `${r.channel}@${r.feed}` : r.channel;
      (backups.get(k) || backups.set(k, []).get(k)).push(r);
    }
  }
  const has = (r, label) => Array.isArray(r.labels) && r.labels.some((l) => String(l).toLowerCase() === label);
  const stream = (r) => ({ url: r.url, ua: r.user_agent || null, ref: r.referrer || null });

  const out = [], seenIds = new Set(), seenUrls = new Set();
  for (const e of main) {
    const categories = e.group.split(";").map((s) => s.trim()).filter((s) => s && !/^undefined$/i.test(s));
    if (categories.some((c) => /^xxx$/i.test(c))) continue;
    const id = e.id || `u:${e.url}`;
    if (seenIds.has(id)) continue;
    seenIds.add(id);
    const streams = [{ url: e.url, ua: e.ua, ref: e.ref }];
    seenUrls.add(e.url);
    for (const r of backups.get(e.id) || []) {
      if (streams.length > MAX_BACKUPS) break;
      if (r.url !== e.url && !streams.some((s) => s.url === r.url)) { streams.push(stream(r)); seenUrls.add(r.url); }
    }
    out.push(channel({
      id, name: e.name, logo: e.logo, country: countryOf(e.id), categories,
      languages: languages.get(e.url) || [], geo: e.geo, part: e.part, streams,
    }));
  }
  // Streams the list hasn't matched to a known channel yet: still playable, so still listed.
  for (const [key, list] of unlinked) {
    const fresh = list.filter((r) => !seenUrls.has(r.url) && seenUrls.add(r.url));
    if (!fresh.length) continue;
    const id = `t:${key}`;
    if (seenIds.has(id)) continue;
    seenIds.add(id);
    out.push(channel({
      id, name: cleanName(fresh[0].title), logo: null, country: "", categories: [], languages: [],
      geo: has(fresh[0], "geo-blocked"), part: has(fresh[0], "not 24/7"),
      streams: fresh.slice(0, MAX_BACKUPS + 1).map(stream),
    }));
  }
  return out;
}

// ------------------------------------------------------------------- extras

/** Reads extra_channels.json. A stream is an address or an object with url, userAgent, referrer. */
export function parseExtras(json) {
  const root = typeof json === "string" ? JSON.parse(json) : json;
  const text = (v) => (typeof v === "string" && v.trim() ? v.trim() : null);
  const strings = (a) => (Array.isArray(a) ? a.map(text).filter(Boolean) : []);
  const channels = (Array.isArray(root.channels) ? root.channels : []).filter((o) => o && typeof o === "object").map((o) => ({
    id: text(o.id), name: text(o.name), logo: text(o.logo), country: text(o.country)?.toUpperCase() || null,
    categories: strings(o.categories), languages: strings(o.languages), youtube: text(o.youtube),
    streams: (Array.isArray(o.streams) ? o.streams : []).map((s) =>
      typeof s === "string" ? (text(s) && { url: text(s), ua: null, ref: null })
        : s && text(s.url) ? { url: text(s.url), ua: text(s.userAgent), ref: text(s.referrer) } : null).filter(Boolean),
  }));
  return { channels, hidden: new Set(strings(root.hidden)) };
}

/** Lays extra_channels.json over the list: hides, amends, then appends channels the list doesn't have. */
export function applyExtras(channels, extras) {
  if (!extras || (!extras.channels.length && !extras.hidden.size)) return channels;
  const byId = new Map();
  extras.channels.forEach((e, i) => { if (e.id) (byId.get(e.id) || byId.set(e.id, []).get(e.id)).push(i); });
  const used = new Set(), out = [];
  for (const c of channels) {
    const base = c.id.split("@")[0];
    if (extras.hidden.has(c.id) || extras.hidden.has(base)) continue;
    let result = c;
    for (const key of base === c.id ? [c.id] : [c.id, base]) {
      for (const i of byId.get(key) || []) { used.add(i); result = amended(result, extras.channels[i]); }
    }
    out.push(result);
  }
  extras.channels.forEach((e, i) => {
    if (!used.has(i) && e.name && (e.streams.length || e.youtube)) {
      out.push(channel({
        id: e.id || `x:${e.name.toLowerCase()}`, name: e.name, logo: e.logo, country: e.country || "",
        categories: e.categories, languages: e.languages.map(languageName), geo: false, part: false,
        streams: e.streams, youtube: e.youtube,
      }));
    }
  });
  return out;
}

function amended(c, e) {
  const streams = [];
  for (const s of [...e.streams, ...c.streams]) if (!streams.some((x) => x.url === s.url)) streams.push(s);
  return channel({
    ...c, name: e.name || c.name, logo: e.logo || c.logo, country: e.country || c.country,
    categories: e.categories.length ? e.categories : c.categories,
    languages: e.languages.length ? e.languages : c.languages,
    streams, youtube: e.youtube || c.youtube,
  });
}

// ----------------------------------------------------------------- organize

/** Lower is closer to "movies, music and entertainment first". */
const FOCUS_RANK = {
  Movies: 0, Music: 1, Entertainment: 2, Comedy: 3, Series: 3,
  General: 4, Lifestyle: 5, Family: 5, Kids: 5, Classic: 5, Animation: 5,
  Culture: 6, Cooking: 6, Travel: 6, Documentary: 6, Sports: 7,
  Education: 8, Science: 8, Outdoor: 8, Auto: 8, Relax: 8,
  Business: 10, News: 11, Religious: 12, Weather: 13, Shop: 13, Legislative: 13, Public: 13, Interactive: 13,
};
const RANK_NONE = 9;

/** Categories in the order they appear on Home and in Browse. Anything new is appended. */
const CATEGORY_ORDER = [
  "Movies", "Music", "Entertainment", "Series", "Comedy", "Kids", "Animation", "Family",
  "Documentary", "Sports", "Lifestyle", "Cooking", "Travel", "Classic", "Culture", "Outdoor",
  "Auto", "Science", "Education", "Relax", "Business", "News", "General", "Weather",
  "Religious", "Shop", "Legislative", "Public", "Interactive",
];

const CATEGORY_TITLES = {
  Documentary: "Documentaries", Classic: "Classics", Outdoor: "Outdoors", Auto: "Motoring",
  Relax: "Relaxation", General: "General interest", Religious: "Devotional", Shop: "Shopping",
  Legislative: "Parliament and government", Public: "Public access",
};
export const categoryTitle = (c) => CATEGORY_TITLES[c] || c;

/** Well-known Malayalam channels shown first in the Malayalam row; everything else follows. */
const MALAYALAM_FIRST = [
  "asianet", "mazhavil manorama", "sun surya", "surya", "flowers", "zee keralam",
  "kairali", "amrita", "kappa", "jeevan", "jaihind", "dd malayalam", "safari", "kerala vision",
];

const ENTERTAINMENT_SET = new Set([
  "Entertainment", "General", "Comedy", "Series", "Lifestyle", "Family", "Classic",
  "Culture", "Kids", "Cooking", "Travel", "Documentary", "Animation",
]);

const focusRank = (c) => (c.categories.length ? Math.min(...c.categories.map((x) => FOCUS_RANK[x] ?? RANK_NONE)) : RANK_NONE);
const isMalayalam = (c) => c.languages.includes(MALAYALAM);
const isIndian = (c) => c.country === INDIA;
const isNews = (c) => c.categories.includes("News");
const isDevotional = (c) => c.categories.includes("Religious");

// Plain code-unit order, the same as Kotlin's String.compareTo, so both apps sort alike.
const cmp = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
const byName = (a, b) => cmp(a.key, b.key);
const by = (...keys) => (a, b) => { for (const k of keys) { const d = typeof k === "function" && k.length === 2 ? k(a, b) : cmp(k(a), k(b)); if (d) return d; } return 0; };
const byFocus = by(focusRank, byName);
const indiaThenFocus = by((c) => (isIndian(c) ? 0 : 1), byFocus);
/** Malayalam, then the rest of India, then English, then everyone else. */
const closeToHome = by((c) => (isMalayalam(c) ? 0 : isIndian(c) ? 1 : c.languages.includes(ENGLISH) ? 2 : 3), byName);
const malayalamOrder = by((c) => {
  const i = MALAYALAM_FIRST.findIndex((p) => c.key.startsWith(p));
  return i < 0 || isNews(c) || isDevotional(c) ? MALAYALAM_FIRST.length : i;
}, byFocus);

const sorted = (list, order) => list.slice().sort(order);

export function organize(all, updatedAt = Date.now()) {
  const channels = sorted(all, byName);
  const indian = channels.filter(isIndian);
  const malayalam = channels.filter(isMalayalam);
  const group = (key, title, list, extra = {}) => ({ key, title, channels: list, badge: null, section: null, preview: 24, ...extra });

  const home = [];
  const row = (key, title, list, section = null, preview = 24) => { if (list.length) home.push(group(`home:${key}`, title, list, { section, preview })); };

  // 1. Malayalam, entertainment first.
  row("ml", "Malayalam", sorted(malayalam.filter((c) => !isNews(c) && !isDevotional(c)), malayalamOrder), null, 60);
  row("ml-news", "Malayalam news", malayalam.filter(isNews));
  row("ml-devotional", "Malayalam devotional", malayalam.filter((c) => isDevotional(c) && !isNews(c)));

  // 2. The rest of India.
  row("in-movies", "Movies", sorted(indian.filter((c) => c.categories.includes("Movies")), closeToHome), SECTION_INDIA);
  row("in-music", "Music", sorted(indian.filter((c) => c.categories.includes("Music")), closeToHome), SECTION_INDIA);
  row("in-entertainment", "Entertainment", sorted(indian.filter((c) => c.categories.some((x) => ENTERTAINMENT_SET.has(x))), closeToHome), SECTION_INDIA);
  const counts = new Map();
  for (const c of indian) for (const l of c.languages) counts.set(l, (counts.get(l) || 0) + 1);
  const indianLanguages = [...counts].filter(([l, n]) => n >= 10 && l !== MALAYALAM && l !== ENGLISH)
    .sort((a, b) => b[1] - a[1]).map(([l]) => l);
  for (const language of indianLanguages) {
    row(`lang:${language}`, language, sorted(channels.filter((c) => c.languages.includes(language)), indiaThenFocus));
  }
  row("in-news", "News", sorted(indian.filter(isNews), closeToHome), SECTION_INDIA);
  row("in-devotional", "Devotional", sorted(indian.filter(isDevotional), closeToHome), SECTION_INDIA);
  row("in-all", "Every channel", sorted(indian, byFocus), SECTION_INDIA);

  // 3. Everything else, by category.
  const categoryNames = new Set(channels.flatMap((c) => c.categories));
  const orderedCategories = [...CATEGORY_ORDER.filter((c) => categoryNames.has(c)), ...[...categoryNames].filter((c) => !CATEGORY_ORDER.includes(c)).sort()];
  const abroad = channels.filter((c) => !isIndian(c));
  for (const category of orderedCategories) {
    row(`cat:${category}`, categoryTitle(category), sorted(abroad.filter((c) => c.categories.includes(category)), closeToHome), SECTION_WORLD);
  }
  row("uncategorised", UNCATEGORISED, sorted(abroad.filter((c) => !c.categories.length), closeToHome), SECTION_WORLD);

  // Browse: every category, language and country, each with Malayalam and Indian channels first.
  const categories = orderedCategories.map((category) =>
    group(`cat:${category}`, categoryTitle(category), sorted(channels.filter((c) => c.categories.includes(category)), closeToHome)));
  const loose = channels.filter((c) => !c.categories.length);
  if (loose.length) categories.push(group("cat:", UNCATEGORISED, sorted(loose, closeToHome)));

  const byLanguage = new Map();
  for (const c of channels) for (const l of c.languages) (byLanguage.get(l) || byLanguage.set(l, []).get(l)).push(c);
  const tier = (l) => (l === MALAYALAM ? 0 : indianLanguages.includes(l) ? 1 : 2);
  const languages = [...byLanguage.keys()].sort((a, b) =>
    tier(a) - tier(b) || indianLanguages.indexOf(a) - indianLanguages.indexOf(b) || byLanguage.get(b).length - byLanguage.get(a).length || cmp(a, b))
    .map((l) => group(`lang:${l}`, l, sorted(byLanguage.get(l), indiaThenFocus)));

  const byCountry = new Map();
  for (const c of channels) (byCountry.get(c.country) || byCountry.set(c.country, []).get(c.country)).push(c);
  const place = (g) => (g.key === `country:${INDIA}` ? 0 : g.key === "country:" ? 2 : 1);
  const countries = [...byCountry].map(([code, list]) => group(`country:${code}`, countryName(code), sorted(list, byFocus), { badge: flag(code) }))
    .sort((a, b) => place(a) - place(b) || cmp(a.title, b.title));

  const byId = new Map(channels.map((c) => [c.id, c]));
  const groups = new Map([...home, ...categories, ...languages, ...countries].map((g) => [g.key, g]));
  return {
    channels, home, categories, languages, countries, updatedAt,
    channel: (id) => byId.get(id) || null,
    group: (key) => (key === "all" ? group("all", "All channels", channels) : groups.get(key) || null),
  };
}

// ------------------------------------------------------------------ browser

/**
 * What a web page can try. Pages on https may not load plain-http video, and no browser plays DASH
 * by itself, so those links are left to the Android app. Channels left with nothing are dropped.
 */
export function forBrowser(channels, httpsOnly = true) {
  const out = [];
  for (const c of channels) {
    const streams = c.streams.filter((s) => (!httpsOnly || /^https:/i.test(s.url)) && !/\.mpd$/i.test(s.url.split(/[?#]/)[0]));
    if (streams.length === c.streams.length) out.push(c);
    else if (streams.length || c.youtube) out.push({ ...c, streams });
  }
  return out;
}

// ------------------------------------------------------------------- search

/** Best first: names that start with the text, then names with a word that does, then the rest. */
export function search(catalog, query, limit = 300) {
  const q = (query || "").trim().toLowerCase();
  if (!q) return [];
  const starts = [], words = [], contains = [];
  for (const c of catalog.channels) {
    const i = c.key.indexOf(q);
    if (i === 0) starts.push(c); else if (i > 0 && c.key.includes(` ${q}`)) words.push(c); else if (i > 0) contains.push(c);
    if (starts.length >= limit) break;
  }
  return [...starts, ...words, ...contains].slice(0, limit);
}

// --------------------------------------------------------------- link choice

export const DEAD = 0, SLOW = 1, UNKNOWN = 600;

/** Reads a playlist's text: its tallest picture, UNKNOWN if it doesn't say, DEAD if it is an error page. */
export function scoreOf(text) {
  let re;
  if (text.includes("#EXTM3U")) re = /RESOLUTION=\d+x(\d+)/g;
  else if (text.includes("<MPD")) re = /\bheight="(\d+)"/g;
  else if (/<html/i.test(text)) return DEAD;
  else return UNKNOWN;
  let best = 0;
  for (const m of text.matchAll(re)) best = Math.max(best, Number(m[1]) || 0);
  return best ? Math.max(best, SLOW + 1) : UNKNOWN;
}

/** Highest score first; equal scores keep the list's own order. */
export function order(streams, scores) {
  return streams.map((s, i) => i).sort((a, b) => scores[b] - scores[a] || a - b).map((i) => streams[i]);
}
