#!/usr/bin/env node
// Writes web/tv/shared/places.json: the countries and languages in the channel list, and which languages
// each country's channels speak, the most common first. The welcome step of the app and of the web app
// offers these, so that choosing works at once, before the list itself has arrived.
//   node scripts/make-places.mjs
// Run it now and then; a language or country it does not know yet can still be chosen in Settings.
import { writeFile, mkdir, readFile } from "node:fs/promises";
import * as C from "../web/tv/catalog.js";

const text = async (url) => { const r = await fetch(url); if (!r.ok) throw new Error(`${url}: HTTP ${r.status}`); return r.text(); };
const [main, languages, streams] = await Promise.all([
  "https://iptv-org.github.io/iptv/index.m3u", "https://iptv-org.github.io/iptv/index.language.m3u", "https://iptv-org.github.io/api/streams.json",
].map(text));
let channels = C.merge(C.parseM3u(main), C.languagesByUrl(C.parseM3u(languages)), JSON.parse(streams));
channels = C.applyExtras(channels, C.parseExtras(await readFile(new URL("../app/src/main/assets/extra_channels.json", import.meta.url), "utf8")));
channels = channels.filter((c) => !c.adult);

const spoken = new Map(), all = new Map();
for (const c of channels) {
  for (const l of c.languages) all.set(l, (all.get(l) || 0) + 1);
  if (!c.country) continue;
  const here = spoken.get(c.country) || spoken.set(c.country, new Map()).get(c.country);
  for (const l of c.languages) here.set(l, (here.get(l) || 0) + 1);
}
const byCount = (m) => [...m].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));
const countries = Object.fromEntries([...spoken].sort((a, b) => a[0].localeCompare(b[0])).map(([code, m]) => {
  const most = byCount(m);
  return [code, most.filter(([, n], i) => i === 0 || n >= 3).slice(0, 12).map(([l]) => l)]; // a single stray channel does not make a language the country's own
}));
// A language with a channel or two would open Home on a nearly empty row. Those are left to Settings, unless they are what a country speaks most.
const own = new Set(Object.values(countries).map((l) => l[0]));
// What people type for a country instead of its name.
const also = { AE: "UAE", GB: "UK", US: "USA", SA: "KSA" };
const out = { countries, languages: [...all].filter(([l, n]) => l !== "Undetermined" && (n >= 3 || own.has(l))).map(([l]) => l).sort((a, b) => a.localeCompare(b)) };
await mkdir(new URL("../web/tv/shared/", import.meta.url), { recursive: true });
await writeFile(new URL("../web/tv/shared/places.json", import.meta.url), `{\n"languages": ${JSON.stringify(out.languages)},\n"also": ${JSON.stringify(also)},\n"countries": {\n${Object.entries(countries).map(([k, v]) => `${JSON.stringify(k)}: ${JSON.stringify(v)}`).join(",\n")}\n}\n}\n`);
console.log(`${Object.keys(countries).length} countries, ${out.languages.length} languages, from ${channels.length} channels`);
