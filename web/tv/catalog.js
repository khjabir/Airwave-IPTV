// Turns the raw iptv-org lists into the catalogue the screens show.
// This is the same logic as the Android app's CatalogBuilder.kt; keep the two in step.
// It has no browser dependencies, so it also runs under Node for the tests.

export const MALAYALAM = "Malayalam";
export const INDIA = "IN";
const ENGLISH = "English";
const MAX_BACKUPS = 4;

export const SECTION_WORLD = "around the world";
/** iptv-org's name for the adult category, and how the app shows it. */
export const ADULT = "XXX";
export const ADULT_TITLE = "Adult (18+)";
export const ADULT_KEY = `cat:${ADULT}`;
/** Stands for "channels without a category" in the list of hidden categories. */
export const NO_CATEGORY = "";
/** The project's own starting point: Malayalam on top, then India. */
export const DEFAULT_TASTE = Object.freeze({ language: "Malayalam", country: "IN", hiddenChannels: [], hiddenCategories: [] });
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
    } else if (line.startsWith("#EXTGRP:")) {
      if (attrs && !attrs["group-title"]) attrs["group-title"] = line.slice(8).trim();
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
  const plain = line.indexOf(",");
  if (i < 0 || (plain >= 0 && plain < i)) return plain < 0 ? "" : line.slice(plain + 1).trim(); // "#EXTINF:-1,Name": nothing but a name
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
  // adult: for viewers aged 18 or over; listed only in the Adult category, behind its warning
  return { youtube: null, ...fields, key: fields.name.toLowerCase(), adult: fields.categories.some((c) => c.toUpperCase() === ADULT) };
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
  // Channels the playlist leaves out although the stream file still carries them: listed all the same.
  const listed = new Set(main.map((e) => e.id.split("@")[0]));
  for (const [key, list] of backups) {
    const base = key.split("@")[0];
    if (listed.has(base)) continue;
    const fresh = list.filter((r) => !seenUrls.has(r.url) && seenUrls.add(r.url));
    if (!fresh.length || seenIds.has(key)) continue;
    seenIds.add(key);
    out.push(channel({
      id: key, name: cleanName(fresh[0].title || "") || base, logo: null, country: countryOf(key), categories: [], languages: [],
      geo: has(fresh[0], "geo-blocked"), part: has(fresh[0], "not 24/7"),
      streams: fresh.slice(0, MAX_BACKUPS + 1).map(stream),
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
  return { channels, hidden: new Set(strings(root.hidden)), adult: new Set(strings(root.adult)) };
}

/** Lays extra_channels.json over the list: hides, amends, then appends channels the list doesn't have. */
export function applyExtras(channels, extras) {
  const adult = extras && extras.adult ? extras.adult : new Set();
  if (!extras || (!extras.channels.length && !extras.hidden.size && !adult.size)) return channels;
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
    if (!result.adult && (adult.has(c.id) || adult.has(base))) result = channel({ ...result, categories: [ADULT] });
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
  Legislative: "Parliament and government", Public: "Public access", [ADULT]: "Adult",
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
const isNews = (c) => c.categories.includes("News");
const isDevotional = (c) => c.categories.includes("Religious");

const cmp = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
const byName = (a, b) => cmp(a.key, b.key);
const by = (rank, then) => (a, b) => rank(a) - rank(b) || then(a, b);
const byFocus = by(focusRank, byName);
const malayalamOrder = by((c) => {
  const i = MALAYALAM_FIRST.findIndex((p) => c.key.startsWith(p));
  return i < 0 || isNews(c) || isDevotional(c) ? MALAYALAM_FIRST.length : i;
}, byFocus);
const sorted = (list, order) => list.slice().sort(order);

/**
 * Builds every list the app shows. `taste` says which language and country Home opens on and what
 * is hidden; with the defaults that is Malayalam first, then India, then the world.
 */
export function organize(all, updatedAt = Date.now(), taste = DEFAULT_TASTE, own = []) {
  const language = taste.language || null, country = taste.country || null;
  const hiddenChannels = new Set(taste.hiddenChannels || []), hiddenCategories = new Set(taste.hiddenCategories || []);
  const shown = (category) => !hiddenCategories.has(category);
  // A channel goes when every category it is filed under has been hidden.
  const hiddenByCategory = (c) => (c.categories.length ? !c.categories.some(shown) : !shown(NO_CATEGORY));
  const kept = all.filter((c) => !hiddenChannels.has(c.id));
  const mine = own.map(([list, theirs]) => [list, theirs.filter((c) => !hiddenChannels.has(c.id))]); // the viewer's own playlists
  const adult = shown(ADULT) ? sorted([...kept, ...mine.flatMap(([, l]) => l)].filter((c) => c.adult), byName) : [];
  const channels = sorted(kept.filter((c) => !c.adult && !hiddenByCategory(c)), byName);

  const speaksHome = (c) => language !== null && c.languages.includes(language);
  const isLocal = (c) => country !== null && c.country === country;
  const localThenFocus = by((c) => (isLocal(c) ? 0 : 1), byFocus);
  // The home language, then the home country, then English, then everyone else.
  const closeToHome = by((c) => (speaksHome(c) ? 0 : isLocal(c) ? 1 : c.languages.includes(ENGLISH) ? 2 : 3), byName);
  const group = (key, title, list, extra = {}) => ({ key, title, channels: list, badge: null, section: null, preview: 24, adult: false, ...extra });

  const home = [];
  // The viewer's own playlists first, in the order they were added and their channels in the playlist's order.
  const owned = [];
  for (const [list, theirs] of mine) {
    const fit = theirs.filter((c) => !c.adult);
    if (!fit.length) continue;
    home.push(group(`own:${list.id}`, list.name, fit));
    owned.push(group(`own:${list.id}`, list.name, fit));
    const inside = new Map();
    for (const c of fit) { const g = c.categories[0] || ""; (inside.get(g) || inside.set(g, []).get(g)).push(c); }
    if (inside.size > 1) for (const [name, channelsIn] of inside) if (name) owned.push(group(`own:${list.id}:${name}`, name, channelsIn, { section: list.name }));
  }
  const row = (key, title, list, section = null, preview = 24) => { if (list.length) home.push(group(`home:${key}`, title, list, { section, preview })); };

  // 1. The home language, entertainment first.
  if (language !== null) {
    const spoken = channels.filter(speaksHome);
    row("lang", language, sorted(spoken.filter((c) => !isNews(c) && !isDevotional(c)), language === MALAYALAM ? malayalamOrder : byFocus), null, 60);
    if (shown("News")) row("lang-news", `${language} news`, spoken.filter(isNews));
    if (shown("Religious")) row("lang-devotional", `${language} devotional`, spoken.filter((c) => isDevotional(c) && !isNews(c)));
  }

  // 2. The rest of the home country.
  const local = channels.filter(isLocal);
  const counts = new Map();
  for (const c of local) for (const l of c.languages) counts.set(l, (counts.get(l) || 0) + 1);
  const localLanguages = [...counts].filter(([l, n]) => n >= 10 && l !== language && l !== ENGLISH).sort((a, b) => b[1] - a[1]).map(([l]) => l);
  if (country !== null) {
    const section = `from ${countryName(country)}`;
    if (shown("Movies")) row("country-movies", "Movies", sorted(local.filter((c) => c.categories.includes("Movies")), closeToHome), section);
    if (shown("Music")) row("country-music", "Music", sorted(local.filter((c) => c.categories.includes("Music")), closeToHome), section);
    row("country-entertainment", "Entertainment", sorted(local.filter((c) => c.categories.some((x) => ENTERTAINMENT_SET.has(x) && shown(x))), closeToHome), section);
    for (const l of localLanguages) row(`lang:${l}`, l, sorted(channels.filter((c) => c.languages.includes(l)), localThenFocus));
    if (shown("News")) row("country-news", "News", sorted(local.filter(isNews), closeToHome), section);
    if (shown("Religious")) row("country-devotional", "Devotional", sorted(local.filter(isDevotional), closeToHome), section);
    row("country-all", "Every channel", sorted(local, byFocus), section);
  }

  // 3. Everything else, by category.
  const categoryNames = new Set(channels.flatMap((c) => c.categories));
  const orderedCategories = [...CATEGORY_ORDER.filter((c) => categoryNames.has(c)), ...[...categoryNames].filter((c) => !CATEGORY_ORDER.includes(c)).sort()].filter(shown);
  const abroad = country !== null ? channels.filter((c) => !isLocal(c)) : channels;
  const world = country !== null ? SECTION_WORLD : null;
  for (const category of orderedCategories) {
    row(`cat:${category}`, categoryTitle(category), sorted(abroad.filter((c) => c.categories.includes(category)), closeToHome), world);
  }
  row("uncategorised", UNCATEGORISED, sorted(abroad.filter((c) => !c.categories.length), closeToHome), world);

  // Browse: every category, language and country, each with the home language and country first.
  const categories = orderedCategories.map((category) =>
    group(`cat:${category}`, categoryTitle(category), sorted(channels.filter((c) => c.categories.includes(category)), closeToHome)));
  const loose = channels.filter((c) => !c.categories.length);
  if (loose.length) categories.push(group("cat:", UNCATEGORISED, sorted(loose, closeToHome)));
  // Adult channels sit last and apart: this is the only list they are in.
  if (adult.length) categories.push(group(ADULT_KEY, ADULT_TITLE, adult, { adult: true }));

  const byLanguage = new Map();
  for (const c of channels) for (const l of c.languages) (byLanguage.get(l) || byLanguage.set(l, []).get(l)).push(c);
  const tier = (l) => (l === language ? 0 : localLanguages.includes(l) ? 1 : 2);
  const languages = [...byLanguage.keys()].sort((a, b) =>
    tier(a) - tier(b) || localLanguages.indexOf(a) - localLanguages.indexOf(b) || byLanguage.get(b).length - byLanguage.get(a).length || cmp(a, b))
    .map((l) => group(`lang:${l}`, l, sorted(byLanguage.get(l), localThenFocus)));

  const byCountry = new Map();
  for (const c of channels) (byCountry.get(c.country) || byCountry.set(c.country, []).get(c.country)).push(c);
  const place = (g) => (country !== null && g.key === `country:${country}` ? 0 : g.key === "country:" ? 2 : 1);
  const countries = [...byCountry].map(([code, list]) => group(`country:${code}`, countryName(code), sorted(list, byFocus), { badge: flag(code) }))
    .sort((a, b) => place(a) - place(b) || cmp(a.title, b.title));

  const everything = owned.length ? sorted([...channels, ...mine.flatMap(([, l]) => l.filter((c) => !c.adult))], byName) : channels;
  const byId = new Map([...everything, ...adult].map((c) => [c.id, c]));
  const groups = new Map([...owned, ...home, ...categories, ...languages, ...countries].map((g) => [g.key, g]));
  return {
    channels: everything, adult, home, categories, languages, countries, own: owned, taste: { language, country }, updatedAt,
    channel: (id) => byId.get(id) || null,
    group: (key) => (key === "all" ? group("all", "All channels", everything) : groups.get(key) || null),
  };
}

/** Every category name in `all`, in display order, for the Settings list of what to hide. */
export function categoriesIn(all) {
  const names = new Set(all.flatMap((c) => c.categories).filter((c) => c.toUpperCase() !== ADULT));
  return [...CATEGORY_ORDER.filter((c) => names.has(c)), ...[...names].filter((c) => !CATEGORY_ORDER.includes(c)).sort()];
}

// ------------------------------------------------------------------ browser

/**
 * What a web page can try. Pages on https may not load plain-http video, and no browser plays DASH
 * by itself, so those links are left to the Android app. Nothing is dropped: a channel left with
 * no link a browser may use is kept and marked `web: false`, so the app can show it faint.
 */
export function forBrowser(channels, httpsOnly = true) {
  return channels.map((c) => {
    const streams = c.streams.filter((s) => (!httpsOnly || /^https:/i.test(s.url)) && !/\.mpd$/i.test(s.url.split(/[?#]/)[0]));
    if (streams.length === c.streams.length) return c;
    return { ...c, streams, web: streams.length > 0 || Boolean(c.youtube) };
  });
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
