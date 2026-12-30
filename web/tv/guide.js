// The programme guide: what is on a channel now, what comes next and later.
//
// Nobody publishes one free guide for every channel, so this reads the few public ones there are
// and shows a programme only when a guide really covers the present moment. A channel no guide
// knows shows nothing, and so does one whose guide has fallen behind.
//
// The rules in this file (how names are compared, how a guide file is read, what counts as "on
// now") are the same ones the Android app uses in data/Guide.kt. One shared set of examples,
// app/src/test/resources/fixture/guide.json, holds both to the same answers.

export const BEHIND_MS = 60 * 60 * 1000;       // programmes that ended within the last hour are kept, so a late look still knows what is on
export const AHEAD_MS = 24 * 60 * 60 * 1000;   // and nothing further ahead than a day
export const FRESH_MS = 3 * 60 * 60 * 1000;    // a guide file is asked for again after this long
export const RECHECK_MS = 20 * 60 * 1000;      // or this soon, when it has nothing for a channel it should know
export const SOON_MS = 2 * 60 * 60 * 1000;     // with nothing on now, "next" is only worth showing if it starts this soon
export const LATER = 6;                        // how many programmes after "next" the guide page lists
export const DESC_MAX = 600;

/**
 * Guide files in XMLTV, the format TV guides are exchanged in. Each is tried for the channels of
 * its country (or all of them when it names none), in this order, until one knows what is on.
 *  - names: channels are found by name. Only for a guide whose ids are its own.
 *  - readable: false marks a host that does not let web pages read the file. The Android app reads
 *    it all the same. Here Broadcast Atlas is asked through its schedule service instead (see
 *    ATLAS_API), which is open to web pages, and any other such file is passed over.
 */
export const FILES = [
  { key: "in", url: "https://raw.githubusercontent.com/mitthu786/tvepg/main/epg.xml.gz", country: "IN", names: true, credit: "TechieSneh's guide for India" },
  { key: "atlas", url: "https://broadcastatlas.com/guide.xml.gz", country: null, names: false, credit: "Broadcast Atlas", readable: false },
  { key: "us", url: "https://epg.kanya.io/us/guide.xml.gz", country: "US", names: false, credit: "epg.kanya.io", readable: false },
];
/** Broadcast Atlas answers for one channel at a time, by the same ids iptv-org gives channels. Open to web pages. */
export const ATLAS_API = "https://broadcastatlas.com/api/v1/channels/";
const ATLAS_ID = /^[A-Za-z0-9]+\.[a-z]{2}(@[A-Za-z0-9]+)?$/;
const NONE_KEEP_MS = 6 * 60 * 60 * 1000;       // a channel Broadcast Atlas does not know is not asked about again for this long
const PAUSE_MS = 2 * 60 * 1000;                // after "too many requests" or a failure

// ------------------------------------------------------------------ names

const DROPPED = new Set(["hd", "sd", "fhd", "uhd", "4k", "tv", "channel"]);
function words(name) {
  return String(name || "").replace(/\([^)]*\)|\[[^\]]*\]/g, " ").replace(/&/g, " and ").replace(/[^a-zA-Z0-9]+/g, " ").toLowerCase().split(" ").filter((w) => w !== "");
}
/** A name as written, less its punctuation and case: "Kairali WE TV" and "kairali we tv (576p)" are the same channel. */
export function strictKey(name) { return words(name).join(""); }
/** The same, also deaf to "HD", "TV" and the like: "Asianet Movies HD" is "Asianet Movies". */
export function looseKey(name) { return words(name).filter((w) => !DROPPED.has(w)).join(""); }

const baseOf = (id) => { const at = id.indexOf("@"); return at < 0 ? id : id.slice(0, at); };

// ------------------------------------------------------------------ times

function utc(y, mo, d, h, mi, s) {
  if (y < 1970 || mo < 1 || mo > 12 || d < 1 || d > 31 || h > 23 || mi > 59 || s > 59) return NaN;
  return Date.UTC(y, mo - 1, d, h, mi, s);
}
const offsetMs = (sign, h, m) => (sign === "-" ? -1 : 1) * (Number(h) * 60 + Number(m)) * 60_000;

const XMLTV_TIME = /^ *(\d{4})(\d{2})(\d{2})(\d{2})?(\d{2})?(\d{2})? *(?:([+-])(\d{2}):?(\d{2}))?/;
/** "20261225183000 +0530" as milliseconds since 1970, or NaN. A time without a zone is taken as UTC. */
export function timeOf(text) {
  const m = XMLTV_TIME.exec(text || "");
  if (!m) return NaN;
  const t = utc(Number(m[1]), Number(m[2]), Number(m[3]), Number(m[4] || 0), Number(m[5] || 0), Number(m[6] || 0));
  return m[7] ? t - offsetMs(m[7], m[8], m[9]) : t;
}

const ISO_TIME = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?(?:Z|([+-])(\d{2}):?(\d{2}))?$/;
/** "2026-12-25T17:30:00.000Z" as milliseconds since 1970, or NaN. */
export function isoTime(text) {
  const m = ISO_TIME.exec(text || "");
  if (!m) return NaN;
  const t = utc(Number(m[1]), Number(m[2]), Number(m[3]), Number(m[4]), Number(m[5]), Number(m[6] || 0));
  return m[7] ? t - offsetMs(m[7], m[8], m[9]) : t;
}

// ------------------------------------------------------------------- text

const ENTITY = /&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|amp|lt|gt|quot|apos|nbsp);/g;
const NAMED = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", nbsp: " " };
function entity(whole, e) {
  if (e[0] !== "#") return NAMED[e];
  const n = e[1] === "x" ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10);
  return n > 0 && n <= 0x10ffff && (n < 0xd800 || n > 0xdfff) ? String.fromCodePoint(n) : "";
}
function plain(s) {
  if (s.includes("<")) s = s.replace(/<[^>]*>/g, " ");
  return s.includes("&") ? s.replace(ENTITY, entity) : s;
}
/** What a piece of XML says once its wrapping, stray tags and entities are gone. */
export function textOf(raw) {
  let s = raw || "", out = "";
  for (let i = 0; ;) {
    const open = s.indexOf("<![CDATA[", i);
    if (open < 0) { out += plain(s.slice(i)); break; }
    out += plain(s.slice(i, open));
    const close = s.indexOf("]]>", open + 9);
    if (close < 0) { out += s.slice(open + 9); break; }
    out += s.slice(open + 9, close); // taken as written: that is what the wrapping is for
    i = close + 3;
  }
  out = out.replace(/[ \t\r\n]+/g, " ");
  return out.replace(/^ /, "").replace(/ $/, "");
}

function clip(text) {
  if (text.length <= DESC_MAX) return text;
  let end = DESC_MAX;
  const last = text.charCodeAt(end - 1);
  if (last >= 0xd800 && last <= 0xdbff) end--; // never half of a pair
  return text.slice(0, end).replace(/ $/, "") + "…";
}

// ------------------------------------------------------------ reading XML

const ATTR = {
  id: /\sid\s*=\s*(?:"([^"]*)"|'([^']*)')/,
  start: /\sstart\s*=\s*(?:"([^"]*)"|'([^']*)')/,
  stop: /\sstop\s*=\s*(?:"([^"]*)"|'([^']*)')/,
  channel: /\schannel\s*=\s*(?:"([^"]*)"|'([^']*)')/,
};
function attr(tag, name) {
  const m = ATTR[name].exec(tag);
  return m ? textOf(m[1] !== undefined ? m[1] : m[2]) : "";
}
const endsName = (c) => c === " " || c === ">" || c === "/" || c === "\t" || c === "\n" || c === "\r";

/** The text of the first <name> inside an element, or "". */
export function child(el, name, from = 0) {
  const open = "<" + name;
  let i = el.indexOf(open, from);
  while (i >= 0 && !endsName(el.charAt(i + open.length))) i = el.indexOf(open, i + 1);
  if (i < 0) return "";
  const gt = el.indexOf(">", i);
  if (gt < 0 || el.charAt(gt - 1) === "/") return "";
  const end = el.indexOf("</" + name, gt);
  return end < 0 ? "" : textOf(el.slice(gt + 1, end));
}

const TOO_LONG = 2_000_000; // an element that never closes is skipped rather than collected for ever
const TAIL = 16;

/**
 * Finds the <channel> and <programme> elements in XMLTV text handed over piece by piece. It is a
 * lenient reader, not an XML parser: guides in the wild are often not quite well-formed, and all
 * that is wanted from them is these two elements.
 */
export class Scanner {
  /** onChannel(id, names). onProgramme(channelId, start, stop, element), the times as XMLTV writes them. */
  constructor(onChannel, onProgramme) { this.buf = ""; this.onChannel = onChannel; this.onProgramme = onProgramme; }
  push(text) { if (text) { this.buf += text; this.drain(false); } }
  end() { this.drain(true); this.buf = ""; }

  drain(last) {
    const buf = this.buf;
    let at = 0, keep = -1;
    let c = buf.indexOf("<channel", 0), p = buf.indexOf("<programme", 0);
    for (;;) {
      const isChannel = c >= 0 && (p < 0 || c < p);
      const pick = isChannel ? c : p;
      if (pick < 0) break;
      const name = isChannel ? "channel" : "programme";
      const after = pick + 1 + name.length;
      if (after >= buf.length) { keep = pick; break; }
      let end = -1;
      if (!endsName(buf.charAt(after))) end = after; // "<channels>": not ours
      else {
        const gt = buf.indexOf(">", after);
        if (gt >= 0 && buf.charAt(gt - 1) === "/") { end = gt + 1; this.element(isChannel, buf.slice(pick, end)); }
        else if (gt >= 0) {
          const close = buf.indexOf("</" + name + ">", gt);
          if (close >= 0) { end = close + name.length + 3; this.element(isChannel, buf.slice(pick, end)); }
        }
        if (end < 0) {
          if (buf.length - pick > TOO_LONG) end = after; else { keep = pick; break; }
        }
      }
      at = end;
      if (isChannel) { c = buf.indexOf("<channel", at); if (p >= 0 && p < at) p = buf.indexOf("<programme", at); }
      else { p = buf.indexOf("<programme", at); if (c >= 0 && c < at) c = buf.indexOf("<channel", at); }
    }
    if (last) return;
    // What is left is either an element still arriving, or nothing but a tail that might be the start of a tag name.
    this.buf = keep >= 0 ? buf.slice(keep) : buf.slice(Math.max(at, buf.length - TAIL));
  }

  element(isChannel, el) {
    const gt = el.indexOf(">");
    const tag = el.slice(0, gt + 1);
    if (!isChannel) return this.onProgramme(attr(tag, "channel"), attr(tag, "start"), attr(tag, "stop"), el);
    const names = [];
    const open = "<display-name";
    for (let i = el.indexOf(open); i >= 0; i = el.indexOf(open, i + 1)) {
      const name = child(el, "display-name", i);
      if (name) names.push(name);
    }
    this.onChannel(attr(tag, "id"), names);
  }
}

/**
 * Pairs a guide's channels with ours and keeps the programmes worth keeping.
 * Ours: [[id, name], ...], only the channels this guide may speak for. A guide channel is ours
 * when its id is ours (case aside), failing that when its id less the feed is, and failing that,
 * where the guide is one read by name, when its name is, as written or loosely.
 */
export class Reading {
  constructor(ours, byName, now) {
    this.ours = ours; this.byName = byName; this.now = now;
    this.byId = new Map(); this.byBase = new Map(); this.byStrict = new Map(); this.byLoose = new Map();
    this.declared = new Set();
    this.wanted = null;       // guide id -> programmes kept, once the channels have all been seen
    this.choices = new Map(); // our id -> guide ids that may stand for it
    this.ourIds = null;
  }

  static add(map, key, value) { if (!key) return; const list = map.get(key); if (list) { if (!list.includes(value)) list.push(value); } else map.set(key, [value]); }

  channel(id, names) {
    if (!id || this.wanted) return; // (a channel declared after the programmes began is one this reader never heard of)
    this.declared.add(id);
    const lower = id.toLowerCase();
    Reading.add(this.byId, lower, id);
    Reading.add(this.byBase, baseOf(lower), id);
    if (this.byName) for (const name of names) { Reading.add(this.byStrict, strictKey(name), id); Reading.add(this.byLoose, looseKey(name), id); }
  }

  settle() {
    this.wanted = new Map();
    this.ourIds = new Map();
    for (const [id, name] of this.ours) {
      const lower = id.toLowerCase();
      Reading.add(this.ourIds, lower, id);
      Reading.add(this.ourIds, baseOf(lower), id);
      let found = this.byId.get(lower) || this.byBase.get(baseOf(lower));
      if (!found && this.byName) {
        // "Colors" may be listed as "Colors" and as "Colors HD", and only one of the two kept up to date: both are candidates.
        const exact = this.byStrict.get(strictKey(name)), near = this.byLoose.get(looseKey(name));
        found = exact && near ? exact.concat(near.filter((g) => !exact.includes(g))) : exact || near;
      }
      if (!found) continue;
      this.choices.set(id, found);
      for (const g of found) if (!this.wanted.has(g)) this.wanted.set(g, []);
    }
  }

  programme(guideId, start, stop, el) {
    if (!this.wanted) this.settle();
    let kept = this.wanted.get(guideId);
    if (kept === undefined) {
      // A guide that never declared this channel: ours only if the id itself is.
      kept = null;
      if (guideId && !this.declared.has(guideId)) {
        const lower = guideId.toLowerCase();
        const mine = this.ourIds.get(lower) || this.ourIds.get(baseOf(lower));
        if (mine) { kept = []; for (const id of mine) if (!this.choices.has(id)) this.choices.set(id, [guideId]); }
      }
      this.wanted.set(guideId, kept);
    }
    if (!kept) return;
    const from = timeOf(start), to = timeOf(stop);
    if (!(to > from) || to <= this.now - BEHIND_MS || from >= this.now + AHEAD_MS) return;
    const title = child(el, "title");
    if (!title) return;
    kept.push([from, to, title, child(el, "sub-title"), clip(child(el, "desc")), child(el, "category")]);
  }

  /** Our id -> its programmes in order, as [start, stop, title, subtitle, description, category]. */
  result() {
    if (!this.wanted) this.settle();
    const out = {};
    for (const [id, guides] of this.choices) {
      // Of several candidates, the one that knows what is on now; between equals, the one that knows more.
      let best = null, score = 0;
      for (const g of guides) {
        const kept = this.wanted.get(g);
        if (!kept || !kept.length) continue;
        const list = tidy(kept), worth = (onNow(list, this.now) ? 1_000_000 : 0) + list.length;
        if (worth > score) { best = list; score = worth; }
      }
      if (best) out[id] = best;
    }
    return out;
  }
}

/** In order of starting, one programme per starting time. */
export function tidy(list) {
  const sorted = list.slice().sort((a, b) => a[0] - b[0] || a[1] - b[1]);
  return sorted.filter((p, i) => i === 0 || p[0] !== sorted[i - 1][0]);
}

/** Broadcast Atlas's answer for one channel, in the same shape. */
export function fromAtlas(json, now) {
  const out = [];
  for (const p of (json && json.programmes) || []) {
    const from = isoTime(p.start), to = isoTime(p.stop);
    const title = textOf(typeof p.title === "string" ? p.title : "");
    if (!(to > from) || to <= now - BEHIND_MS || from >= now + AHEAD_MS || !title) continue;
    const say = (v) => textOf(typeof v === "string" ? v : "");
    out.push([from, to, title, say(p.subtitle), clip(say(p.description)), say(p.category)]);
  }
  return tidy(out);
}

/**
 * What a list of programmes says about this moment: { now, next, later }, or null when it says
 * nothing: the list has run out, or has not reached the present yet.
 */
export function onNow(list, at) {
  if (!list) return null;
  let i = 0;
  while (i < list.length && list[i][1] <= at) i++;
  if (i === list.length) return null;
  const now = list[i][0] <= at ? list[i] : null;
  const n = now ? i + 1 : i;
  const next = n < list.length ? list[n] : null;
  if (!now && !(next && next[0] - at <= SOON_MS)) return null;
  return { now, next, later: list.slice(n + 1, n + 1 + LATER) };
}

// --------------------------------------------------------- reading a file

export function fnv(bytes) {
  let h = 0x811c9dc5;
  for (let i = 0; i < bytes.length; i++) { h ^= bytes[i]; h = Math.imul(h, 0x01000193); }
  return (h >>> 0).toString(36) + ":" + bytes.length;
}

/**
 * Downloads one guide file and reads it. { unchanged: true } when it is byte for byte the one
 * read last time (the caller says which by `seen`), else { seen, map }. Runs in guide-worker.js
 * where the browser has workers, so a 30 MB guide never holds up the picture.
 */
export async function loadFile({ url, names, ours, now, seen }, fetcher = fetch) {
  const response = await fetcher(url, { cache: "no-cache", credentials: "omit", mode: "cors" });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  const bytes = new Uint8Array(await response.arrayBuffer());
  const mark = fnv(bytes);
  if (mark === seen) return { unchanged: true };
  const reading = new Reading(ours, names, now);
  const scanner = new Scanner((id, n) => reading.channel(id, n), (g, a, b, el) => reading.programme(g, a, b, el));
  let stream = new Blob([bytes]).stream();
  if (bytes[0] === 0x1f && bytes[1] === 0x8b) {
    if (typeof DecompressionStream === "undefined") throw new Error("This browser cannot unpack the guide");
    stream = stream.pipeThrough(new DecompressionStream("gzip"));
  }
  const decoder = new TextDecoder("utf-8");
  const reader = stream.getReader();
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    scanner.push(decoder.decode(value, { stream: true }));
  }
  scanner.push(decoder.decode());
  scanner.end();
  return { seen: mark, map: reading.result() };
}

// ------------------------------------------------------------- the guide

/** Kept between visits where the browser allows it, so a return within a few hours downloads nothing. */
export const shelf = {
  async get(key) {
    try { const hit = await (await caches.open("airwave-guide")).match("/guide/" + key); return hit ? await hit.json() : null; } catch { return null; }
  },
  async put(key, value) {
    try { await (await caches.open("airwave-guide")).put("/guide/" + key, new Response(JSON.stringify(value), { headers: { "content-type": "application/json" } })); } catch { /* this visit only */ }
  },
};

/**
 * Answers "what is on this channel?" from the guides above.
 *   channels(): every channel in the list, as { id, name, country }.
 *   own(): the address of the viewer's own XMLTV guide, or "". It is asked first, for every channel.
 *   read(job): loadFile, or the same thing done in a worker.
 */
export class Guide {
  constructor({ channels, own = () => "", home = () => "IN", read = loadFile, clock = Date.now, fetcher = (...a) => fetch(...a), store = shelf, files = FILES }) {
    Object.assign(this, { channels, own, home, read, clock, fetcher, store, files });
    this.held = new Map();   // file key -> { url, seen, checked, map, tried, busy }
    this.asked = new Map();  // channel id -> { at, list } from Broadcast Atlas
    this.pausedUntil = 0;
    this.board = null;       // channel id -> { list, credit }: every channel some guide covers just now
    this.filling = null;
  }

  /** The country whose guide may speak for a channel. One from the viewer's own playlist rarely says where it is from: it is taken to be from home. */
  countryOf(channel) { return channel.country || (channel.list ? this.home() || "" : ""); }

  /**
   * Reads the guides for all channels at once, for the cards and the guide page. `mayDownload` is
   * false on mobile data: then only what the device already holds is used. Only guides a page may
   * read whole are asked; the player asks Broadcast Atlas for its one channel as before.
   */
  fill(mayDownload = true, tell = () => {}) {
    if (this.filling) return this.filling;
    this.filling = (async () => {
      const all = this.channels();
      if (!all.length) return;
      const own = (this.own() || "").trim(), home = this.home();
      const sources = [...(own ? [{ key: "own", url: own, country: null, names: true, credit: "your own guide" }] : []),
        ...this.files.filter((f) => f.readable !== false && (!f.country || f.country === home))];
      const out = new Map(), now = this.clock();
      for (const source of sources) {
        const held = await this.hold(source);
        const age = now - held.checked, asked = this.askedOf(source);
        const ranOut = () => { const lists = Object.values(held.map); return lists.filter((l) => onNow(l, now)).length * 2 < lists.length; };
        if (mayDownload && (!held.map || age > FRESH_MS || held.asked !== asked || (age > RECHECK_MS && ranOut()))) await this.refresh(source, held);
        if (!held.map) continue;
        for (const c of all) {
          if (source.country && this.countryOf(c) !== source.country) continue;
          const list = held.map[c.id], on = list && onNow(list, now);
          if (!on) continue;
          const had = out.get(c.id), before = had && onNow(had.list, now);
          if (!had || (on.now && on.next && !(before && before.now && before.next))) out.set(c.id, { list, credit: source.credit });
        }
        this.board = new Map(out);
        tell();
      }
      if (!this.board) this.board = new Map();
    })().catch(() => { /* tried again at the next round */ }).finally(() => { this.filling = null; tell(); });
    return this.filling;
  }

  /** The title that is on now on each channel the board knows. */
  titles() {
    const at = this.clock(), out = new Map();
    if (this.board) for (const [id, s] of this.board) { const on = onNow(s.list, at); if (on && on.now) out.set(id, on.now[2]); }
    return out;
  }

  /** How many channels of the viewer's own playlists a guide is read for: when that changes, it has to be read again. */
  askedOf(source) { return this.channels().filter((c) => c.list && (!source.country || this.countryOf(c) === source.country)).length; }

  async hold(source) {
    let held = this.held.get(source.key);
    if (!held || held.url !== source.url) {
      held = { url: source.url, seen: null, checked: 0, map: null, tried: 0, busy: null, asked: 0 };
      this.held.set(source.key, held);
      held.restored = this.store.get(source.key).then((saved) => {
        if (saved && saved.url === source.url && saved.map) Object.assign(held, { seen: saved.seen, checked: saved.checked, map: saved.map, asked: saved.asked || 0 });
      });
    }
    await held.restored;
    return held;
  }

  sourcesFor(channel) {
    const own = (this.own() || "").trim();
    const list = this.files.filter((f) => !f.country || f.country === this.countryOf(channel));
    return own ? [{ key: "own", url: own, country: null, names: true, credit: "your own guide" }, ...list] : list;
  }

  /**
   * { list, credit } for a channel some guide covers at this moment, else null. Never throws.
   * The first guide that knows both what is on and what follows is the one used. One that knows
   * only part (a guide that holds a single day runs dry towards midnight) gives way to a later
   * guide that knows more, and is used when none does.
   */
  async scheduleFor(channel) {
    let partial = null;
    for (const source of this.sourcesFor(channel)) {
      try {
        const list = source.readable !== false ? await this.fromFile(source, channel) : source.key === "atlas" ? await this.atlas(channel) : null;
        const on = list && onNow(list, this.clock());
        if (!on) continue;
        if (on.now && on.next) return { list, credit: source.credit };
        partial = partial || { list, credit: source.credit };
      } catch { /* this guide could not be had: on to the next */ }
    }
    return partial;
  }

  async fromFile(source, channel) {
    const held = await this.hold(source);
    const covers = () => (held.map && onNow(held.map[channel.id], this.clock()) ? held.map[channel.id] : null);
    const age = this.clock() - held.checked;
    // Asked again when it is old, and sooner when it has nothing for this channel: it may simply have fallen behind.
    if (!held.map || age > FRESH_MS || (age > RECHECK_MS && !covers())) await this.refresh(source, held);
    return covers();
  }

  refresh(source, held) {
    if (held.busy) return held.busy;
    if (this.clock() - held.tried < RECHECK_MS / 2 && held.tried > held.checked) return Promise.resolve(); // it failed a moment ago
    held.tried = this.clock();
    const ours = this.channels().filter((c) => !source.country || this.countryOf(c) === source.country).map((c) => [c.id, c.name]);
    const asked = this.askedOf(source);
    held.busy = this.read({ url: source.url, names: source.names, ours, now: this.clock(), seen: held.map && held.asked === asked ? held.seen : null })
      .then((got) => {
        held.checked = this.clock(); held.asked = asked;
        if (!got.unchanged) { held.seen = got.seen; held.map = got.map; }
        this.store.put(source.key, { url: held.url, seen: held.seen, checked: held.checked, map: held.map, asked });
      })
      .catch(() => { /* the copy in hand, if any, goes on being used */ })
      .finally(() => { held.busy = null; });
    return held.busy;
  }

  async atlas(channel) {
    const id = channel.id;
    if (!ATLAS_ID.test(id)) return null;
    const now = this.clock();
    const had = this.asked.get(id);
    if (had && now - had.at < (had.list ? FRESH_MS : NONE_KEEP_MS) && (!had.list || onNow(had.list, now))) return had.list;
    if (now < this.pausedUntil) return had ? had.list : null;
    let response = await this.fetcher(ATLAS_API + encodeURIComponent(id) + "/schedule", { credentials: "omit" });
    if (response.status === 404 && id.includes("@")) response = await this.fetcher(ATLAS_API + encodeURIComponent(baseOf(id)) + "/schedule", { credentials: "omit" });
    if (response.status === 404) { this.asked.set(id, { at: now, list: null }); return null; }
    if (!response.ok) {
      const wait = Number(response.headers.get("Retry-After"));
      this.pausedUntil = now + (wait > 0 && wait < 3600 ? wait * 1000 : PAUSE_MS);
      return had ? had.list : null;
    }
    const list = fromAtlas(await response.json(), now);
    this.asked.set(id, { at: now, list: list.length ? list : null });
    return list.length ? list : null;
  }

  /** Forgets everything in hand, for when the viewer changes their own guide's address. */
  forget(key) { this.held.delete(key); }
}

/** "9:30 pm" or "21:30", as this device writes times. */
const hours = new Intl.DateTimeFormat(undefined, { hour: "numeric", minute: "2-digit" });
export const clockTime = (ms) => hours.format(new Date(ms)).replace(/\u202f/g, " ");
