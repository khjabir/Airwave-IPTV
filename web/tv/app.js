// Airwave IPTV in the browser: fetching the lists, the screens, and focus that works with a TV
// remote, a keyboard, a mouse or a finger. How channels are sorted lives in catalog.js.

import * as C from "./catalog.js";
import { Player } from "./player.js";
import * as Logo from "./logo.js";
import { REPO_URL, HEALTH_URL, GUIDE_URL } from "/assets/config.js";
import { Guide, loadFile, clockTime, onNow } from "./guide.js";
import { GuideView } from "./guideview.js";
import { Checker, candidates, answers, unmetered } from "./checker.js";
import { Reminders } from "./remind.js";
import { Pin, LENGTH as PIN_LENGTH } from "./pin.js";
import { linkOf, nameFrom, idOf, parseOwn } from "./own.js";
import { writeSetup, readSetup, setupLink, setupFromLink } from "./setup.js";
import { Welcome, KEY_WELCOMED, isFirstVisit } from "./welcome.js";
import { tr, useWords, tongue, TONGUES, languageName, countryName, dressPage } from "./words.js";

// The same three files the Android app reads. They are rebuilt by iptv-org, so the app follows them.
const SOURCES = {
  main: "https://iptv-org.github.io/iptv/index.m3u",
  languages: "https://iptv-org.github.io/iptv/index.language.m3u",
  streams: "https://iptv-org.github.io/api/streams.json",
  extras: "/tv/extra_channels.json",
};
const LISTS = "airwave-lists-v1";
const STALE_MS = 6 * 60 * 60_000;
const FRESH_ENOUGH_MS = 10 * 60_000; // a list checked this recently is the latest there is: one more channel that will not play is no reason to ask again
const KEY_CHECKED = "airwave.checked", KEY_FAV = "airwave.favourites", KEY_RECENT = "airwave.recents";
const KEY_TASTE = "airwave.taste", KEY_FAILED = "airwave.failed", KEY_HIDE = "airwave.hideBroken";
const KEY_HEALTH = "airwave.health";
const KEY_LOOK = "airwave.look", KEY_MOTION = "airwave.motion"; // read in index.html too, before the first paint
const KEY_LOGOS = "airwave.logos";
const KEY_GUIDE = "airwave.guide", KEY_WORDS = "airwave.words", KEY_LISTS = "airwave.lists", KEY_RESUME = "airwave.resume";
const KEY_EARLY = "airwave.checksEarly", KEY_DEAD = "airwave.dead";
const DEAD_FOR_MS = 24 * 60 * 60_000; // a channel only the background check found dead gets another chance sooner
const LOOKS = { // in the order Settings lists them; the first is the one a new visitor gets
  black: ["Pure black", "True black and flat. Easiest on an OLED screen, and the least work for an older TV."],
  glass: ["Glass", "Soft light behind see-through panels. The light takes its colour from the channel you are on."],
  backwater: ["Backwater", "The original: a teal evening."],
};
const FIRST_LOOK = "black";
const PAGE_COLOUR = { glass: "#06090d", black: "#000000", backwater: "#0a1c1f" };
const BROKEN_FOR_MS = 3 * 24 * 60 * 60_000; // a channel that failed gets another chance after three days
const HEALTH_FOR_MS = 3 * 24 * 60 * 60_000; // a nightly check older than this says nothing about today
const nativeHls = document.createElement("video").canPlayType("application/vnd.apple.mpegurl") !== "";
const MAX_RECENTS = 30;
const GRID_PAGE = 150;
const TABS = ["home", "guide", "browse", "favourites", "search", "settings"];
const HTTPS_ONLY = location.protocol === "https:";

const $ = (id) => document.getElementById(id);
const appEl = $("app"), rail = $("rail"), content = $("content"), playerEl = $("player");
const reducedMotion = matchMedia("(prefers-reduced-motion: reduce)");
const wide = matchMedia("(min-width: 900px)");
const looksLikeTv = /\b(smart-?tv|tizen|web0s|webos|bravia|aft[a-z]|crkey|googletv|android tv|hbbtv|netcast|viera)\b/i.test(navigator.userAgent) || /\bTV\b/.test(navigator.userAgent);

const state = {
  catalog: null, all: [], at: 0, error: null, refreshing: false,
  favourites: [], recents: [], keys: false, tab: "home", browse: "categories", query: "", listKey: null,
  taste: { ...C.DEFAULT_TASTE }, failed: {}, hideBroken: false,
  health: { dead: new Set(), refused: new Set(), at: null }, // from the nightly check, when there is one
  adultOpen: false, settingsPage: null, arranging: false, moving: null,
  look: FIRST_LOOK, motion: true, guide: true, words: "", resume: false, early: true,
  lists: [], own: new Map(), // the viewer's playlists, and what became of each: id -> { channels, at, problem }
  dead: {}, titles: new Map(), listShown: null, setup: null, due: null,
};
let favSet = new Set();
let installEvent = null;
let returnFocus = null;

// ------------------------------------------------------------------ helpers

function h(tag, props, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v == null || v === false) continue;
    if (k === "class") el.className = v;
    else if (k === "text") el.textContent = v;
    else if (k === "data") for (const [dk, dv] of Object.entries(v)) el.dataset[dk] = dv;
    else el.setAttribute(k, v === true ? "" : v);
  }
  el.append(...children.flat().filter((c) => c != null && c !== false));
  return el;
}

function icon(path) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24"); svg.setAttribute("aria-hidden", "true");
  const p = document.createElementNS("http://www.w3.org/2000/svg", "path");
  p.setAttribute("d", path); svg.append(p);
  return svg;
}
const ICON = {
  back: "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z",
  heart: "M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z",
  refresh: "M17.65 6.35A7.95 7.95 0 0 0 12 4a8 8 0 1 0 7.73 10h-2.08A6 6 0 1 1 12 6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z",
  search: "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z",
  download: "M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z",
};

const store = {
  get(key, fallback) { try { const v = localStorage.getItem(key); return v ? JSON.parse(v) : fallback; } catch { return fallback; } },
  set(key, value) { try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* private window: lives for this visit only */ } },
};

const pause = () => new Promise((resolve) => setTimeout(resolve, 0));
const count = (n) => (n === 1 ? tr("1 channel") : tr("{0} channels", n.toLocaleString("en")));

function formatWhen(time) {
  const minutes = Math.floor((Date.now() - time) / 60_000);
  if (minutes < 2) return tr("just now");
  if (minutes < 60) return tr("{0} minutes ago", minutes);
  if (minutes < 120) return tr("an hour ago");
  if (minutes < 24 * 60) return tr("{0} hours ago", Math.floor(minutes / 60));
  return tr("on {0}", new Date(time).toLocaleDateString(tongue(), { day: "numeric", month: "long" }));
}

function describe(c) {
  const out = [];
  if (c.categories.length) out.push(c.categories.slice(0, 2).map(categoryLabel).join(", "));
  if (c.languages.length) out.push(c.languages.slice(0, 2).map(languageName).join(", "));
  if (c.country) out.push([C.flag(c.country), countryName(c.country)].filter(Boolean).join(" "));
  return out;
}
/** Writes what is on under every card, touching only the ones whose programme changed. */
function paintTitles() {
  const now = state.guide ? guide.titles() : new Map();
  if (now.size === state.titles.size && [...now].every(([id, t]) => state.titles.get(id) === t)) return;
  state.titles = now;
  for (const el of document.querySelectorAll(".card")) if (el.channel) {
    const t = now.get(el.channel.id), line = el.querySelector(".on");
    if (t && line) { if (line.textContent !== t) line.textContent = t; } else if (t) el.append(h("span", { class: "on", text: t })); else if (line) line.remove();
  }
  const active = document.activeElement;
  if (state.catalog && current === screens.home) renderSpot(active && active.channel && screens.home.contains(active) ? active.channel : null);
}
const caution = (c) => (c.geo ? tr("May only play in its home country") : c.part ? tr("Not on air all day") : null);

// Lists are built with English titles, which also serve as their keys. These are the titles as shown.
const categoryLabel = (c) => tr(c === C.NO_CATEGORY ? C.UNCATEGORISED : c === C.ADULT ? C.ADULT_TITLE : C.categoryTitle(c));
const countryLabel = (code) => [C.flag(code), countryName(code)].filter(Boolean).join(" ");
function titleOf(g) {
  const k = g.key;
  if (k.startsWith("country:")) return countryName(k.slice(8));
  if (k.startsWith("own:")) return g.title; // named by the viewer or by the playlist
  if (k.startsWith("lang:") || k.startsWith("home:lang:") || k === "home:lang") return languageName(g.title);
  if (k === "home:lang-news") return tr("{0} news", languageName(g.title.replace(/ news$/, "")));
  if (k === "home:lang-devotional") return tr("{0} devotional", languageName(g.title.replace(/ devotional$/, "")));
  return tr(g.title);
}
function sectionOf(g) {
  if (!g.section || g.key.startsWith("own:")) return g.section;
  return g.section === C.SECTION_WORLD ? tr(g.section) : tr("from {0}", countryName(state.catalog.taste.country));
}

let toastTimer = 0;
function toast(text) {
  const el = $("toast");
  el.textContent = text; el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.hidden = true; }, 2400);
}

// ------------------------------------------------------- the channel lists

async function listCache() { try { return await caches.open(LISTS); } catch { return null; } }

async function readSaved(cache) {
  const out = { at: store.get(KEY_CHECKED, 0) };
  for (const [name, url] of Object.entries(SOURCES)) {
    try { const hit = cache && await cache.match(url); out[name] = hit ? await hit.text() : null; } catch { out[name] = null; }
  }
  return out;
}

async function save(cache, texts) {
  if (!cache) return;
  for (const [name, url] of Object.entries(SOURCES)) {
    try { if (texts[name] != null) await cache.put(url, new Response(texts[name])); } catch { /* storage full: the next visit downloads again */ }
  }
}

async function download(url) {
  // "no-cache" still lets the browser send If-None-Match, so an unchanged file costs a few hundred bytes.
  const response = await fetch(url, { cache: "no-cache", credentials: "omit" });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  return response.text();
}

/** Parses in steps with a breath between them, so the page stays responsive on slow devices. */
async function build(texts) {
  const main = C.parseM3u(texts.main);
  await pause();
  const languages = texts.languages ? C.languagesByUrl(C.parseM3u(texts.languages)) : new Map();
  await pause();
  let records = [];
  try { if (texts.streams) records = JSON.parse(texts.streams); } catch { /* optional file */ }
  let channels = C.merge(main, languages, Array.isArray(records) ? records : []);
  if (!channels.length) throw new Error("The channel list came back empty");
  try { if (texts.extras) channels = C.applyExtras(channels, C.parseExtras(texts.extras)); } catch { /* optional file */ }
  await pause();
  return { all: C.forBrowser(channels, HTTPS_ONLY), at: texts.at || Date.now() };
}

/** Fetches the lists again and rebuilds only if something in them changed. Returns "changed", "same" or "failed". */
async function refresh() {
  if (state.refreshing) return "busy";
  state.refreshing = true; renderSettings();
  loadOwn(true);
  let result = "same";
  try {
    const cache = await listCache();
    const old = await readSaved(cache);
    const [main, languages, streams, extras] = await Promise.all([
      download(SOURCES.main), // the one file the app cannot do without
      download(SOURCES.languages).catch(() => old.languages),
      download(SOURCES.streams).catch(() => old.streams),
      download(SOURCES.extras).catch(() => old.extras),
    ]);
    if (!main.includes("#EXTINF")) throw new Error("That wasn't a channel list");
    const at = Date.now();
    const changed = main !== old.main || languages !== old.languages || streams !== old.streams || extras !== old.extras;
    if (changed || !state.catalog) {
      const built = await build({ main, languages, streams, extras, at });
      await save(cache, { main, languages, streams, extras });
      store.set(KEY_CHECKED, at);
      state.error = null;
      apply(built);
      result = "changed";
    } else {
      store.set(KEY_CHECKED, at);
      state.catalog.updatedAt = at; state.at = at;
      state.error = null;
    }
  } catch (e) {
    result = "failed";
    state.error = state.catalog
      ? tr("Couldn't reach the channel list just now. Showing the copy saved on this device.")
      : tr("Couldn't fetch the channel list. Check the connection and try again.");
    if (!state.catalog) bootError();
  } finally {
    state.refreshing = false;
    renderSettings();
    const el = document.activeElement;
    renderSpot(el && el.channel && screens.home.contains(el) ? el.channel : null);
  }
  return result;
}

/** The list is on its way and there is nothing else to look at. */
const bootWait = () => $("boot")?.replaceChildren(h("div", { class: "spinner" }), h("p", { text: tr("Fetching the channel list") }));

/** There is something to show: the splash dissolves over it. Everything beneath can be used already. */
function endSplash() {
  const el = $("splash");
  if (!el || el.classList.contains("gone")) return;
  el.classList.add("gone");
  el.removeAttribute("role"); el.setAttribute("aria-hidden", "true");
  if (reducedMotion.matches || !state.motion) el.remove(); else setTimeout(() => el.remove(), 600);
}

function bootError() {
  endSplash();
  const again = h("button", { class: "pill", data: { focus: "", act: "refresh" }, type: "button" }, icon(ICON.refresh), tr("Try again"));
  $("boot").replaceChildren(h("h2", { class: "heading", text: tr("No channel list yet") }), h("p", { text: state.error }), again);
  if (state.keys && !welcome.open) focus(again);
}

// ----------------------------------------------------------- user's lists

function loadUser() {
  const ids = (v) => (Array.isArray(v) ? v.filter((x) => typeof x === "string") : []);
  state.favourites = ids(store.get(KEY_FAV, []));
  state.recents = ids(store.get(KEY_RECENT, []));
  favSet = new Set(state.favourites);
  const saved = store.get(KEY_TASTE, null) || {};
  const text = (v, fallback) => (v === null ? null : typeof v === "string" && v ? v : fallback); // null means "chose none"
  state.taste = {
    language: text(saved.language, C.DEFAULT_TASTE.language), country: text(saved.country, C.DEFAULT_TASTE.country),
    hiddenChannels: ids(saved.hiddenChannels), hiddenCategories: ids(saved.hiddenCategories),
  };
  const cutoff = Date.now() - BROKEN_FOR_MS;
  state.failed = {};
  for (const [id, at] of Object.entries(store.get(KEY_FAILED, {}) || {})) if (typeof at === "number" && at > cutoff) state.failed[id] = at;
  state.hideBroken = store.get(KEY_HIDE, false) === true;
  const look = store.get(KEY_LOOK, null);
  state.look = Object.hasOwn(LOOKS, look) ? look : FIRST_LOOK;
  state.motion = store.get(KEY_MOTION, true) !== false;
  state.guide = store.get(KEY_GUIDE, true) !== false;
  state.words = store.get(KEY_WORDS, "") || "";
  state.resume = store.get(KEY_RESUME, false) === true;
  state.early = store.get(KEY_EARLY, true) !== false;
  state.lists = (Array.isArray(store.get(KEY_LISTS, [])) ? store.get(KEY_LISTS, []) : []).filter((l) => l && typeof l.id === "string" && linkOf(l.url));
  state.dead = {};
  for (const [id, at] of Object.entries(store.get(KEY_DEAD, {}) || {})) if (typeof at === "number" && at > Date.now() - DEAD_FOR_MS) state.dead[id] = at;
  dress();
}

// ------------------------------------------------------------ look, light

const root = document.documentElement;
const lights = [...document.querySelectorAll(".light")];
let lit = -1, lightColour = null, lightTimer = 0;

/** Puts the chosen look and the amount of movement on the page. */
function dress() {
  root.dataset.look = state.look;
  if (state.motion) delete root.dataset.motion; else root.dataset.motion = "less";
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", PAGE_COLOUR[state.look]);
  if (state.look === "glass" && lit < 0) light(null, true);
}
const moves = () => state.motion && !reducedMotion.matches;

/**
 * Glass: turns the light behind the page to a channel's colour, or back to its own with null.
 * The colour is painted on the idle one of two sheets, which then fades in over the other. While
 * the highlight is travelling, nothing is painted: the light follows once it rests.
 */
function light(colour, now = false) {
  if (state.look !== "glass" || lights.length < 2) return;
  clearTimeout(lightTimer);
  const turn = () => {
    if (colour === lightColour && lit >= 0) return;
    lightColour = colour;
    const next = lit === 0 ? 1 : 0;
    if (colour) {
      const [r, g, b] = colour;
      lights[next].style.setProperty("--c1", `rgba(${r}, ${g}, ${b}, 0.5)`);
      lights[next].style.setProperty("--c2", `rgba(${r}, ${g}, ${b}, 0.14)`);
    } else {
      lights[next].style.removeProperty("--c1"); lights[next].style.removeProperty("--c2");
    }
    lights[next].classList.add("on");
    if (lit >= 0) lights[lit].classList.remove("on");
    lit = next;
  };
  if (now) turn(); else lightTimer = setTimeout(turn, 140);
}

/** A channel's colour for the light: its plate's own hue, brought to an even strength. */
function lightOf(c) {
  const hex = tint(c.name), r = parseInt(hex.slice(1, 3), 16) / 255, g = parseInt(hex.slice(3, 5), 16) / 255, b = parseInt(hex.slice(5, 7), 16) / 255;
  const max = Math.max(r, g, b), min = Math.min(r, g, b), d = max - min;
  let hue = 0;
  if (d) hue = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  hue = (hue * 60 + 360) % 360;
  const sat = Math.min(0.85, Math.max(0.55, max ? d / max : 0)), val = 0.82; // as on Android: no channel floods the page, none vanishes
  const f = (n) => { const k = (n + hue / 60) % 6; return Math.round(255 * (val - val * sat * Math.max(0, Math.min(k, 4 - k, 1)))); };
  return [f(5), f(3), f(1)];
}
const channelsOf = (ids) => ids.map((id) => state.catalog.channel(id)).filter(Boolean);

/**
 * Won't play here, as far as is known: no link a browser may use, failed on this device in the
 * last three days, or the nightly check found it dead (or closed to browsers without a player of their own).
 */
const isBroken = (c) => c.web === false || state.failed[c.id] !== undefined || state.dead[c.id] !== undefined || state.health.dead.has(c.id) || (!nativeHls && state.health.refused.has(c.id));

/** What the lists are built around. Channels that won't play are only left out when asked, and never a favourite. */
/** Takes in a nightly check's result, unless it is too old to mean anything. */
function useHealth(data) {
  if (!data || typeof data.at !== "number" || Date.now() - data.at > HEALTH_FOR_MS) return false;
  const ids = (list) => new Set(Array.isArray(list) ? list.filter((id) => typeof id === "string") : []);
  state.health = { dead: ids(data.dead), refused: ids(data.refused), at: data.at };
  return true;
}

/** Asks for last night's check. A project copy without the nightly job simply has none. */
async function loadHealth() {
  try {
    const response = await fetch(HEALTH_URL, { credentials: "omit" });
    if (!response.ok) return;
    const data = await response.json();
    const slim = { at: data.at, dead: data.dead, refused: data.refused };
    if (!useHealth(slim)) return;
    store.set(KEY_HEALTH, slim);
    if (state.catalog) reorganize(); // cards turn faint, or leave, as the viewer chose
  } catch { /* offline, or no check published */ }
}

function effectiveTaste() {
  if (!state.hideBroken) return state.taste;
  const gone = everyChannel().filter((c) => isBroken(c) && !favSet.has(c.id)).map((c) => c.id);
  return { ...state.taste, hiddenChannels: [...state.taste.hiddenChannels, ...gone] };
}

function setTaste(change) {
  state.taste = { ...state.taste, ...change };
  store.set(KEY_TASTE, state.taste);
  reorganize();
}

function paintFaint(id) {
  for (const el of document.querySelectorAll(".card")) if (el.channel && el.channel.id === id) el.classList.toggle("faint", isBroken(el.channel));
}

function markFailed(c) {
  state.failed[c.id] = Date.now();
  store.set(KEY_FAILED, state.failed);
  paintFaint(c.id);
  if (state.hideBroken) reorganize(); else keepingFocus(renderSettings); // Settings counts them
}

function markWorking(c) {
  if (state.failed[c.id] === undefined && state.dead[c.id] === undefined) return;
  delete state.failed[c.id]; delete state.dead[c.id];
  store.set(KEY_FAILED, state.failed); store.set(KEY_DEAD, state.dead);
  paintFaint(c.id);
  if (state.hideBroken) reorganize(); else keepingFocus(renderSettings);
}

function hideChannel(c) {
  toast(tr("{0} is hidden. Settings can bring it back.", c.name));
  setTaste({ hiddenChannels: [...new Set([...state.taste.hiddenChannels, c.id])] });
}

function toggleFavourite(c) {
  if (c.adult) { toast(tr("Adult channels are kept out of Favourites")); return false; }
  const at = state.favourites.indexOf(c.id);
  const added = at < 0;
  if (added) state.favourites.unshift(c.id); else state.favourites.splice(at, 1);
  favSet = new Set(state.favourites);
  store.set(KEY_FAV, state.favourites);
  for (const el of document.querySelectorAll(".card")) if (el.channel && el.channel.id === c.id) { el.classList.toggle("fav", added); el.classList.toggle("just", added); }
  toast(added ? tr("Added to Favourites") : tr("Removed from Favourites"));
  if (state.hideBroken && isBroken(c)) reorganize(); // a favourite is never hidden, so the lists change
  else keepingFocus(() => { renderUserRows(); renderFavourites(); if (state.listKey === "fav") renderList(true); });
  return added;
}

/** Moves a favourite `by` places along the list and keeps the highlight on it. */
function moveFavourite(id, by) {
  const from = state.favourites.indexOf(id);
  if (from < 0) return;
  const to = Math.max(0, Math.min(state.favourites.length - 1, from + by));
  if (to === from) return;
  state.favourites.splice(to, 0, state.favourites.splice(from, 1)[0]);
  store.set(KEY_FAV, state.favourites);
  renderUserRows(); renderFavourites();
  focusFavourite(id);
}

function focusFavourite(id) {
  const el = [...screens.favourites.querySelectorAll(".card")].find((c) => c.dataset.id === id);
  if (el && state.keys) focus(el);
}

/** In arranging: a press picks a channel up, the next press puts it down. */
function arrangeTap(c) {
  const held = state.moving;
  if (held === null) state.moving = c.id;
  else if (held === c.id || state.keys) state.moving = null; // with keys the arrows did the moving
  else { state.moving = null; moveFavourite(held, state.favourites.indexOf(c.id) - state.favourites.indexOf(held)); }
  renderFavourites();
  focusFavourite(held !== null && !state.keys ? held : c.id);
}

function remember(c) {
  markWorking(c);
  if (c.adult) return; // adult channels leave no trace on Home
  state.recents = [c.id, ...state.recents.filter((id) => id !== c.id)].slice(0, MAX_RECENTS);
  store.set(KEY_RECENT, state.recents);
  renderUserRows(); renderFavourites();
}

function clearRecents() {
  state.recents = [];
  store.set(KEY_RECENT, state.recents);
  keepingFocus(() => { renderUserRows(); renderFavourites(); renderSettings(); });
  toast(tr("Watch again is empty"));
}

// ------------------------------------------------------------------ pieces

const TINTS = ["#1b4a4d", "#5c3a1c", "#472741", "#27406a", "#33492a", "#5c2f27", "#3b3364", "#1b523b"]; // deep enough to sit among the dark tiles logos get
function tint(name) { let n = 0; for (const ch of name) n = (n * 31 + ch.codePointAt(0)) >>> 0; return TINTS[n % TINTS.length]; }
function initialsOf(name) {
  const words = name.split(/[^\p{L}\p{N}]+/u).filter(Boolean);
  const letters = words.length > 1 ? [...words[0]][0] + [...words[1]][0] : [...(words[0] || "?")].slice(0, 2).join("");
  return letters.toUpperCase();
}

// A tile is dark in every look, and a logo is made to sit on it: one with dark lettering has it
// turned light, one drawn on white paper loses the paper, one with a dark ground of its own lends
// that to the whole tile. The rules are in logo.js. They need the logo's pixels, which a page may
// only read from hosts that allow it; from anywhere else a logo is shown as it comes.
//
// The reading is done by a worker (logo-worker.js), off this thread, so it never costs a frame.
// A browser that cannot do that does it here instead, one logo at a time when nothing else is going on.
const dressed = new Map();    // a logo's address -> what was found, and the redrawn picture if it needed one
const DRESSED_MOST = 900;
const WORK = devicePixelRatio > 1.5 && !root.classList.contains("lite") ? [360, 204] : [256, 144]; // a logo is never drawn larger than this on a tile
const refused = new Map();    // host -> how often its pictures could not be read after all
let screenTurn = 0;           // goes up with every change of screen: what was last used before it is no longer on show
const whenIdle = window.requestIdleCallback ? (fn) => requestIdleCallback(fn, { timeout: 1200 }) : (fn) => setTimeout(fn, 60);

const hosts = new Map();      // a logo's address -> its host if that host lets pages read its pictures, else null (worked out once: lists are redrawn often)
function readableHost(url) {
  let host = hosts.get(url);
  if (host === undefined) { host = Logo.readable(url) ? new URL(url).hostname : null; hosts.set(url, host); }
  return host !== null && (refused.get(host) || 0) < 2 ? host : null;
}
const fit = (img) => { const k = Math.min(1, WORK[0] / img.naturalWidth, WORK[1] / img.naturalHeight); return [Math.max(1, Math.round(img.naturalWidth * k)), Math.max(1, Math.round(img.naturalHeight * k))]; };

/** Puts what is known about a logo on its tile, and lets the logo be seen. */
function wear(el, entry) {
  if (entry.kind === "own") el.style.background = entry.ground;
  else if (entry.kind === "inset") el.classList.add("inset");
}
function unveil(img, el, entry) {
  wear(el, entry);
  const show = () => img.classList.remove("unread");
  if (entry.src) { img.onload = show; img.src = entry.src; } else show();
}

function keep(url, entry) {
  dressed.set(url, entry);
  if (dressed.size <= DRESSED_MOST) return;
  for (const [key, old] of dressed) { // oldest first; whatever the present screen uses stays
    if (dressed.size <= DRESSED_MOST * 0.75) break;
    if (old.turn === screenTurn || old.waiting) continue;
    if (old.src) URL.revokeObjectURL(old.src);
    dressed.delete(key);
  }
}

// What was found is kept between visits, under a short tag for each address: most logos need
// nothing done, and next time those are simply shown, with no reading and nothing to wait for.
const verdicts = store.get(KEY_LOGOS, null) || {}; // tag -> "p" plain, "i" a small card, "o" + colour: a ground of its own, "d" has to be redrawn
let verdictsDirty = 0;
function tagOf(url) { let n = 2166136261; for (let i = 0; i < url.length; i++) { n ^= url.charCodeAt(i); n = Math.imul(n, 16777619); } return (n >>> 0).toString(36); }
function note(url, kind, ground) {
  verdicts[tagOf(url)] = kind === "plain" ? "p" : kind === "inset" ? "i" : kind === "own" ? `o${ground}` : "d";
  if (!verdictsDirty) verdictsDirty = setTimeout(saveVerdicts, 12000); // (written down now and then, and when the page is left)
}
function saveVerdicts() {
  clearTimeout(verdictsDirty); verdictsDirty = 0;
  const keys = Object.keys(verdicts);
  if (keys.length > 6000) for (const key of keys.slice(0, keys.length - 4500)) delete verdicts[key]; // the oldest go
  store.set(KEY_LOGOS, verdicts);
}
addEventListener("pagehide", () => { if (verdictsDirty) saveVerdicts(); });
function recalled(url) {
  const code = verdicts[tagOf(url)];
  if (!code || code === "d") return null;
  const entry = { kind: code === "p" ? "plain" : code === "i" ? "inset" : "own", ground: code[0] === "o" ? code.slice(1) : null, src: null, waiting: null, turn: screenTurn, url };
  keep(url, entry);
  return entry;
}

/** The answer for a logo has come: every tile waiting for it gets it. `sure` when it was really read. */
function settle(entry, kind, ground, blob, sure = false) {
  entry.kind = kind; entry.ground = ground;
  if (sure) note(entry.url, kind, ground);
  if (blob) entry.src = URL.createObjectURL(blob);
  const waiting = entry.waiting; entry.waiting = null;
  for (const [img, el] of waiting) unveil(img, el, entry);
}

// ---- the worker, where there can be one
// A logo is handed over as soon as it has arrived, so the worker never waits on this thread.
// It takes them in order, or newest first when it has fallen well behind (see logo-worker.js).
const asks = new Map();       // number -> a logo the worker is looking at
const queued = [];            // [img, entry]: asked about before the worker said whether it can do the work
let lastAsk = 0, helper = null, helperReady = false;
function ask(img, entry) {
  if (!helperReady) { queued.push([img, entry]); return; }
  const [w, h] = fit(img), id = ++lastAsk;
  asks.set(id, entry);
  helper.postMessage({ id, url: img.currentSrc || img.src, w, h }); // (only the address goes: the worker unpacks the picture itself, from the copy the browser already holds)
}
function withoutHelper() {
  if (helper) helper.terminate();
  helper = null; helperReady = false;
  for (const entry of asks.values()) if (entry.waiting) settle(entry, "plain", null, null); // (what it was asked is lost with it: those are shown as they came)
  asks.clear();
  for (const [img, entry] of queued.splice(0)) readHere(img, entry);
}
try {
  if (window.Worker && window.OffscreenCanvas && window.createImageBitmap) {
    helper = new Worker(new URL("./logo-worker.js", import.meta.url), { type: "module" });
    helper.onerror = withoutHelper;
    helper.onmessage = ({ data }) => {
      if ("ready" in data) {
        if (!data.ready) return withoutHelper();
        helperReady = true;
        for (const [img, entry] of queued.splice(0)) ask(img, entry);
        return;
      }
      for (const one of data.answers) {
        const entry = asks.get(one.id);
        asks.delete(one.id);
        if (entry && entry.waiting) settle(entry, one.kind, one.ground, one.blob, one.sure);
      }
    };
  }
} catch { helper = null; }

// ---- and here, where there cannot
const hereJobs = [];
let hereBusy = false, workCanvas = null, workContext = null;
function readHere(img, entry) { hereJobs.push([img, entry]); if (!hereBusy) { hereBusy = true; whenIdle(readOneHere); } }
function readOneHere() {
  const [img, entry] = hereJobs.shift();
  if (entry.waiting) {
    let kind = "plain", ground = null, pending = false;
    try {
      const [w, h] = fit(img);
      if (!workCanvas) { workCanvas = document.createElement("canvas"); workContext = workCanvas.getContext("2d", { willReadFrequently: true }); }
      workCanvas.width = w; workCanvas.height = h;
      workContext.drawImage(img, 0, 0, w, h);
      const data = workContext.getImageData(0, 0, w, h), verdict = Logo.read(data.data, w, h);
      kind = verdict.kind;
      if (kind === "own") ground = Logo.cssOf(verdict.ground);
      if (kind === "ink" || kind === "paper") {
        Logo.dress(data.data, w, h, verdict);
        workContext.putImageData(data, 0, 0);
        pending = true;
        workCanvas.toBlob((blob) => settle(entry, kind, null, blob, true), "image/png"); // (the picture is taken now; only the packing happens later)
      }
      if (!pending) settle(entry, kind, ground, null, true);
    } catch { if (!pending) settle(entry, "plain", null, null); }
  }
  if (hereJobs.length) whenIdle(readOneHere); else hereBusy = false;
}

/** A logo has arrived and has not been looked at: asks about it once, however many tiles show it. */
function readLogo(img, el, url) {
  let entry = dressed.get(url);
  if (!entry) {
    entry = { kind: "plain", ground: null, src: null, waiting: [], turn: screenTurn, url };
    keep(url, entry);
    if (helper) ask(img, entry); else readHere(img, entry);
  }
  entry.turn = screenTurn;
  if (entry.waiting) entry.waiting.push([img, el]); else unveil(img, el, entry);
}

/**
 * The channel's logo on its tile, or its initials when there is no logo or it fails to load.
 * With `later`, the logo is not fetched yet: whoever asked calls wake() when the card nears the view.
 */
function plate(c, later = false) {
  const el = h("span", { class: "plate" });
  const heart = h("span", { class: "heart" }, icon(ICON.heart));
  const initials = () => { el.classList.add("initials"); el.classList.remove("inset", "as-is"); el.style.background = tint(c.name); el.replaceChildren(initialsOf(c.name), heart); };
  if (c.logo) {
    const img = h("img", { alt: "", decoding: "async", referrerpolicy: "no-referrer" });
    const host = readableHost(c.logo), known = dressed.get(c.logo) || (host && recalled(c.logo));
    let src = c.logo;
    img.onerror = initials;
    if (known && !known.waiting) { // seen before: nothing to read again
      known.turn = screenTurn; wear(el, known);
      if (known.src) src = known.src; else if (host) img.crossOrigin = "anonymous"; // (asked for as before, so the browser's own copy is used)
    } else if (host) {
      img.crossOrigin = "anonymous"; // asks the host for leave to read the pixels
      img.classList.add("unread");   // out of sight until it has been read, so it never shows one way and then another
      img.onload = () => { img.onload = null; readLogo(img, el, c.logo); };
      img.onerror = () => { // refused, or not there at all: asked for again the plain way, which says which it was
        img.removeAttribute("crossorigin"); img.classList.remove("unread"); el.classList.add("as-is");
        img.onload = () => { img.onload = null; refused.set(host, (refused.get(host) || 0) + 1); };
        img.onerror = initials;
        img.src = c.logo;
      };
    } else el.classList.add("as-is");
    if (later) img.dataset.src = src; else { img.loading = "lazy"; img.src = src; }
    el.append(img, heart);
  } else initials();
  return el;
}

function card(c, later = false) {
  const el = h("button", { class: ["card", favSet.has(c.id) && "fav", isBroken(c) && "faint"].filter(Boolean).join(" "), type: "button", title: c.name, data: { focus: "", id: c.id } },
    plate(c, later), h("span", { class: "name", text: c.name }));
  const on = state.titles.get(c.id);
  if (on) el.append(h("span", { class: "on", text: on }));
  el.channel = c;
  return el;
}

// The browser's own lazy loading keeps watch on every logo it has not fetched yet, every frame.
// On Home that is a thousand watches for logos mostly far out of sight. Rows are watched instead,
// a few dozen of them, and a row fetches the logos near its visible stretch when it comes near.
const rowWatcher = "IntersectionObserver" in window ? new IntersectionObserver((entries) => {
  for (const e of entries) if (e.isIntersecting) { rowWatcher.unobserve(e.target); wake(e.target.querySelector(".track")); }
}, { rootMargin: "60% 0px" }) : null;

/** Fetches the logos of a row's cards that are in view or about to be, and keeps up as the row scrolls. */
function wake(track) {
  if (!track) return;
  const pending = () => track.querySelectorAll("img[data-src]");
  const load = () => {
    const edge = track.scrollLeft + track.clientWidth * 2;
    let left = 0;
    for (const img of pending()) {
      const el = img.closest(".card");
      if (el && el.offsetLeft > edge) { left++; continue; }
      img.src = img.dataset.src; delete img.dataset.src;
    }
    return left;
  };
  if (load() === 0) return;
  let queued = false;
  const onScroll = () => {
    if (queued) return;
    queued = true;
    requestAnimationFrame(() => { queued = false; if (load() === 0) track.removeEventListener("scroll", onScroll); });
  };
  track.addEventListener("scroll", onScroll, { passive: true });
}

function moreCard(group) {
  return h("button", { class: "card more", type: "button", data: { focus: "", go: `#/list/${encodeURIComponent(group.key)}` } },
    h("span", { class: "plate" }, tr("See all"), h("small", { text: count(group.channels.length) })), h("span", { class: "name", text: titleOf(group) }));
}

/** One horizontal row. Cards are added by fill(), so a long Home can appear before all of it is built. */
function row(group) {
  const list = group.channels, shown = list.slice(0, group.preview || 24);
  const track = h("div", { class: "track", data: { group: "" } });
  track.queue = list;
  const more = list.length > shown.length;
  const el = h("section", { class: "row", data: { key: group.key } },
    h("div", { class: "row-head" },
      h("h2", { class: "title", text: titleOf(group) }),
      group.section && h("span", { class: "dim", text: sectionOf(group) }),
      more ? h("a", { class: "faint", href: `#/list/${encodeURIComponent(group.key)}`, text: tr("See all {0}", list.length.toLocaleString("en")) })
        : h("span", { class: "faint", text: String(list.length) })),
    track);
  el.fill = () => {
    el.fill = null;
    track.append(...shown.map((c) => card(c, Boolean(rowWatcher))));
    if (more) track.append(moreCard(group));
    if (rowWatcher) rowWatcher.observe(el);
  };
  return el;
}

/** A grid that grows as you reach its end, so a list of thousands opens at once. */
function grid(list, key) {
  const el = h("div", { class: "grid", data: { key } });
  el.queue = list;
  let shown = 0, watcher = null;
  const sentinel = h("div", { class: "grid-title", style: "height:1px" });
  el.append(sentinel);
  el.grow = () => {
    if (shown >= list.length) return false;
    const next = list.slice(shown, shown + GRID_PAGE).map((c) => card(c)); // (not map(card): the place in the list would be taken for "later", and the logo never fetched)
    shown += next.length;
    sentinel.before(...next);
    if (shown >= list.length) { sentinel.remove(); if (watcher) watcher.disconnect(); }
    return true;
  };
  el.grow();
  if (shown < list.length) {
    requestAnimationFrame(() => { // once it is on the page, so it can watch its own scrolling screen
      if (!sentinel.isConnected) return;
      watcher = new IntersectionObserver((entries) => { if (entries.some((e) => e.isIntersecting)) el.grow(); }, { root: el.closest(".screen"), rootMargin: "900px" });
      watcher.observe(sentinel);
    });
  }
  return el;
}

const notice = (title, text, ...more) => h("div", { class: "notice" }, h("h2", { class: "heading", text: title }), h("p", { text }), ...more);
const screenHead = (title, sub) => h("header", { class: "screen-head" }, h("h1", { class: "display", text: title }), sub && h("p", { class: "dim", text: sub }));

// ----------------------------------------------------------------- screens

const screens = {};
for (const name of [...TABS, "list"]) {
  screens[name] = h("section", { class: "screen", inert: true, data: { screen: name } });
  content.append(screens[name]);
}
let current = null;

const spot = h("header", { class: "spot" });
const userRows = h("div"), homeRows = h("div");

function renderHome() {
  screens.home.replaceChildren(spot, userRows, homeRows);
  renderSpot();
  renderUserRows();
  const rows = state.catalog.home.map(row);
  homeRows.replaceChildren(...rows);
  // The first rows now, the rest in the gaps between frames.
  let i = 0;
  const step = () => {
    for (const end = Math.min(rows.length, i + 5); i < end; i++) if (rows[i].fill) rows[i].fill();
    if (i < rows.length) setTimeout(step, 25);
  };
  step();
}

/** The line at the top of Home: the channel under the highlight, or what the app is showing. */
function renderSpot(c = null) {
  if (!state.catalog) return;
  const brand = h("a", { class: "spot-brand", href: "/", "aria-label": tr("About Airwave IPTV") }, h("img", { src: "/assets/icons/mark.png", alt: "" }));
  const meta = h("div", { class: "meta one-line" });
  if (c) {
    const known = state.guide && guide.board && guide.board.get(c.id), on = known && onNow(known.list, Date.now());
    if (on && on.now) {
      meta.append(h("span", { class: "gold", text: tr("{0}, until {1}", on.now[2], clockTime(on.now[1])) }));
      if (on.next) meta.append(h("span", { class: "dim", text: tr("Then {0}", on.next[2]) }));
    } else for (const part of describe(c)) meta.append(h("span", { class: "dim", text: part }));
    if (!(on && on.now) && caution(c)) meta.append(h("span", { class: "caution", text: caution(c) }));
  } else {
    meta.append(h("span", { class: "dim", text: tr("{0}, list checked {1}", count(state.catalog.channels.length), formatWhen(state.catalog.updatedAt)) }));
  }
  spot.replaceChildren(h("div", { class: "spot-line" }, brand, h("h1", { class: "display one-line", text: c ? c.name : "Airwave IPTV" })), meta);
}

/** Rows that belong to this device: what was watched last, and Favourites. */
function renderUserRows() {
  if (!state.catalog) return;
  const rows = [];
  const recents = channelsOf(state.recents), favourites = channelsOf(state.favourites);
  if (recents.length) rows.push(row({ key: "recent", title: "Watch again", channels: recents, preview: 12 }));
  if (favourites.length) rows.push(row({ key: "fav", title: "Favourites", channels: favourites, preview: 40 }));
  for (const r of rows) r.fill();
  userRows.replaceChildren(...rows);
}

function renderBrowse() {
  const kinds = { categories: state.catalog.categories, languages: state.catalog.languages, countries: state.catalog.countries, own: state.catalog.own };
  const names = { categories: "Categories", languages: "Languages", countries: "Countries", own: "Your playlists" };
  if (!state.catalog.own.length && state.browse === "own") state.browse = "categories";
  const groups = kinds[state.browse];
  const pills = h("div", { class: "pills", data: { group: "" } }, Object.keys(names).filter((n) => n !== "own" || state.catalog.own.length).map((name) =>
    h("button", { class: name === state.browse ? "pill selected" : "pill", type: "button", data: { focus: "", act: "browse", browse: name }, text: tr(names[name]) })));
  const tile = (g) => h("button", { class: "tile", type: "button", data: { focus: "", go: `#/list/${encodeURIComponent(g.key)}` } },
    g.badge && h("span", { class: "flag", text: g.badge }),
    h("span", null, h("b", { text: titleOf(g) }), h("small", { text: count(g.channels.length) })));
  const all = state.browse === "categories" ? [tile(state.catalog.group("all"))] : [];
  screens.browse.replaceChildren(screenHead(tr("Browse")), pills, h("div", { class: "tiles" }, ...all, ...groups.map(tile)));
}

function renderFavourites() {
  if (!state.catalog) return;
  const favourites = channelsOf(state.favourites), recents = channelsOf(state.recents);
  if (favourites.length < 2) { state.arranging = false; state.moving = null; }
  const parts = [screenHead(tr("Favourites"), favourites.length ? count(favourites.length) : null)];
  if (favourites.length > 1) {
    const moving = state.moving && state.catalog.channel(state.moving);
    const hint = !state.arranging ? null
      : !moving ? (state.keys ? tr("Press Enter on a channel to pick it up.") : tr("Choose the channel to move."))
        : state.keys ? tr("Moving {0}: Left and Right move it, Enter puts it down.", moving.name) : tr("Moving {0}: choose where it should go.", moving.name);
    parts.push(h("div", { class: "pills", data: { group: "" } },
      h("button", { class: state.arranging ? "pill selected" : "pill", type: "button", data: { focus: "", act: "arrange" }, text: state.arranging ? tr("Done") : tr("Change the order") }),
      hint && h("span", { class: "dim hint", text: hint })));
  }
  if (favourites.length) {
    const g = grid(favourites, "fav");
    if (state.arranging) for (const el of g.querySelectorAll(".card")) el.classList.toggle("now", el.dataset.id === state.moving);
    parts.push(g);
  } else parts.push(notice(tr("No favourites yet"), wide.matches
    ? tr("Hold Enter or OK on any channel to keep it here. With a mouse, right-click it.")
    : tr("Touch and hold any channel to keep it here.")));
  if (recents.length && !state.arranging) parts.push(h("header", { class: "screen-head" }, h("h2", { class: "heading", text: tr("Watch again") })), grid(recents, "recent"));
  screens.favourites.replaceChildren(...parts);
}

let searchInput = null, searchResults = null, searchTimer = 0;
function renderSearch() {
  searchInput = h("input", { type: "search", placeholder: tr("Channel name"), autocomplete: "off", autocapitalize: "off", spellcheck: "false", enterkeyhint: "search", "aria-label": tr("Search channels"), data: { focus: "" } });
  searchInput.value = state.query;
  searchInput.addEventListener("input", () => {
    state.query = searchInput.value;
    clearTimeout(searchTimer);
    searchTimer = setTimeout(renderResults, 120);
  });
  searchResults = h("div");
  screens.search.replaceChildren(screenHead(tr("Search")), h("label", { class: "search-box" }, icon(ICON.search), searchInput), searchResults);
  renderResults();
}

function renderResults() {
  const q = state.query.trim();
  if (!q) return searchResults.replaceChildren(h("p", { class: "prose dim", text: tr("Type any part of a channel's name. There are {0} to look through.", count(state.catalog.channels.length)) }));
  const found = C.search(state.catalog, q);
  if (!found.length) return searchResults.replaceChildren(notice(tr("Nothing called \u201C{0}\u201D", q), tr("Try fewer letters. Names are matched as they are spelt in the list.")));
  searchResults.replaceChildren(h("p", { class: "prose dim", text: found.length >= 300 ? tr("Showing the first 300 matches") : count(found.length) }), grid(found, "search"));
}

/** One line of Settings or of a list of choices. */
function setting(key, title, value, pick, on = false) {
  const el = h("button", { class: on ? "setting on" : "setting", type: "button", data: { focus: "", key } },
    h("span", null, h("b", { text: title }), value && h("small", { text: value })));
  el.pick = pick;
  return el;
}
function focusSetting(key) {
  if (!state.keys) return;
  const el = [...screens.settings.querySelectorAll(".setting")].find((x) => x.dataset.key === key);
  focus(el || firstIn(screens.settings));
}
function openSettingsPage(page) { state.settingsPage = page; renderSettings(); screens.settings.scrollTop = 0; focusSetting(screens.settings.querySelector(".setting.on")?.dataset.key || ""); }
function closeSettingsPage() {
  const from = state.settingsPage;
  state.settingsPage = null; renderSettings();
  focusSetting(from === "newpin" || from === "droppin" ? (pin.isSet ? "droppin" : "newpin") : from);
}

function setLook(look) {
  state.look = look; store.set(KEY_LOOK, look);
  if (look !== "glass") { clearTimeout(lightTimer); lights.forEach((el) => el.classList.remove("on")); lit = -1; lightColour = null; }
  dress();
}

const SETTINGS_PAGES = {
  look: "Look", words: "Menu language", language: "Language on top of Home", country: "Country on Home",
  addlist: "Add a playlist", onelist: "Your playlists", copy: "Copy your setup", reminders: "Reminders",
  categories: "Categories", hidden: "Hidden channels", newpin: "Choose a PIN", droppin: "Remove the PIN", showadult: "Adult (18+)",
};

function settingsHead(title) {
  const back = h("button", { class: "round", type: "button", "aria-label": tr("Back to Settings"), data: { focus: "", act: "back" } }, icon(ICON.back));
  return h("header", { class: "screen-head list-head" }, back, h("div", null, h("h1", { class: "display one-line", text: title })));
}

/** How one of the viewer's playlists stands. */
function listState(id) {
  const r = state.own.get(id);
  if (!r) return tr("Reading it");
  if (r.problem) return r.channels.length ? tr("{0} from before. {1}", count(r.channels.length), tr(r.problem)) : tr(r.problem);
  return tr("{0}, read {1}", count(r.channels.length), formatWhen(r.at));
}

function renderSettingsPage(page) {
  const c = state.catalog, taste = state.taste;
  const choose = (change) => () => { state.settingsPage = null; setTaste(change); focusSetting(page); };
  const done = () => closeSettingsPage();
  if (page === "newpin") return pinChoose(screens.settings, async (digits) => { await pin.set(digits); done(); }, done);
  if (page === "droppin") return pinPad(screens.settings, { title: tr("Remove the PIN"), about: tr("Type the PIN to remove it."), right: () => { pin.remove(); done(); }, back: done });
  if (page === "showadult") {
    const toCategories = () => { state.settingsPage = "categories"; renderSettings(); focusSetting(`cat:${C.ADULT}`); };
    return pinPad(screens.settings, { title: tr("Adults only"), about: tr("Type the PIN to show this category again."), back: toCategories,
      right: () => { state.settingsPage = "categories"; setTaste({ hiddenCategories: taste.hiddenCategories.filter((x) => x !== C.ADULT) }); focusSetting(`cat:${C.ADULT}`); } });
  }
  if (page === "addlist") return addListPage();
  if (page === "copy") return copyPage();
  let rows = [], empty = null;
  if (page === "language") {
    rows = [setting("none", tr("None"), tr("Home starts with the country's rows"), choose({ language: null }), taste.language === null),
      ...c.languages.map((g) => setting(g.title, titleOf(g), count(g.channels.length), choose({ language: g.title }), taste.language === g.title))];
  } else if (page === "country") {
    rows = [setting("none", tr("None"), tr("Home goes straight to the world's categories"), choose({ country: null }), taste.country === null),
      ...c.countries.filter((g) => g.key !== "country:").map((g) => { const code = g.key.slice(8); return setting(code, countryLabel(code), count(g.channels.length), choose({ country: code }), taste.country === code); })];
  } else if (page === "categories") {
    rows = [...C.categoriesIn(state.all), C.NO_CATEGORY, C.ADULT].map((cat) => {
      const hidden = taste.hiddenCategories.includes(cat);
      return setting(`cat:${cat}`, categoryLabel(cat), hidden ? tr("Hidden") : null, () => {
        if (hidden && cat === C.ADULT && pin.isSet) return openSettingsPage("showadult"); // with a PIN set, bringing it back asks for it
        setTaste({ hiddenCategories: hidden ? taste.hiddenCategories.filter((x) => x !== cat) : [...taste.hiddenCategories, cat] });
        focusSetting(`cat:${cat}`);
      }, !hidden);
    });
  } else if (page === "look") {
    // Stays on the page: each look is tried on as it is chosen.
    rows = Object.entries(LOOKS).map(([key, [title, about]]) => setting(key, tr(title), tr(about), () => { setLook(key); renderSettings(); focusSetting(key); }, state.look === key));
  } else if (page === "words") {
    rows = [["", tr("Same as this device")], ...TONGUES].map(([code, name]) => setting(`w:${code}`, name, null, () => setWords(code), state.words === code));
  } else if (page === "hidden") {
    const names = new Map(everyChannel().map((x) => [x.id, x.name]));
    rows = taste.hiddenChannels.map((id) => [id, names.get(id) || id.split(":").pop()]).sort((a, b) => a[1].localeCompare(b[1]))
      .map(([id, name]) => setting(id, name, tr("Press to show it again"), () => { setTaste({ hiddenChannels: taste.hiddenChannels.filter((x) => x !== id) }); focusSetting(""); }));
    empty = tr("Nothing is hidden. To hide a channel, open Options while watching it.");
  } else if (page === "reminders") {
    rows = reminders.all.map((r) => setting(`r:${r.start}:${r.id}`, r.title, `${tr("{0} on {1}", dayAndTime(r.start), r.channel)}. ${tr("Press to remove it")}`, () => { reminders.toggle(r); renderSettings(); focusSetting(""); }));
    empty = tr("No reminders set. In the guide, pick a programme that comes later.");
  } else if (page === "onelist") {
    const list = state.lists.find((l) => l.id === state.listShown);
    if (list) rows = [
      setting("open", tr("Show its channels"), null, () => { state.settingsPage = null; renderSettings(); go(`#/list/${encodeURIComponent(`own:${list.id}`)}`); }),
      setting("again", tr("Read it again now"), listState(list.id), () => loadOwn(true)),
      setting("remove", tr("Remove this playlist"), list.url.slice(0, 80), () => { removeList(list.id); done(); }),
    ];
    return screens.settings.replaceChildren(settingsHead(list ? list.name : tr("Your playlists")), h("div", { class: "settings-list" }, ...rows));
  }
  screens.settings.replaceChildren(settingsHead(tr(SETTINGS_PAGES[page])), rows.length ? h("div", { class: "settings-list" }, ...rows) : h("p", { class: "prose dim", text: empty }));
}

function renderSettings() {
  if (!state.catalog || (state.settingsPage && screens.settings.contains(document.activeElement) && isTyping(document.activeElement))) return; // (not under someone's typing)
  if (state.settingsPage) return renderSettingsPage(state.settingsPage);
  const el = screens.settings, c = state.catalog, taste = state.taste;
  const active = el.contains(document.activeElement) ? document.activeElement : null;
  const hadFocus = active ? active.dataset.act || active.dataset.key : null;
  const standalone = matchMedia("(display-mode: standalone)").matches || navigator.standalone === true;
  const p = (text, cls) => h("p", { class: cls, text });
  const head = (text) => h("h2", { text });
  const install = standalone ? [p(tr("Airwave is installed on this device."))]
    : installEvent ? [p(tr("Put Airwave on your home screen or app list. It opens full screen, without the browser around it.")),
        h("div", { class: "line" }, h("button", { class: "pill", type: "button", data: { focus: "", act: "install" }, text: tr("Install Airwave") }))]
    : [p(tr("In Chrome or Edge, open the browser menu and choose Install or Add to Home screen. On an iPhone or iPad, tap Share, then Add to Home Screen."))];
  const every = everyChannel(), notHere = every.filter((x) => x.web === false).length, marked = new Set([...Object.keys(state.failed), ...Object.keys(state.dead)]).size;
  const hiddenCats = taste.hiddenCategories, check = checker.state;
  const next = reminders.all[0];
  const prose = h("div", { class: "prose" },
    head(tr("Look")),
    p(tr("How the app is dressed and how it moves, on this device.")),
    setting("look", tr("Look"), tr(LOOKS[state.look][0]), () => openSettingsPage("look")),
    setting("motion", tr("Animations"), reducedMotion.matches ? tr("Fewer, as this device asks") : state.motion ? tr("On") : tr("Fewer. Screens and the highlight change at once."), () => {
      state.motion = !state.motion; store.set(KEY_MOTION, state.motion); dress(); renderSettings(); focusSetting("motion");
    }, state.motion && !reducedMotion.matches),
    setting("words", tr("Menu language"), state.words ? TONGUES.find(([code]) => code === tongue())[1] : tr("Same as this device"), () => openSettingsPage("words")),

    head(tr("Your Home")),
    p(tr("Home opens on one language, then one country, then the rest of the world.")),
    setting("language", tr("Language on top"), taste.language ? languageName(taste.language) : tr("None"), () => openSettingsPage("language")),
    setting("country", tr("Country"), taste.country ? countryLabel(taste.country) : tr("None"), () => openSettingsPage("country")),
    setting("resume", tr("Open on the last channel"), state.resume ? tr("On. The app starts playing what you watched last.") : tr("Off. The app opens on Home."), () => {
      state.resume = !state.resume; store.set(KEY_RESUME, state.resume); renderSettings(); focusSetting("resume");
    }, state.resume),

    head(tr("Your playlists")),
    p(tr("Have a playlist of your own? Add its link and its channels join the app, in their own row and in Search.")),
    ...state.lists.map((l) => setting(l.id === state.listShown ? "onelist" : `l:${l.id}`, l.name, listState(l.id), () => { state.listShown = l.id; openSettingsPage("onelist"); })),
    setting("addlist", tr("Add a playlist"), tr("A link to an M3U file"), () => openSettingsPage("addlist")),

    head(tr("Copy your setup")),
    p(tr("Favourites, playlists, hidden channels and your look, from one device to another.")),
    setting("copy", tr("Copy to or from another device"), tr("With a link, or as text for the TV's page"), () => openSettingsPage("copy")),

    head(tr("Programme guide")),
    p(tr("What is on now stands under each channel, and the Guide page has the hours ahead. The listings come from public guides kept by volunteers (Broadcast Atlas, and TechieSneh's guide for India), so they cover the better-known channels only.")),
    setting("guide", tr("Show what's on"), state.guide ? tr("On") : tr("Off"), () => { setGuide(!state.guide); renderSettings(); focusSetting("guide"); }, state.guide),
    setting("reminders", tr("Reminders"), next ? tr("{0} set. Next: {1}", reminders.all.length, next.title) : tr("None"), () => openSettingsPage("reminders")),

    head(tr("Channels that don't play")),
    p([tr("On Wi-Fi, the channels you are likely to pick are tried in the background, and any that don't answer here are drawn faint. So is one that fails while you watch, for three days or until it plays again."),
      state.health.at ? tr("A nightly check (last run {0}) adds the ones it found offline.", formatWhen(state.health.at)) : "",
      notHere ? tr("{0} use plain http or DASH, which web pages may not play; the Android app plays them.", count(notHere)) : ""].filter(Boolean).join(" ")),
    setting("early", tr("Try channels in the background"), state.early ? tr("On") : tr("Off"), () => {
      state.early = !state.early; store.set(KEY_EARLY, state.early);
      if (!state.early) { checker.rest(); const ids = Object.keys(state.dead); state.dead = {}; store.set(KEY_DEAD, state.dead); ids.forEach(paintFaint); if (state.hideBroken) reorganize(); } else checkSoon();
      renderSettings(); focusSetting("early");
    }, state.early),
    setting("check", tr("Try them now"), !check ? tr("Your favourites and the first channels of each Home row") : check.offline ? tr("The internet connection doesn't answer. Try again later.")
      : check.running ? tr("{0} of {1} tried", check.done, check.of) : tr("{0} tried, {1} don't answer", check.of, check.dead), () => { if (!check || !check.running || !check.byHand) checkNow(true); }),
    setting("hide-broken", tr("Hide them instead"), state.hideBroken ? tr("On. Favourites stay, faint.") : tr("Off"), () => {
      state.hideBroken = !state.hideBroken; store.set(KEY_HIDE, state.hideBroken); reorganize(); focusSetting("hide-broken");
    }, state.hideBroken),
    marked > 0 && setting("forget", tr("Forget them"), tr("{0} marked now", count(marked)), () => {
      const ids = [...Object.keys(state.failed), ...Object.keys(state.dead)];
      state.failed = {}; state.dead = {}; store.set(KEY_FAILED, state.failed); store.set(KEY_DEAD, state.dead);
      ids.forEach(paintFaint); // the player's own strip of channels too
      if (state.hideBroken) reorganize(); else renderSettings();
      focusSetting("hide-broken");
    }),
    h("div", { class: "line" }, h("a", { class: "pill", href: "/#download", data: { focus: "" } }, icon(ICON.download), tr("Get the Android app"))),

    head(tr("Hidden")),
    p(tr("Hide whole categories here. To hide one channel, open Options while watching it.")),
    setting("categories", tr("Categories"), hiddenCats.length ? tr("{0} hidden: {1}", hiddenCats.length, hiddenCats.map(categoryLabel).sort().join(", ")) : tr("All shown"), () => openSettingsPage("categories")),
    setting("hidden", tr("Hidden channels"), taste.hiddenChannels.length ? count(taste.hiddenChannels.length) : tr("None"), () => openSettingsPage("hidden")),
    setting(pin.isSet ? "droppin" : "newpin", tr("PIN for the adult category"), pin.isSet ? tr("On. Press to remove it.") : tr("Off. Press to choose four digits."), () => openSettingsPage(pin.isSet ? "droppin" : "newpin"), pin.isSet),

    state.recents.length > 0 && head(tr("Watch again")),
    state.recents.length > 0 && setting("clear-recents", tr("Clear the list"), tr("{0} watched lately", count(channelsOf(state.recents).length)), clearRecents),

    head(tr("Channel list")),
    p(tr("Channels and their links come from the public iptv-org list. The app checks it every few hours while it is open, so anything added, repaired or removed there changes here too.")),
    p(tr("{0}, last checked {1}", count(c.channels.length), formatWhen(c.updatedAt)), "plain"),
    state.error && p(state.error, "bad"),
    h("div", { class: "line" },
      h("button", { class: "pill", type: "button", data: { focus: "", act: "refresh" } }, icon(ICON.refresh), state.refreshing ? tr("Checking") : tr("Check for changes now")),
      state.refreshing && h("span", { class: "spinner small" })),

    head(tr("Install")),
    ...install,

    head(tr("Good to know")),
    p(tr("Hold Enter or OK on a channel to add it to Favourites; with a mouse, right-click it; on a touch screen, touch and hold. While watching, Up and Down change channel and Enter opens the channel list. Press ? for every key. Streams are run by the broadcasters, so some will be offline or limited to their own country at times.")),
    h("div", { class: "line" }, h("button", { class: "pill", type: "button", data: { focus: "", act: "help" }, text: tr("Every key") })),

    head(tr("About")),
    h("p", null, tr("Airwave IPTV is open source under the MIT licence. It hosts no video: every stream comes straight from its broadcaster."), " ",
      h("a", { href: "/", text: tr("About the project") }), " · ", h("a", { href: REPO_URL, target: "_blank", rel: "noopener", text: tr("Source on GitHub") })),
  );
  el.replaceChildren(screenHead(tr("Settings")), prose);
  if (hadFocus && state.keys) {
    const again = [...el.querySelectorAll("[data-focus]")].find((x) => (x.dataset.act || x.dataset.key) === hadFocus);
    if (again) focus(again);
  }
}

// -------------------------------------------------------------------- PIN

const pin = new Pin(store);
let padEl = null; // the pad on show, for the number keys

/** Four dots and a pad of numbers, in place of whatever `root` showed. */
function pinPad(root, { title, about, right, back, check = (d) => pin.check(d), wrong = () => tr("That is not the PIN."), waits = true, bad = false }) {
  let typed = "", busy = false;
  const text = h("p", { class: bad ? "bad" : null, text: about }), dots = h("div", { class: "pin-dots", "aria-hidden": "true" }, ...Array.from({ length: PIN_LENGTH }, () => h("i")));
  const paint = () => [...dots.children].forEach((d, i) => d.classList.toggle("on", i < typed.length));
  const say = (t, bad) => { text.textContent = t; text.classList.toggle("bad", bad); };
  const waiting = () => {
    const s = waits ? pin.secondsToWait() : 0;
    if (s > 0 && box.isConnected) { say(tr("Too many wrong tries. Try again in {0} seconds.", s), true); setTimeout(waiting, 1000); } else if (s === 0 && text.dataset.wait) { delete text.dataset.wait; say(about, false); }
    if (s > 0) text.dataset.wait = "1";
    return s > 0;
  };
  const type = async (key) => {
    if (busy || (waits && pin.secondsToWait() > 0)) return;
    if (key === "Backspace") { typed = typed.slice(0, -1); return paint(); }
    typed += key; paint();
    if (typed.length < PIN_LENGTH) return;
    const whole = typed; busy = true;
    const ok = await check(whole);
    busy = false; typed = ""; paint();
    if (ok) return right(whole);
    say(wrong(), true); waiting();
  };
  const key = (label, pick) => { const b = h("button", { class: "key", type: "button", data: { focus: "" }, text: label }); b.addEventListener("click", pick); return b; };
  const pad = h("div", { class: "pin-pad" }, ..."123456789".split("").map((d) => key(d, () => type(d))), key(tr("Back"), back), key("0", () => type("0")), key(tr("Delete"), () => type("Backspace")));
  const box = h("div", { class: "notice pin" }, h("h2", { class: "heading", text: title }), text, dots, pad);
  box.type = type;
  root.replaceChildren(box);
  padEl = box;
  if (waits) waiting();
  if (state.keys) focus(pad.children[4]);
  return box;
}

/** Choosing a PIN: typed twice, so a slip of the finger does not lock anyone out. */
function pinChoose(root, chosen, back) {
  const about = tr("Four digits, asked for before the adult category opens. If you forget it, only clearing the site's data in the browser removes it, and your favourites with it.");
  const ask = (first, note) => pinPad(root, {
    title: first === null ? tr("Choose a PIN") : tr("The same PIN once more"), about: note || about, bad: Boolean(note), back, waits: false,
    check: async (d) => first === null || d === first,
    right: (d) => (first === null ? ask(d) : chosen(d)),
    wrong: () => { setTimeout(() => ask(null, tr("Those were not the same. Start again."))); return ""; },
  });
  ask(null);
}

// ---------------------------------------------------------- own playlists

const OWN = "airwave-own";
let every = null; // the public list and the viewer's own channels, as one list
const everyChannel = () => (every ||= [...state.all, ...state.lists.flatMap((l) => state.own.get(l.id)?.channels || [])]);
const ownPairs = () => { every = null; return state.lists.map((l) => [l, state.own.get(l.id)?.channels || []]); };
const readOwn = (list, text) => C.forBrowser(parseOwn(list, text), HTTPS_ONLY);

/** What was saved of the playlists last time, before anything is drawn. */
async function loadOwnSaved() {
  if (!state.lists.length) return;
  try {
    const cache = await caches.open(OWN);
    for (const l of state.lists) {
      const hit = await cache.match(`/own/${l.id}`);
      if (hit) state.own.set(l.id, { channels: readOwn(l, await hit.text()), at: Number(hit.headers.get("x-at")) || 0, problem: null });
    }
  } catch { /* no storage here: they are fetched */ }
}

let ownBusy = null;
function loadOwn(force) {
  if (!state.lists.length) return Promise.resolve();
  return ownBusy ||= (async () => {
    let changed = false;
    for (const l of [...state.lists]) {
      const had = state.own.get(l.id);
      if (had && !had.problem && !force && Date.now() - had.at < STALE_MS) continue;
      let problem = null, text = null;
      if (HTTPS_ONLY && /^http:/i.test(l.url)) problem = "This link starts with http://, and a web page on https may not read it. The Android app can.";
      else try { text = await download(l.url); } catch { problem = "This link couldn't be read here. The site that keeps it may not let web pages read it; the Android app can."; }
      const channels = text === null ? [] : readOwn(l, text);
      if (text !== null && !channels.length) problem = "This link gave no channels. It should lead to an M3U playlist.";
      if (!state.lists.some((x) => x.id === l.id)) continue; // removed meanwhile
      if (problem) state.own.set(l.id, { channels: had ? had.channels : [], at: had ? had.at : 0, problem });
      else {
        state.own.set(l.id, { channels, at: Date.now(), problem: null });
        try { await (await caches.open(OWN)).put(`/own/${l.id}`, new Response(text, { headers: { "x-at": String(Date.now()) } })); } catch { /* this visit only */ }
        changed = true;
      }
    }
    if (changed) { reorganize(); if (state.guide) fillGuide(false); } else renderSettings();
  })().finally(() => { ownBusy = null; });
}

function keepLists(lists) { state.lists = lists; store.set(KEY_LISTS, lists); every = null; }
function removeList(id) {
  keepLists(state.lists.filter((l) => l.id !== id)); state.own.delete(id);
  caches.open(OWN).then((c) => c.delete(`/own/${id}`)).catch(() => {});
  reorganize();
}
async function addList(typed, name) {
  const url = linkOf(typed);
  if (!url) return false;
  const list = { id: await idOf(url), name: String(name || "").replace(/\s+/g, " ").trim().slice(0, 60) || nameFrom(url), url };
  keepLists(state.lists.some((l) => l.id === list.id) ? state.lists.map((l) => (l.id === list.id ? list : l)) : [...state.lists, list]);
  loadOwn(false);
  return true;
}

function addListPage() {
  const field = (label, more) => h("input", { class: "field", placeholder: label, "aria-label": label, autocomplete: "off", autocapitalize: "off", spellcheck: "false", data: { focus: "" }, ...more });
  const link = field(tr("Playlist link"), { type: "url", inputmode: "url", maxlength: "1000" }), name = field(tr("Name (you choose)"), { type: "text", maxlength: "60" });
  const note = h("p", { class: "bad", role: "alert" });
  const form = h("form", { class: "prose form", novalidate: true },
    h("p", { text: tr("A playlist is a link to an M3U file, as TV providers and sites that collect channels give out. Its channels get their own row on Home, and it is read again every few hours.") }),
    link, name, note, h("div", { class: "line" }, h("button", { class: "pill selected", type: "submit", data: { focus: "" }, text: tr("Add") })),
    h("p", { class: "dim", text: tr("Not every playlist can be used in a browser: the site that keeps it has to allow web pages to read it, and links that start with http:// can't be played on an https page. The Android app has neither limit.") }));
  form.addEventListener("submit", async (e) => {
    e.preventDefault();
    if (await addList(link.value, name.value)) { document.activeElement?.blur?.(); closeSettingsPage(); } else { note.textContent = tr("That is not a link. It should start with http:// or https://."); link.focus(); }
  });
  screens.settings.replaceChildren(settingsHead(tr("Add a playlist")), form);
}

// ---------------------------------------------------------- copying a setup

const setupText = () => writeSetup({ favourites: state.favourites, lists: state.lists, taste: state.taste, look: state.look, words: state.words });
async function toClipboard(text, said) {
  try { await navigator.clipboard.writeText(text); toast(said); } catch { window.prompt(tr("Copy this:"), text); }
}

function copyPage() {
  const button = (text, pick, cls = "pill") => { const b = h("button", { class: cls, type: "button", data: { focus: "" }, text }); b.addEventListener("click", pick); return b; };
  const paste = h("textarea", { class: "field", rows: "3", placeholder: tr("Paste a setup or its link here"), "aria-label": tr("Paste a setup or its link here"), spellcheck: "false", data: { focus: "" } });
  const note = h("p", { class: "bad", role: "alert" });
  screens.settings.replaceChildren(settingsHead(tr("Copy your setup")), h("div", { class: "prose form" },
    h("h2", { text: tr("To another browser") }),
    h("p", { text: tr("Open this link there, for example by sending it to yourself. It holds your favourites and playlists, so share it only with people who may have them.") }),
    h("div", { class: "line" }, button(tr("Copy the link"), () => toClipboard(setupLink(setupText(), location.origin), tr("Link copied")), "pill selected"),
      navigator.share && button(tr("Send it"), () => navigator.share({ title: "Airwave IPTV", url: setupLink(setupText(), location.origin) }).catch(() => {}))),
    h("h2", { text: tr("To the Android app or a TV") }),
    h("p", { text: tr("On the TV open Settings, Copy from another device. Open the address it shows on this device, and paste the text there.") }),
    h("div", { class: "line" }, button(tr("Copy the text"), () => toClipboard(setupText(), tr("Text copied")))),
    h("h2", { text: tr("From another device") }),
    paste, note, h("div", { class: "line" }, button(tr("Take it over"), async () => {
      const typed = paste.value.trim(), at = typed.indexOf("#/setup/");
      const setup = await readSetup(at >= 0 ? setupFromLink(typed.slice(at + 8)) : typed);
      if (!setup) { note.textContent = tr("That is not a setup. Copy it again on the other device."); return; }
      paste.blur(); await takeSetup(setup); closeSettingsPage();
    }))));
}

/** Nothing already here is lost: favourites and playlists are added to. */
async function takeSetup(s) {
  state.favourites = [...new Set([...s.favourites, ...state.favourites])];
  favSet = new Set(state.favourites); store.set(KEY_FAV, state.favourites);
  const known = new Set(state.lists.map((l) => l.id));
  keepLists([...state.lists, ...s.lists.filter((l) => !known.has(l.id))]);
  state.taste = { ...state.taste, ...(s.home || {}), hiddenChannels: [...new Set([...state.taste.hiddenChannels, ...s.hiddenChannels])], hiddenCategories: [...new Set([...state.taste.hiddenCategories, ...s.hiddenCategories])] };
  store.set(KEY_TASTE, state.taste);
  if (s.look) setLook(s.look);
  if (s.words !== null) { state.words = s.words; store.set(KEY_WORDS, s.words); await speak(); }
  store.set(KEY_WELCOMED, true); // someone who brings a setup along has nothing left to be asked
  reorganize(); loadOwn(false);
  toast(tr("Received: {0} favourites and {1} playlists.", s.favourites.length, s.lists.length));
}

/** A link with a setup in it was opened. It may come from anyone, so it is only taken over when the viewer says so. */
async function offerSetup(part) {
  const s = await readSetup(setupFromLink(part));
  state.setup = s || {};
  const button = (text, pick, cls = "pill") => { const b = h("button", { class: cls, type: "button", data: { focus: "" }, text }); b.addEventListener("click", pick); return b; };
  screens.list.replaceChildren(s ? h("div", { class: "notice" },
    h("h2", { class: "heading", text: tr("Take over this setup?") }),
    h("p", { text: tr("It has {0} favourites and {1} playlists, and sets the look, the menu language and what Home opens on. What you already have here is kept.", s.favourites.length, s.lists.length) }),
    s.lists.length > 0 && h("p", { class: "dim", text: s.lists.map((l) => l.url.split("://")[1].split("/")[0].split("@").pop()).join(", ") }),
    h("div", { class: "line", data: { group: "" } }, button(tr("Not now"), leaveSetup), button(tr("Take it over"), async () => { await takeSetup(s); leaveSetup(); })))
    : notice(tr("That is not a setup. Copy it again on the other device."), "", button(tr("Go back"), leaveSetup)));
  state.listKey = null;
  show("list");
}
function leaveSetup() { state.setup = null; go("#/", { replace: true }); if (state.keys) focusDefault(); }

// ------------------------------------------------------------------ words

async function speak() {
  await useWords(state.words);
  root.lang = tongue();
  dressPage(rail, playerEl);
  if (searchInput) renderSearch();
}
async function setWords(code) {
  state.words = code; store.set(KEY_WORDS, code);
  await speak();
  keepingFocus(renderAll);
  focusSetting(`w:${code}`);
}

// ------------------------------------------------- the guide, for every channel

function setGuide(on) {
  state.guide = on; store.set(KEY_GUIDE, on);
  if (on) fillGuide(true); else { guide.board = null; paintTitles(); renderGuidePage(); }
}
const fillGuide = (mayDownload) => guide.fill(mayDownload, () => { paintTitles(); if (current === screens.guide) renderGuidePage(); });

const guideView = new GuideView({
  h, plate, glide, categoryLabel, time: clockTime, clock: Date.now, keys: () => state.keys,
  play: (queue, index) => play(queue, index),
  remind: (channel, p) => remind(channel, p),
  isSet: (id, start) => reminders.isSet(id, start),
});
function renderGuidePage() {
  if (!state.catalog || current !== screens.guide) return; // drawn when it is looked at
  guideView.render(screens.guide, { catalog: state.catalog, board: guide.board, favourites: state.favourites, busy: Boolean(guide.filling), off: !state.guide, head: screenHead(tr("Guide")) });
}

let round = 0;
/** Once a minute while the page is looked at: what is on moves along, and the guides are asked again when they are old. */
function minute() {
  if (document.hidden || !state.catalog || welcome.open) return; // (what is worth looking up depends on the country chosen in the welcome)
  if (state.guide) { if (round % 10 === 0) fillGuide(unmetered()); else { paintTitles(); if (current === screens.guide) guideView.tick(); } }
  if (round === 0) checkSoon();
  round++;
}

// ------------------------------------------------------------- reminders

const dayAndTime = (ms) => `${new Date(ms).toDateString() === new Date().toDateString() ? tr("Today") : new Date(ms).toLocaleDateString(tongue(), { weekday: "short" })}, ${clockTime(ms)}`;
let dueEl = null, dueTimer = 0;
const reminders = new Reminders({ store, ring: showDue });

function remind(channel, p) {
  const on = reminders.toggle({ id: channel.id, channel: channel.name, title: p[2], start: p[0], stop: p[1] });
  toast(on ? tr("You'll be reminded at {0}, while Airwave is open", clockTime(p[0])) : tr("Reminder removed"));
  if (on && "Notification" in window && Notification.permission === "default") Notification.requestPermission().catch(() => {});
  return on;
}

/** Its moment has come: a strip across the top, and a notification when the page is behind others. */
function showDue(r) {
  dismissDue();
  state.due = r;
  const button = (text, pick, cls = "pill") => { const b = h("button", { class: cls, type: "button", text }); b.addEventListener("click", (e) => { e.stopPropagation(); pick(); }); return b; };
  const line = tr("{0} on {1}", clockTime(r.start), r.channel);
  dueEl = h("div", { class: "due", role: "alert" }, h("div", null, h("b", { class: "one-line", text: r.title }), h("small", { class: "one-line", text: line })),
    state.keys ? h("span", { class: "gold", text: tr("Enter to watch, Back to stay here") }) : h("div", { class: "line" }, button(tr("Watch"), watchDue, "pill selected"), button(tr("Close"), dismissDue)));
  document.body.append(dueEl);
  dueTimer = setTimeout(dismissDue, 60_000);
  if (document.hidden && "Notification" in window && Notification.permission === "granted" && navigator.serviceWorker) {
    navigator.serviceWorker.ready.then((sw) => sw.showNotification(r.title, { body: line, icon: "/assets/icons/icon-192.png", tag: `${r.start} ${r.id}`, data: { url: `/tv/#/watch/${encodeURIComponent(r.id)}` } })).catch(() => {});
  }
}
function dismissDue() { clearTimeout(dueTimer); state.due = null; if (dueEl) { dueEl.remove(); dueEl = null; } }
function watchDue() { const r = state.due; dismissDue(); if (r) go(`#/watch/${encodeURIComponent(r.id)}`); }

// ------------------------------------------------- trying channels early

const checker = new Checker({
  store, ask: (c) => answers(c, nativeHls),
  online: () => fetch(SOURCES.extras, { method: "HEAD", cache: "no-store" }).then((r) => r.status < 500, () => false),
  note: (dead, alive) => {
    const now = Date.now(), touched = new Set([...dead, ...alive.filter((id) => state.dead[id] !== undefined)]);
    for (const id of alive) delete state.dead[id];
    for (const id of dead) state.dead[id] = now;
    if (!touched.size) return;
    store.set(KEY_DEAD, state.dead);
    touched.forEach(paintFaint);
    if (state.hideBroken) reorganize();
  },
  progress: () => { if (current === screens.settings && !state.settingsPage) renderSettings(); },
});
const checkNow = (byHand) => checker.check(candidates(state.catalog, state.favourites, state.recents), byHand);
/** Quietly, once the app has settled: not on mobile data, and not while something plays. */
function checkSoon() {
  setTimeout(() => { if (state.early && state.catalog && !player.isOpen && !document.hidden && !checker.busy && unmetered()) checkNow(false); }, 6_000);
}

/** "Open on the last channel": on a fresh visit to the app's front page only. Returns whether it did. */
function resumeLast() {
  if (!state.resume || !/^(#\/?)?$/.test(location.hash) || !state.recents.length) return false;
  try { if (sessionStorage.getItem("airwave.resumed")) return false; sessionStorage.setItem("airwave.resumed", "1"); } catch { return false; }
  const list = channelsOf(state.recents), first = state.catalog.channel(state.recents[0]);
  if (!first || first.adult) return false;
  show("home"); routed = location.hash;
  play(favSet.has(first.id) ? channelsOf(state.favourites) : list, favSet.has(first.id) ? channelsOf(state.favourites).indexOf(first) : list.indexOf(first));
  return true;
}

function groupFor(key) {
  if (key === "fav") return { key, title: "Favourites", channels: channelsOf(state.favourites) };
  if (key === "recent") return { key, title: "Watch again", channels: channelsOf(state.recents) };
  return state.catalog.group(key);
}

function renderList(keepScroll = false) {
  const group = state.listKey && groupFor(state.listKey);
  const el = screens.list, top = el.scrollTop;
  if (!group) return el.replaceChildren(notice(tr("That list isn't here any more"), tr("The channel list changed since this page was opened."),
    h("button", { class: "pill", type: "button", data: { focus: "", go: "#/browse" }, text: tr("Browse channels") })));
  if (group.adult && !state.adultOpen) { // ask first; the highlight starts on the way out
    el._last = null;
    if (pin.isSet) return pinPad(el, { title: tr("Adults only"), about: tr("This list opens with your PIN."), right: () => { state.adultOpen = true; renderList(); if (state.keys) focusDefault(); }, back: goBack });
    return el.replaceChildren(h("div", { class: "notice" },
      h("h2", { class: "heading", text: tr("Adults only") }),
      h("p", { text: tr("These channels are meant for viewers aged 18 or over and can show nudity and sex. Don't open the list if you are under 18, if that is not legal where you are, or if children can see this screen. The app asks again each time it is started. In Settings the category can be put behind a PIN, or hidden for good.") }),
      h("div", { class: "line", data: { group: "" } },
        h("button", { class: "pill", type: "button", data: { focus: "", act: "leave" }, text: tr("Go back") }),
        h("button", { class: "pill", type: "button", data: { focus: "", act: "adult-open" }, text: tr("I am 18 or over: show the list") }))));
  }
  const back = h("button", { class: "round", type: "button", "aria-label": tr("Back"), data: { focus: "", act: "back" } }, icon(ICON.back));
  const head = h("header", { class: "screen-head list-head" }, back,
    h("div", null, h("h1", { class: "display one-line", text: [group.badge, titleOf(group), group.key.startsWith("home:") ? sectionOf(group) : null].filter(Boolean).join(" ") }), h("p", { class: "dim", text: count(group.channels.length) })));
  el.replaceChildren(head, group.channels.length ? grid(group.channels, "list") : notice(tr("Nothing here now"), tr("This list is empty after the latest update.")));
  el.scrollTop = keepScroll ? top : 0;
  el._last = null;
}

function renderAll() {
  renderHome(); renderGuidePage(); renderBrowse(); renderFavourites(); renderSearch(); renderSettings();
  if (state.listKey) renderList(true);
}

/**
 * For a channel that will not play. Makes sure the list is the latest (asking iptv-org now, unless
 * it was asked in the last few minutes) and gives the channel as it stands there; the player then
 * tries whatever link it has not tried yet. `checked` says whether the list really is the latest.
 */
async function latestOf(channel) {
  const fresh = () => Date.now() - store.get(KEY_CHECKED, 0) < FRESH_ENOUGH_MS;
  if (!fresh()) {
    for (let i = 0; state.refreshing && i < 100; i++) await new Promise((resolve) => setTimeout(resolve, 200)); // one is under way: its answer will do
    if (!fresh()) await refresh(); // (an unchanged list costs a few hundred bytes)
  }
  const catalog = state.catalog;
  if (!catalog) return { channel: null, checked: false };
  let now = catalog.channel(channel.id);
  // A channel the list gives no id is known by its address, the very thing that changes when a
  // link is repaired: it is found again by its name and country, if exactly one channel has them.
  if (!now && channel.id.startsWith("u:")) {
    const name = channel.name.toLowerCase(), same = everyChannel().filter((c) => c.name.toLowerCase() === name && c.country === channel.country);
    if (same.length === 1) now = same[0];
  }
  return { channel: now, checked: fresh() };
}

/** Puts a freshly built catalogue on screen. */
function apply(built) {
  const first = !state.catalog;
  state.all = built.all; state.at = built.at;
  state.catalog = C.organize(state.all, state.at, effectiveTaste(), ownPairs());
  $("boot")?.remove();
  if (first) { renderAll(); if (!resumeLast()) route(true); if (state.keys && !player.isOpen) focusDefault(); if (!welcome.open) endSplash(); }
  else keepingFocus(renderAll);
}

/** The same channels, laid out again after a choice in Settings changed what goes where. */
function reorganize() {
  if (!state.all.length || !state.catalog) return;
  state.catalog = C.organize(state.all, state.at, effectiveTaste(), ownPairs());
  keepingFocus(renderAll);
}

/** Runs a redraw, then puts the highlight back on the same channel (or as near as it can). */
function keepingFocus(redraw) {
  const active = document.activeElement;
  const inApp = active && appEl.contains(active) && active !== document.body && !rail.contains(active);
  const holder = inApp && active.closest(".track, .grid");
  const where = inApp && {
    screen: active.closest(".screen"), id: active.dataset.id,
    key: holder ? (holder.dataset.key || holder.closest(".row")?.dataset.key) : null,
    index: holder ? [...holder.children].indexOf(active) : -1,
  };
  const typing = isTyping(active);
  redraw();
  if (typing && !active.isConnected && searchInput) { searchInput.focus({ preventScroll: true }); return; } // mid-word in Search
  if (!where || !state.keys || (active.isConnected && document.activeElement === active)) return;
  const scope = where.screen && where.screen.isConnected ? where.screen : current;
  let target = null;
  if (where.key) {
    const again = [...scope.querySelectorAll(".track, .grid")].find((el) => (el.dataset.key || el.closest(".row")?.dataset.key) === where.key);
    if (again) {
      const cards = [...again.querySelectorAll("[data-focus]")];
      target = cards.find((el) => el.dataset.id === where.id) || cards[Math.min(where.index, cards.length - 1)] || null;
    }
  }
  focus(target || entryOf(scope) || activeTab());
}

function show(name) {
  const target = screens[name];
  if (name !== "list") { state.tab = name; for (const tab of rail.querySelectorAll(".tab")) tab.classList.toggle("active", tab.dataset.tab === name); }
  if (current === target) return;
  if (current === screens.favourites && state.arranging) { state.arranging = false; state.moving = null; renderFavourites(); }
  if (current === screens.list && name !== "list" && pin.isSet) state.adultOpen = false; // behind a PIN the list closes again when it is left
  const arriving = current !== null && moves();
  current = target; screenTurn++;
  for (const el of Object.values(screens)) { el.toggleAttribute("inert", el !== target); el.classList.remove("arrive"); }
  if (arriving) { void target.offsetWidth; target.classList.add("arrive"); } // rises into place; the first screen of a visit just appears
  if (name === "home") renderSpot();
  if (name === "guide") { if (state.guide) fillGuide(true); renderGuidePage(); }
  if (state.keys && !rail.contains(document.activeElement)) focusDefault();
}

// ----------------------------------------------------------------- routing

function go(hash, { replace = false } = {}) {
  if (location.hash !== hash) {
    const n = (history.state && history.state.n) || 0;
    if (replace) history.replaceState({ n }, "", hash); else history.pushState({ n: n + 1 }, "", hash);
  }
  route();
}
const canGoBack = () => Boolean(history.state && history.state.n > 0);
const tabHash = (name) => (name === "home" ? "#/" : `#/${name}`);
const decode = (s) => { try { return decodeURIComponent(s); } catch { return s; } };

let routed = null;
function route(force = false) {
  if (!state.catalog) return;
  if (!force && routed === location.hash) return;
  routed = location.hash;
  const [name = "", ...rest] = location.hash.replace(/^#\/?/, "").split("/");
  const arg = decode(rest.join("/"));
  if (name === "watch") return watch(arg);
  if (name === "setup") return offerSetup(rest.join("/"));
  state.setup = null;
  if (player.isOpen) closePlayer();
  if (name === "list") {
    if (state.listKey !== arg) { state.listKey = arg; renderList(); }
    return show("list");
  }
  show(TABS.includes(name) ? name : "home");
}

/** Opens the channel named in the address, for a shared link or the Forward button. */
function watch(id) {
  if (player.isOpen && player.channel.id === id) return;
  const c = state.catalog.channel(id);
  if (!c) { toast("That channel isn't in the list any more"); return go("#/", { replace: true }); }
  if (c.adult && !state.adultOpen) return go(`#/list/${encodeURIComponent(C.ADULT_KEY)}`, { replace: true }); // the warning comes first
  if (!current) show("home");
  const group = state.catalog.home.find((g) => g.channels.includes(c));
  const queue = group ? group.channels : [c];
  openPlayer(queue, Math.max(0, queue.indexOf(c)));
}

function play(queue, index) {
  openPlayer(queue, index);
  const hash = `#/watch/${encodeURIComponent(queue[index].id)}`;
  history.pushState({ n: ((history.state && history.state.n) || 0) + 1 }, "", hash);
  routed = hash;
}

function openPlayer(queue, index) {
  const active = document.activeElement;
  returnFocus = active && appEl.contains(active) && active !== document.body ? active : null;
  appEl.toggleAttribute("inert", true);
  player.open(queue, index);
  document.title = tr("{0} on Airwave IPTV", queue[index].name);
  checker.rest(); // the connection belongs to the picture now
}

function closePlayer() {
  player.close();
  document.title = "Airwave IPTV";
  checkSoon();
  appEl.toggleAttribute("inert", false);
  if (state.keys) focus(returnFocus && returnFocus.isConnected && visible(returnFocus) ? returnFocus : entryOf(current) || activeTab());
  returnFocus = null;
}

// ------------------------------------------------------------------- guide

// A guide file is tens of megabytes once unpacked: it is read in a worker where there are workers, and here where there are not.
let guideWorker = null, guideJobs = 0;
const guideWaiting = new Map();
function readGuideFile(job) {
  if (guideWorker === null) {
    try {
      guideWorker = new Worker(new URL("./guide-worker.js", import.meta.url), { type: "module" });
      guideWorker.onmessage = ({ data }) => {
        const waiting = guideWaiting.get(data.id);
        if (!waiting) return;
        guideWaiting.delete(data.id);
        if (data.got) waiting.resolve(data.got); else waiting.reject(new Error(data.failed));
      };
      guideWorker.onerror = () => { // it could not start: read here from now on, beginning with what it was asked
        guideWorker = false;
        for (const [, waiting] of guideWaiting) loadFile(waiting.job).then(waiting.resolve, waiting.reject);
        guideWaiting.clear();
      };
    } catch { guideWorker = false; }
  }
  if (!guideWorker) return loadFile(job);
  return new Promise((resolve, reject) => { const id = ++guideJobs; guideWaiting.set(id, { job, resolve, reject }); guideWorker.postMessage({ id, job }); });
}
const guide = new Guide({ channels: everyChannel, own: () => GUIDE_URL, home: () => state.taste.country, read: readGuideFile });

const player = new Player({
  guide: (channel) => (state.guide ? guide.scheduleFor(channel) : null),
  clockTime,
  card, plate, describe, caution,
  isFavourite: (id) => favSet.has(id),
  toggleFavourite,
  onPlayed: remember,
  onFailed: markFailed,
  latest: latestOf,
  hide: hideChannel,
  onChannel: (c) => {
    const hash = `#/watch/${encodeURIComponent(c.id)}`;
    history.replaceState(history.state, "", hash); routed = hash; // changing channel is not a new page: Back still leaves in one step
    document.title = tr("{0} on Airwave IPTV", c.name);
  },
  requestClose: () => (canGoBack() ? history.back() : go("#/", { replace: true })),
  focus: (el) => focus(el),
  keysMode: () => state.keys,
  toast,
  remind: (channel, p) => remind(channel, p),
  isReminded: (id, start) => reminders.isSet(id, start),
});
window.airwave = { player, state, guide, checker, reminders, pin }; // for poking at from the browser's console

// ------------------------------------------------------------------- focus

function visible(el) { return !el.closest("[inert], [hidden]") && el.getClientRects().length > 0; }
const focusables = (root) => [...root.querySelectorAll("[data-focus]")].filter(visible);
const firstIn = (root) => (root ? focusables(root)[0] || null : null);
/** Where the highlight lands on entering a screen: where it last was, else the first thing that isn't the Back button. */
const entryOf = (screen) => remembered(screen) || (screen && focusables(screen).find((el) => el.dataset.act !== "back")) || firstIn(screen);
const activeTab = () => rail.querySelector(".tab.active") || rail.querySelector(".tab");
const remembered = (holder) => (holder && holder._last && holder._last.isConnected && visible(holder._last) ? holder._last : null);

function setKeys(on) {
  if (state.keys === on) return;
  state.keys = on;
  document.body.classList.toggle("keys", on);
  const active = document.activeElement;
  if (!on && active && active.matches("[data-focus]:not(input)")) active.blur(); // a mouse or finger leaves no highlight behind
}

function focus(el, instant = false) {
  if (!el) return;
  el.focus({ preventScroll: true });
  reveal(el, instant);
}

function focusDefault() {
  if (welcome.open) return welcome.focusEntry();
  if (player.isOpen) return focus((player.panel && player.currentCard()) || firstIn(playerEl));
  focus(entryOf(current) || activeTab());
}

// The browser's own smooth scrolling sets up an animation for every scroll and tears it down after,
// each time working through the whole page's layers. A short glide of our own only moves the scroll
// position, which costs next to nothing per frame.
const gliding = new WeakMap();

// The one costly ornament is the frosted strip the rows of Home pass under. Devices known to be
// modest never get it (see index.html). Any other device is watched the first few times Home
// scrolls: if its frames come slowly, the strip goes plain, and stays plain on later visits.
const KEY_LITE = "airwave.lite";
const pace = { frames: [], decided: false };
window.airwave.pace = pace; window.airwave.watchPace = (delta) => watchPace(delta);
function watchPace(delta) {
  if (pace.decided || state.look !== "glass" || root.classList.contains("lite")) return;
  pace.frames.push(delta);
  if (pace.frames.length < 24) return; // a slow device gives few frames per scroll: don't keep it waiting for a verdict
  pace.decided = true;
  pace.middle = pace.frames.sort((a, b) => a - b)[12];
  if (pace.middle > 30) { root.classList.add("lite"); store.set(KEY_LITE, true); }
}

function glide(el, prop, to, instant) {
  to = Math.max(0, Math.round(to));
  const running = gliding.get(el);
  if (running && running[prop]) { cancelAnimationFrame(running[prop].frame); running[prop] = null; }
  const from = el[prop];
  if (instant || !moves() || Math.abs(to - from) < 2) { el[prop] = to; return; }
  const run = { frame: 0 }, started = performance.now(), length = 170;
  const watched = el === screens.home && prop === "scrollTop";
  let last = 0;
  const step = (now) => {
    const t = Math.min(1, (now - started) / length), eased = 1 - (1 - t) ** 3;
    el[prop] = from + (to - from) * eased;
    if (watched && last) watchPace(now - last);
    last = now;
    if (t < 1) run.frame = requestAnimationFrame(step); else (gliding.get(el) || {})[prop] = null;
  };
  gliding.set(el, { ...(running || {}), [prop]: run });
  run.frame = requestAnimationFrame(step);
}
/** A finger or a wheel takes over from a glide at once. */
for (const type of ["wheel", "touchstart", "pointerdown"]) {
  addEventListener(type, (e) => {
    for (let el = e.target instanceof Element ? e.target : null; el; el = el.parentElement) {
      const running = gliding.get(el);
      if (!running) continue;
      for (const prop of ["scrollLeft", "scrollTop"]) if (running[prop]) { cancelAnimationFrame(running[prop].frame); running[prop] = null; }
    }
  }, { passive: true, capture: true });
}

/** Scrolls so the highlighted item sits comfortably in view: rows keep their place under the header. */
function reveal(el, instant) {
  const track = el.closest(".track");
  if (track) {
    const pad = parseFloat(getComputedStyle(track).paddingLeft) || 0;
    const left = el.offsetLeft, right = left + el.offsetWidth, margin = el.offsetWidth * 0.8;
    let to = track.scrollLeft;
    if (left - pad - margin < to) to = Math.max(0, left - pad - margin);
    else if (right + margin > to + track.clientWidth) to = right + margin - track.clientWidth;
    if (to !== track.scrollLeft) glide(track, "scrollLeft", to, instant);
  }
  const screen = el.closest(".screen");
  if (!screen) return;
  const rowEl = el.closest(".row");
  if (rowEl && screen === screens.home && wide.matches) {
    glide(screen, "scrollTop", rowEl.offsetTop - spot.offsetHeight, instant);
    return;
  }
  const r = (rowEl || el).getBoundingClientRect(), s = screen.getBoundingClientRect();
  const above = s.height * 0.24, below = s.height * 0.16;
  // Measured from where a glide in progress is heading, not from where it has got to.
  const heading = gliding.get(screen)?.scrollTop ? screen._to ?? screen.scrollTop : screen.scrollTop;
  const drift = heading - screen.scrollTop;
  let to = null;
  if (r.top - drift < s.top + above) to = heading + (r.top - drift) - s.top - above;
  else if (r.bottom - drift > s.bottom - below) to = heading + (r.bottom - drift) - s.bottom + below;
  if (to !== null) { screen._to = Math.max(0, Math.min(to, screen.scrollHeight - screen.clientHeight)); glide(screen, "scrollTop", screen._to, instant); }
}

/** Lower is a better place to land when moving `dir` from rectangle a; Infinity is not that way at all. */
function distance(dir, a, b) {
  const gap = (lo1, hi1, lo2, hi2) => Math.max(0, lo2 - hi1, lo1 - hi2);
  let along, across;
  if (dir === "left") { if (b.right > a.left + 2) return Infinity; along = a.left - b.right; across = gap(a.top, a.bottom, b.top, b.bottom); }
  else if (dir === "right") { if (b.left < a.right - 2) return Infinity; along = b.left - a.right; across = gap(a.top, a.bottom, b.top, b.bottom); }
  else if (dir === "up") { if (b.bottom > a.top + 2) return Infinity; along = a.top - b.bottom; across = gap(a.left, a.right, b.left, b.right); }
  else { if (b.top < a.bottom - 2) return Infinity; along = b.top - a.bottom; across = gap(a.left, a.right, b.left, b.right); }
  const centres = dir === "left" || dir === "right" ? Math.abs((a.top + a.bottom) - (b.top + b.bottom)) : Math.abs((a.left + a.right) - (b.left + b.right));
  return along + across * 3 + centres * 0.005;
}

function move(dir, repeat) {
  const root = player.isOpen ? playerEl : appEl;
  const active = document.activeElement;
  const cur = active && root.contains(active) && active.matches("[data-focus]") && visible(active) ? active : null;
  if (!cur) return focusDefault();

  if (cur === guideView.grid && guideView.move(dir, repeat)) return;
  const inRail = rail.contains(cur);
  if (inRail && dir === (wide.matches ? "right" : "up")) return focus(entryOf(current), repeat); // back into the screen, where you left it

  const track = cur.closest(".track");
  if (track && (dir === "left" || dir === "right")) {
    const next = dir === "left" ? cur.previousElementSibling : cur.nextElementSibling;
    if (next) return focus(next, repeat);
    if (dir === "right") return; // the end of the row
  }
  // Between rows: the next row, at the place you last stood in it.
  const rowEl = cur.closest(".row");
  if (rowEl && (dir === "up" || dir === "down")) {
    const rows = [...rowEl.closest(".screen").querySelectorAll(".row")].filter((r) => !r.fill && r.querySelector("[data-focus]"));
    const next = rows[rows.indexOf(rowEl) + (dir === "down" ? 1 : -1)];
    if (next) { const t = next.querySelector(".track"); return focus(remembered(t) || firstIn(t), repeat); }
    if (dir === "down") return;
  }

  // In a grid the neighbours are known without measuring the whole page: the cards beside this one,
  // and the card nearest above or below in the next line. Only leaving the grid falls through.
  const inGrid = cur.parentElement && cur.parentElement.classList.contains("grid") ? cur.parentElement : null;
  if (inGrid) {
    const step = dir === "left" || dir === "up" ? "previousElementSibling" : "nextElementSibling";
    const top = cur.offsetTop;
    if (dir === "left" || dir === "right") {
      let next = cur[step];
      while (next && !next.matches("[data-focus]")) next = next[step];
      if (next && next.offsetTop === top) return focus(next, repeat);
      if (dir === "right") return; // the end of the line
    } else {
      const find = () => {
        let line = null, best = null, gap = Infinity;
        for (let el = cur[step]; el; el = el[step]) {
          if (!el.matches("[data-focus]") || el.offsetTop === top) continue;
          if (line === null) line = el.offsetTop;
          if (el.offsetTop !== line) break;
          const d = Math.abs(el.offsetLeft - cur.offsetLeft);
          if (d < gap) { gap = d; best = el; }
        }
        return best;
      };
      let best = find();
      if (!best && dir === "down" && inGrid.grow && inGrid.grow()) best = find(); // more of a long list
      if (best) return focus(best, repeat);
    }
  }

  // Stacked bands, such as the player's buttons above its channel list: up and down go from band
  // to band wherever in the band you are, landing where you last stood in it.
  const band = cur.closest("[data-group]");
  if (band && !inRail && !track?.closest(".row") && (dir === "up" || dir === "down")) {
    const from = band.getBoundingClientRect();
    let near = null, gap = Infinity;
    for (const g of root.querySelectorAll("[data-group]")) {
      if (g === band || g === rail || !firstIn(g)) continue;
      const r = g.getBoundingClientRect(), d = dir === "up" ? from.top - r.bottom : r.top - from.bottom;
      if (d >= -2 && d < gap) { gap = d; near = g; }
    }
    if (near) return focus(remembered(near) || near.querySelector(".now[data-focus], .selected[data-focus]") || firstIn(near), repeat);
  }

  // The menu is one step away in one direction only (left on a wide screen, down on a narrow one),
  // and inside it the highlight stays in it.
  const toMenu = wide.matches ? "left" : "down";
  const from = cur.getBoundingClientRect();
  let best = null, bestScore = Infinity;
  for (const el of inRail ? focusables(rail) : focusables(root)) {
    if (el === cur || (!inRail && dir !== toMenu && rail.contains(el))) continue;
    const score = distance(dir, from, el.getBoundingClientRect());
    if (score < bestScore) { best = el; bestScore = score; }
  }
  if (!best) {
    const g = cur.closest(".grid");
    if (dir === "down" && g && g.grow && g.grow()) return move(dir, repeat); // more of a long list
    return;
  }
  const group = best.closest("[data-group]");
  if (group && group !== cur.closest("[data-group]")) {
    if (group === rail) best = activeTab();
    else if (group.classList.contains("track")) best = remembered(group) || group.querySelector(".now[data-focus]") || firstIn(group);
    else if (group.classList.contains("pills")) best = remembered(group) || group.querySelector(".selected[data-focus]") || best;
    else best = remembered(group) || best;
  }
  focus(best, repeat);
}

document.addEventListener("focusin", (e) => {
  const el = e.target;
  if (!(el instanceof HTMLElement) || !el.matches("[data-focus]")) return;
  const screen = el.closest(".screen"); if (screen) screen._last = el;
  const group = el.closest("[data-group]"); if (group) group._last = el;
  if (el.channel && screen === screens.home) renderSpot(el.channel);
  if (el.channel && screen) light(lightOf(el.channel));
  // On the side menu the screen follows the highlight, as on a TV.
  if (state.keys && el.dataset.tab && el.dataset.tab !== state.tab && !player.isOpen) go(tabHash(el.dataset.tab), { replace: true });
});

// ------------------------------------------------------------------- input

const BACK_KEYS = new Set(["Escape", "Backspace", "BrowserBack", "GoBack"]);
const BACK_CODES = new Set([461, 10009]); // LG and Samsung remotes
const DIRECTIONS = { ArrowLeft: "left", ArrowRight: "right", ArrowUp: "up", ArrowDown: "down" };
const isTyping = (el) => el instanceof HTMLInputElement || el instanceof HTMLTextAreaElement;

function goBack() {
  const active = document.activeElement;
  if (isTyping(active)) active.blur();
  if (welcome.open) return welcome.back();
  if (guideView.close()) { if (state.keys && guideView.grid) focus(guideView.grid); return; }
  if (state.setup) return leaveSetup();
  if (current === screens.list) return canGoBack() ? history.back() : go("#/browse", { replace: true });
  if (current === screens.settings && state.settingsPage) return closeSettingsPage(); // out of a list of choices first
  if (current === screens.favourites && state.arranging) {
    const held = state.moving;
    if (held) state.moving = null; else state.arranging = false;
    renderFavourites();
    if (state.keys) held ? focusFavourite(held) : focus(screens.favourites.querySelector('[data-act="arrange"]'));
    return;
  }
  if (wide.matches && state.keys && !rail.contains(active)) return focus(activeTab()); // first Back: to the menu
  if (state.tab !== "home") { go("#/", { replace: true }); if (state.keys) focus(activeTab()); }
}

// ------------------------------------------------------------ key help

const HELP = () => [
  [tr("In the lists"), [
    [tr("Arrow keys"), tr("Move around")],
    ["Enter", tr("Play the channel, or choose")],
    [tr("Hold Enter"), tr("Add to Favourites, or take out")],
    ["Esc / Backspace", tr("Back")],
    ["?", tr("This list")],
  ]],
  [tr("While watching"), [
    ["\u2191 \u2193", tr("Previous and next channel")],
    ["Enter", tr("Controls and the channel list")],
    ["Space / K", tr("Pause and play")],
    ["M", tr("Sound off and on")],
    ["+ \u2212", tr("Volume")],
    ["F", tr("Full screen")],
    ["P", tr("Small window")],
    ["0 – 9", tr("Type a channel's number")],
    ["Esc / Backspace", tr("Back")],
  ]],
];
let helpEl = null, helpFrom = null;

function showHelp() {
  if (helpEl) return;
  helpFrom = document.activeElement;
  const close = h("button", { class: "pill selected", type: "button", text: tr("Close") });
  helpEl = h("div", { class: "help", role: "dialog", "aria-modal": "true", "aria-label": tr("Keyboard shortcuts") },
    h("div", { class: "help-card" },
      h("h2", { class: "heading", text: tr("Keys") }),
      h("div", { class: "help-groups" }, ...HELP().map(([title, keys]) => h("section", null,
        h("h3", { text: title }),
        h("dl", null, ...keys.flatMap(([key, does]) => [h("dt", null, h("kbd", { text: key })), h("dd", { text: does })]))))),
      close));
  helpEl.addEventListener("click", (e) => { if (e.target === helpEl || e.target === close) hideHelp(); });
  document.body.append(helpEl);
  close.focus({ preventScroll: true });
}

function hideHelp() {
  if (!helpEl) return;
  helpEl.remove(); helpEl = null;
  if (helpFrom && helpFrom.isConnected) helpFrom.focus({ preventScroll: true });
  helpFrom = null;
}

let held = null; // the card Enter went down on, and whether the long press already fired
window.addEventListener("keydown", (e) => {
  if (e.altKey || e.ctrlKey || e.metaKey) return;
  swallowClick = false;
  const typing = isTyping(e.target);
  const back = BACK_KEYS.has(e.key) || BACK_CODES.has(e.keyCode);
  if (helpEl) { // the list of keys is up: any way of saying "done" closes it, nothing else gets through
    e.preventDefault();
    if (back || e.key === "Enter" || e.key === " " || e.key === "?") hideHelp();
    return;
  }
  if (state.due && !typing && (back || e.key === "Enter")) { // a reminder is up: these two keys belong to it
    e.preventDefault(); e.stopPropagation();
    if (!e.repeat) { if (back) dismissDue(); else watchDue(); }
    return;
  }
  if (padEl && padEl.isConnected && !padEl.closest("[inert]") && !typing && !player.isOpen && (/^\d$/.test(e.key) || e.key === "Backspace")) { e.preventDefault(); if (!e.repeat) padEl.type(e.key); return; }
  if (e.key === "?" && !typing) { e.preventDefault(); showHelp(); return; }
  if (back && typing && e.key === "Backspace") return; // deleting a letter
  const dir = DIRECTIONS[e.key];
  if (dir || e.key === "Enter" || back) setKeys(true);

  if (player.isOpen) {
    const used = player.onKey(e, back);
    if (used === "back") { e.preventDefault(); player.hooks.requestClose(); return; }
    if (used) { e.preventDefault(); return; }
  } else if (back) {
    e.preventDefault();
    return goBack();
  }

  if (dir && !player.isOpen && state.arranging && state.moving && current === screens.favourites) {
    e.preventDefault(); // while a channel is in hand the arrows move it, not the highlight
    if (dir === "left" || dir === "right") moveFavourite(state.moving, dir === "left" ? -1 : 1);
    return;
  }
  if (dir) {
    if (typing) { // the caret moves inside the text first
      const { selectionStart: at, selectionEnd: end, value } = e.target;
      if ((dir === "left" && (at > 0 || end > 0)) || (dir === "right" && at < value.length)) return;
    }
    e.preventDefault();
    return move(dir, e.repeat);
  }
  if (e.key !== "Enter") return;
  if (document.activeElement === guideView.grid) { e.preventDefault(); if (!e.repeat) guideView.enter(); return; }
  if (typing && e.target !== searchInput) return; // a form of its own
  if (typing) { // done typing: on to the results
    const first = searchResults && searchResults.querySelector("[data-focus]");
    if (first) { e.preventDefault(); focus(first); }
    return;
  }
  const el = document.activeElement;
  if (e.repeat) e.preventDefault(); // a held key must not press the button again and again
  if (player.isOpen || !el || !el.channel || !content.contains(el)) return;
  e.preventDefault(); // channels act on release, so holding can mean "keep this one"
  if (!e.repeat) held = { el, fired: false };
  else if (held && held.el === el && !held.fired) { held.fired = true; if (!state.arranging) toggleFavourite(el.channel); }
}, true);

window.addEventListener("keyup", (e) => {
  if (e.key !== "Enter" || !held) return;
  const { el, fired } = held;
  held = null;
  if (!fired && el === document.activeElement && el.isConnected) playFrom(el);
}, true);

function playFrom(el) {
  if (state.arranging && screens.favourites.contains(el)) return arrangeTap(el.channel);
  const holder = el.closest(".track, .grid");
  const queue = holder && holder.queue && holder.queue.length ? holder.queue : [el.channel];
  let index = queue.indexOf(el.channel);
  if (index < 0) index = queue.findIndex((c) => c.id === el.channel.id);
  play(index < 0 ? [el.channel] : queue, Math.max(0, index));
}

// A mouse or finger takes over from the keys the moment it is used.
let lastPointer = null, press = null, swallowClick = false;
const cancelPress = () => { if (press) { clearTimeout(press.timer); press = null; } };
window.addEventListener("pointermove", (e) => {
  if (press && Math.abs(e.clientX - press.x) + Math.abs(e.clientY - press.y) > 12) cancelPress(); // a swipe, not a hold
  if (lastPointer && Math.abs(e.clientX - lastPointer.x) + Math.abs(e.clientY - lastPointer.y) < 6) return; // the page scrolling under a still pointer
  if (lastPointer) setKeys(false);
  lastPointer = { x: e.clientX, y: e.clientY };
}, { passive: true });
window.addEventListener("pointerup", cancelPress, { passive: true });
window.addEventListener("pointercancel", cancelPress, { passive: true });
window.addEventListener("pointerdown", (e) => {
  setKeys(false);
  document.body.classList.toggle("touch", e.pointerType !== "mouse"); // fingers get bigger targets, in the middle of the picture
  swallowClick = false;
  cancelPress();
  const el = e.target instanceof Element && e.target.closest(".card");
  if (e.pointerType === "mouse" || !el || !el.channel || !content.contains(el)) return;
  press = { x: e.clientX, y: e.clientY, timer: setTimeout(() => { press = null; swallowClick = true; toggleFavourite(el.channel); }, 550) }; // touch and hold
}, { passive: true });

content.addEventListener("mouseover", (e) => {
  const el = e.target instanceof Element && e.target.closest(".card");
  if (el && el.channel && !state.keys && current === screens.home) renderSpot(el.channel);
  if (el && el.channel && !state.keys) light(lightOf(el.channel));
});

appEl.addEventListener("contextmenu", (e) => {
  const el = e.target instanceof Element && e.target.closest(".card");
  if (!el || !el.channel) return;
  e.preventDefault();
  if (swallowClick) return; // the long touch above got there first
  cancelPress();
  swallowClick = e.pointerType !== "mouse" && e.button !== 2; // a finger lifting afterwards must not also open the channel
  toggleFavourite(el.channel);
});

document.addEventListener("click", (e) => {
  if (!(e.target instanceof Element) || playerEl.contains(e.target)) return;
  if (swallowClick) { swallowClick = false; e.preventDefault(); return; }
  const link = e.target.closest('a[href^="#/"]');
  if (link) { e.preventDefault(); return go(link.getAttribute("href")); }
  const line = e.target.closest(".setting");
  if (line && line.pick) return line.pick();
  const el = e.target.closest("[data-tab], [data-go], [data-act], .card");
  if (!el) return;
  if (el.dataset.tab) return go(tabHash(el.dataset.tab), { replace: true });
  if (el.dataset.go) return go(el.dataset.go);
  if (el.channel) return playFrom(el);
  switch (el.dataset.act) {
    case "back": case "leave": return goBack();
    case "adult-open":
      state.adultOpen = true;
      renderList();
      if (state.keys) focusDefault();
      return;
    case "arrange":
      state.arranging = !state.arranging; state.moving = null;
      renderFavourites();
      if (state.keys) focus(screens.favourites.querySelector('[data-act="arrange"]'));
      return;
    case "browse":
      state.browse = el.dataset.browse;
      renderBrowse();
      if (state.keys) focus(screens.browse.querySelector(".pill.selected"));
      return;
    case "refresh":
      if (!state.catalog) bootWait();
      return refresh().then((result) => {
        if (result === "changed") toast(tr("Channel list updated: {0}", count(state.catalog.channels.length)));
        else if (result === "same") toast(tr("The channel list is up to date"));
      });
    case "guide-on": setGuide(true); renderGuidePage(); return;
    case "help": showHelp(); break;
    case "install":
      if (installEvent) { installEvent.prompt(); installEvent = null; renderSettings(); }
      return;
  }
});

window.addEventListener("popstate", () => { if (welcome.open) welcome.popped(); else route(); });
window.addEventListener("hashchange", () => route());
window.addEventListener("beforeinstallprompt", (e) => { e.preventDefault(); installEvent = e; renderSettings(); });
window.addEventListener("appinstalled", () => { installEvent = null; renderSettings(); toast(tr("Airwave is installed on this device.")); });
document.addEventListener("visibilitychange", () => {
  if (document.hidden && pin.isSet && state.adultOpen) { state.adultOpen = false; if (current === screens.list) renderList(); } // behind a PIN the list closes when the page is left
  if (document.hidden) checker.rest(); else { reminders.look(); minute(); }
  if (!document.hidden && state.catalog && Date.now() - state.catalog.updatedAt > STALE_MS) refresh();
});

// --------------------------------------------------------------- the first visit

/** Where this browser says it is: its region and its language, as the channel list names them. */
const device = (() => {
  try {
    const here = new Intl.Locale(navigator.language);
    return { country: here.region || null, language: new Intl.DisplayNames(["en"], { type: "language" }).of(here.language) };
  } catch { return {}; }
})();
const inEnglish = (code) => { try { return new Intl.DisplayNames(["en"], { type: "region" }).of(code) || code; } catch { return code; } };
const welcome = new Welcome({
  h, icon, ICON, tr, tongue, focus, appEl, under: [rail, content], device, start: C.DEFAULT_TASTE,
  keys: () => state.keys, taste: () => state.taste, choose: setTaste,
  country: countryName, english: inEnglish, language: languageName, flag: C.flag,
  sorry: () => toast(tr("Couldn't fetch the channel list. Check the connection and try again.")),
  done: () => {
    store.set(KEY_WELCOMED, true);
    if (!state.catalog && !state.error) bootWait();
    if (state.keys) focusDefault();
    minute();
  },
});
const GREETING_MS = 1100; // how long the splash stays before the welcome: long enough to be seen, not to be waited for

async function greet() {
  store.set(KEY_WELCOMED, false);
  welcome.show();
  const left = moves() ? GREETING_MS - performance.now() : 0;
  if (left > 0) await new Promise((resolve) => setTimeout(resolve, left));
  endSplash();
}

// ------------------------------------------------------------------- start

async function start() {
  loadUser();
  const first = isFirstVisit(store, [KEY_CHECKED, KEY_TASTE, KEY_FAV, KEY_RECENT, KEY_LISTS, KEY_LOOK, KEY_WORDS], location.hash);
  if (await useWords(state.words) !== "en") dressPage(rail, playerEl, $("splash"));
  root.lang = tongue();
  useHealth(store.get(KEY_HEALTH, null));
  loadHealth();
  if (looksLikeTv) setKeys(true);
  if (first) greet();
  if ("serviceWorker" in navigator) navigator.serviceWorker.register("/tv/sw.js", { scope: "/tv/" }).catch(() => { /* the app works without it */ });

  // What was saved last time shows at once; the network is asked afterwards.
  await loadOwnSaved();
  const saved = await readSaved(await listCache());
  if (saved.main) {
    try { apply(await build(saved)); } catch { saved.main = null; }
  }
  if (!saved.main || Date.now() - saved.at > STALE_MS) await refresh(); else loadOwn(false);
  minute();
  setInterval(minute, 60_000);
}

start();
