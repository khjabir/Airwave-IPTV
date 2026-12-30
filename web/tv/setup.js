// One device's choices as text, to be read by another: favourites, own playlists, what is hidden,
// what Home is built on, the look and the menu language. Never the PIN, and nothing about what was
// watched. The Android app writes and reads the same text (data/Handover.kt).
import { linkOf, nameFrom, idOf } from "./own.js";

const KIND = "airwave-setup";
const LOOKS = ["black", "glass", "backwater"];
const clean = (t) => String(t ?? "").replace(/[\t\r\n]+/g, " ").trim().slice(0, 60);
const strings = (v) => (Array.isArray(v) ? v.filter((x) => typeof x === "string" && x.length < 600 && !x.includes("\n")).slice(0, 5000) : []);

export function writeSetup({ favourites, lists, taste, look, words }) {
  return JSON.stringify({
    kind: KIND, v: 1, favourites, lists: lists.map(({ name, url }) => ({ name, url })),
    hiddenChannels: taste.hiddenChannels, hiddenCategories: taste.hiddenCategories, language: taste.language || "", country: taste.country || "", look, words,
  });
}

/** What a setup says, checked and made safe to use, or null when the text is not one. */
export async function readSetup(text) {
  let o = null;
  try { o = JSON.parse(String(text).trim()); } catch { return null; }
  if (!o || o.kind !== KIND) return null;
  const lists = [];
  for (const l of Array.isArray(o.lists) ? o.lists.slice(0, 30) : []) {
    const url = linkOf(l && l.url);
    if (url) lists.push({ id: await idOf(url), name: clean(l.name) || nameFrom(url), url });
  }
  return {
    favourites: strings(o.favourites).filter(Boolean), lists,
    hiddenChannels: strings(o.hiddenChannels), hiddenCategories: strings(o.hiddenCategories),
    home: typeof o.language === "string" && typeof o.country === "string" ? { language: clean(o.language) || null, country: clean(o.country) || null } : null,
    look: LOOKS.includes(o.look) ? o.look : null, words: typeof o.words === "string" ? clean(o.words) : null,
  };
}

/** A link that carries a setup in the part behind the #, which a browser keeps to itself and sends to no server. */
export function setupLink(text, origin) {
  const bytes = new TextEncoder().encode(text);
  let s = ""; for (const b of bytes) s += String.fromCharCode(b);
  return `${origin}/tv/#/setup/${btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "")}`;
}
export function setupFromLink(part) {
  try { return new TextDecoder().decode(Uint8Array.from(atob(part.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0))); } catch { return ""; }
}
