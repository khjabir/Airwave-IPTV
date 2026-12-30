// Playlists of the viewer's own, added by their links. Their channels get rows, groups and search of
// their own and stay out of the public list's categories. The same rules as data/OwnLists.kt.
import { parseM3u, countryOf, ADULT } from "./catalog.js";
import { strictKey } from "./guide.js";

/** Some playlists hold tens of thousands of films. This is as much of one as is worth listing. */
export const MOST = 15_000;
const MOST_LINKS = 5;

/** What was typed as a proper link, or null when it cannot be one. */
export function linkOf(typed) {
  const text = String(typed || "").replace(/\s+/g, "");
  const whole = text.includes("://") ? text : `https://${text}`;
  const cut = whole.indexOf("://"), scheme = whole.slice(0, cut).toLowerCase(), rest = whole.slice(cut + 3);
  const host = rest.split(/[/?]/)[0].split("@").pop().split(":")[0];
  if ((scheme !== "http" && scheme !== "https") || !host || (!host.includes(".") && host !== "localhost")) return null;
  return `${scheme}://${rest}`;
}

/** A name for a list nobody named: its file, or failing that its site. */
export function nameFrom(url) {
  const path = url.split("://")[1].split("?")[0].replace(/\/+$/, "");
  const last = path.includes("/") ? path.split("/").pop().replace(/\.[^.]*$/, "") : "";
  if (last && !["index", "get", "playlist", "list", "raw", "m3u", "m3u8"].includes(last.toLowerCase())) return last.replace(/[_-]/g, " ");
  return path.split("/")[0].split("@").pop().split(":")[0].replace(/^www\./, "");
}

/** Made from the link, so the same playlist has the same id on every device, and favourites from it travel. */
export async function idOf(url) {
  const bytes = new TextEncoder().encode(url);
  if (globalThis.crypto?.subtle) return [...new Uint8Array(await crypto.subtle.digest("SHA-256", bytes)).slice(0, 4)].map((b) => b.toString(16).padStart(2, "0")).join("");
  let n = 2166136261; for (const b of bytes) { n ^= b; n = Math.imul(n, 16777619); } // a page on plain http has no crypto
  return (n >>> 0).toString(16).padStart(8, "0");
}

const ADULT_WORDS = /(?:^|[^a-z0-9])(?:xxx|porn\w*|adults?(?: only)?|18 ?\+|\+ ?18|for adults?)(?:$|[^a-z0-9])/i;
const NOT_THAT_ADULT = /adult (?:swim|education|contemporary|hits)/i;
/** Whether a group or a name says its channels are for viewers aged 18 or over: they go to the adult category, behind its warning. */
export const forAdults = (text) => ADULT_WORDS.test(text) && !NOT_THAT_ADULT.test(text);

/** This project leaves one channel out, wherever it comes from (see "hidden" in extra_channels.json). */
export function unwanted(name) {
  const key = strictKey(name);
  return key.startsWith("janamtv") || key.startsWith("janamnews") || ["janam", "janamhd", "janamsd"].includes(key);
}

/** "http://host/live.ts|User-Agent=VLC": headers written behind the link. A web page can't send them, so only the link is kept. */
const streamOf = (url) => { const u = url.split("|")[0]; return /^https?:\/\//i.test(u) ? { url: u } : null; };

/** `list`: { id, name, url }. */
export function parseOwn(list, text) {
  const made = new Map();
  let count = 0;
  for (const e of parseM3u(text)) {
    if (count >= MOST) break;
    const stream = !unwanted(e.name) && streamOf(e.url);
    if (!stream) continue;
    const key = `${strictKey(e.name) || e.name.toLowerCase()}\n${e.group.toLowerCase()}`; // the same name in the same group: the same channel with another link
    const had = made.get(key);
    if (!had) { count++; made.set(key, { e, streams: [stream] }); }
    else if (had.streams.length < MOST_LINKS && !had.streams.some((s) => s.url === stream.url)) had.streams.push(stream);
  }
  return [...made.values()].map(({ e, streams }) => {
    const group = (e.group.split(/[;|]/).find((g) => g.trim()) || "").trim();
    const adult = forAdults(e.group) || forAdults(e.name);
    return {
      id: `my:${list.id}:${e.group.slice(0, 40)}:${e.name}`, name: e.name, key: e.name.toLowerCase(), logo: e.logo, country: countryOf(e.id),
      categories: adult ? [ADULT] : group ? [group] : [], languages: [], geo: false, part: false, streams, youtube: null, adult, list: list.id,
    };
  });
}
