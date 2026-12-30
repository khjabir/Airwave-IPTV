// Tries channels before anyone picks them. Whether a link plays depends on where you are and on what
// its server lets web pages do, so the channels most likely to be picked are asked from this very
// browser, quietly, while the menus are in front. Only a link's playlist is fetched, never video.
// The same idea as data/Checker.kt.
import { scoreOf, DEAD } from "./catalog.js";

const AT_ONCE = 5, AGAIN_MS = 6 * 60 * 60_000, PATIENCE_MS = 9_000, FROM_EACH_ROW = 12, ROWS = 14, BATCH = 20;
export const MOST = 180;

/** Which channels are worth trying, likeliest first. */
export function candidates(catalog, favourites, recents) {
  const out = new Set();
  for (const id of [...favourites, ...recents]) { const c = catalog.channel(id); if (c) out.add(c); }
  for (const row of catalog.home.slice(0, ROWS)) for (const c of row.channels.slice(0, FROM_EACH_ROW)) out.add(c);
  return [...out].filter((c) => c.streams.length && c.web !== false && !c.adult).slice(0, MOST);
}

/** Whether a channel can play here as far as its playlists tell: true, false, or null when some were merely slow. */
export async function answers(channel, native, get = fetch) {
  let slow = false;
  for (const s of channel.streams) {
    const abort = new AbortController(), timer = setTimeout(() => abort.abort(), PATIENCE_MS);
    try {
      const response = await get(s.url, { signal: abort.signal, credentials: "omit", cache: "no-store", referrerPolicy: "no-referrer" });
      if (!response.ok) continue;
      const type = (response.headers.get("content-type") || "").toLowerCase();
      if ((type.startsWith("video/") || type.startsWith("audio/")) && !type.includes("mpegurl")) { abort.abort(); return true; }
      if (scoreOf((await response.text()).slice(0, 65536)) !== DEAD) return true;
    } catch (e) {
      if (e && e.name === "AbortError") { slow = true; continue; }
      // Refused to scripts, or not there at all: the two look the same from inside a page. A browser
      // that plays such links by itself needs no leave to read them, so there it is asked once more
      // in the way that tells nothing but whether anyone answered.
      if (native) try { await get(s.url, { mode: "no-cors", signal: abort.signal, credentials: "omit", cache: "no-store", referrerPolicy: "no-referrer" }); return true; } catch (again) { if (again && again.name === "AbortError") slow = true; }
    } finally { clearTimeout(timer); }
  }
  return slow ? null : false;
}

/** Whether going ahead unasked is polite: not on mobile data, and not when the viewer asked to save data. */
export const unmetered = (c = globalThis.navigator?.connection) => !c || (!c.saveData && c.type !== "cellular" && !/2g/.test(c.effectiveType || ""));

export class Checker {
  constructor({ note, progress = () => {}, ask, online, store, clock = Date.now }) {
    Object.assign(this, { note, progress, ask, online, store, clock });
    this.askedAt = new Map(Object.entries(store.get("airwave.asked", {}) || {}).filter(([, at]) => clock() - at < AGAIN_MS));
    this.run = 0; this.state = null;
  }
  get busy() { return Boolean(this.state && this.state.running); }
  rest() { this.run++; if (this.busy) { this.state = null; this.progress(); } }

  async check(all, byHand = false) {
    if (byHand) this.askedAt.clear();
    const run = ++this.run, todo = all.filter((c) => this.clock() - (this.askedAt.get(c.id) || 0) > AGAIN_MS);
    if (!todo.length) return;
    const say = (more) => { this.state = { done: 0, of: todo.length, dead: 0, running: true, byHand, offline: false, ...this.state, ...more }; this.progress(); };
    this.state = null; say({});
    let done = 0, dead = 0;
    for (let from = 0; from < todo.length; from += BATCH) {
      const batch = todo.slice(from, from + BATCH), died = [], lives = [];
      let next = 0;
      const worker = async () => {
        while (next < batch.length && run === this.run) {
          const c = batch[next++], answer = await this.ask(c).catch(() => null);
          if (answer === true) lives.push(c.id); else if (answer === false) died.push(c.id);
          done++;
        }
      };
      await Promise.all(Array.from({ length: AT_ONCE }, worker));
      if (run !== this.run) return; // something plays, or a newer check began
      // When next to nothing answers, it may be this network that is down, not the channels.
      if (lives.length * 5 < batch.length && !(await this.online())) return say({ done, running: false, offline: true });
      if (run !== this.run) return;
      const at = this.clock();
      for (const id of [...lives, ...died]) this.askedAt.set(id, at);
      this.store.set("airwave.asked", Object.fromEntries(this.askedAt));
      dead += died.length;
      this.note(died, lives);
      say({ done, dead });
    }
    say({ running: false });
  }
}
