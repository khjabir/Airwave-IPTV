#!/usr/bin/env node
// Nightly stream check. Asks every channel the web app could play whether it answers, and whether
// it lets a web page read it, and writes the result to health.json. The web app reads that file
// and draws the channels it names faint (or hides them, if the viewer chose that) before anyone
// taps them. Nothing is downloaded but each channel's playlist, a few hundred bytes.
//
//   node scripts/check-streams.mjs [--out health.json] [--previous old-health.json] [--limit N]
//                                  [--list index.m3u] [--streams streams.json]   (files already on disk, for a dry run)
//
// Run by stream-check.yml (in scripts/workflows, until you copy it to .github/workflows); it needs no packages, only Node 20 or newer.
//
// A check from one data centre is not the whole truth: a stream may refuse foreign visitors and
// still play at home. So the script is careful about what it calls dead:
//   - a channel is only reported after it failed on two nights in a row;
//   - "not for you" answers (401, 403, 451) and channels the list marks geo-blocked are never held against it.

import { readFile, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import path from "node:path";
import * as C from "../web/tv/catalog.js";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const SOURCES = {
  main: "https://iptv-org.github.io/iptv/index.m3u",
  streams: "https://iptv-org.github.io/api/streams.json",
};
const ORIGIN = "https://airwave.example"; // any origin other than the stream's own: the question is whether strangers may read it
const TIMEOUT_MS = 10_000;
const AT_ONCE = 48;
const NIGHTS = 2;

const args = process.argv.slice(2);
const arg = (name, fallback) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : fallback; };

export const OK = "ok", REFUSED = "refused", DOWN = "down", UNSURE = "unsure";

/** What one answer says about a link. */
export function judge({ status, allowOrigin, body, error }) {
  if (error) return DOWN; // no answer at all, or none in time
  if (status === 401 || status === 403 || status === 451 || status === 429) return UNSURE; // refused to us, maybe not to a viewer at home
  if (status < 200 || status >= 300) return DOWN;
  if (body != null && !/^\uFEFF?\s*#EXTM3U/.test(body)) return DOWN; // an error page dressed as 200
  const open = allowOrigin === "*" || allowOrigin === ORIGIN;
  return open ? OK : REFUSED;
}

/** What a channel's links add up to: the best of them decides. */
export function verdict(results, geoBlocked) {
  if (results.includes(OK)) return OK;
  if (results.includes(REFUSED)) return REFUSED;
  if (geoBlocked || results.includes(UNSURE) || !results.length) return UNSURE;
  return DOWN;
}

/** Folds tonight's verdicts into the running tally and names what the web app should mark. */
export function report(verdicts, previous = {}, at = Date.now()) {
  const before = previous.failing || {};
  const failing = {}, dead = [], refused = [];
  let checked = 0;
  for (const [id, v] of verdicts) {
    checked++;
    if (v === DOWN) {
      failing[id] = (before[id] || 0) + 1;
      if (failing[id] >= NIGHTS) dead.push(id);
    } else if (v === UNSURE) {
      if (before[id]) failing[id] = before[id]; // no news: neither cleared nor counted again
      if ((before[id] || 0) >= NIGHTS) dead.push(id);
    } else if (v === REFUSED) {
      refused.push(id);
    }
  }
  return { at, checked, dead: dead.sort(), refused: refused.sort(), failing };
}

async function probe(url) {
  const control = new AbortController();
  const timer = setTimeout(() => control.abort(), TIMEOUT_MS);
  try {
    const response = await fetch(url, { headers: { Origin: ORIGIN, "User-Agent": "Mozilla/5.0 (AirwaveIPTV stream check)" }, redirect: "follow", signal: control.signal });
    const allowOrigin = response.headers.get("access-control-allow-origin");
    let body = null;
    if (response.ok) {
      // The first bytes are enough to tell a playlist from an error page.
      const reader = response.body?.getReader();
      if (reader) {
        const { value } = await reader.read();
        body = value ? new TextDecoder().decode(value.subarray(0, 256)) : "";
        reader.cancel().catch(() => {});
      }
    } else {
      response.body?.cancel().catch(() => {});
    }
    return { status: response.status, allowOrigin, body };
  } catch (e) {
    return { error: e.name === "AbortError" ? "timeout" : "network" };
  } finally {
    clearTimeout(timer);
  }
}

async function text(url) {
  const response = await fetch(url);
  if (!response.ok) throw new Error(`${url} answered ${response.status}`);
  return response.text();
}

async function main() {
  const out = arg("--out", "health.json");
  const limit = Number(arg("--limit", "0"));
  let previous = {};
  try { previous = JSON.parse(await readFile(arg("--previous", out), "utf8")); } catch { /* first night */ }

  const [list, streams, extras] = await Promise.all([
    arg("--list") ? readFile(arg("--list"), "utf8") : text(SOURCES.main),
    arg("--streams") ? readFile(arg("--streams"), "utf8") : text(SOURCES.streams).catch(() => "[]"),
    readFile(path.join(ROOT, "app/src/main/assets/extra_channels.json"), "utf8").catch(() => null),
  ]);
  let channels = C.merge(C.parseM3u(list), new Map(), JSON.parse(streams));
  if (extras) channels = C.applyExtras(channels, C.parseExtras(extras));
  // Only what a web page may try at all: https, and not DASH. The rest is already marked by the app itself.
  let candidates = C.forBrowser(channels, true).filter((c) => c.streams.length > 0);
  if (limit > 0) candidates = candidates.slice(0, limit);
  console.log(`${channels.length} channels in the list, ${candidates.length} with links a web page may try`);

  const verdicts = new Map();
  let next = 0, done = 0;
  async function worker() {
    while (next < candidates.length) {
      const c = candidates[next++];
      const results = [];
      for (const s of c.streams.slice(0, 3)) {
        const r = judge(await probe(s.url));
        results.push(r);
        if (r === OK) break; // one link a browser can play is enough
      }
      verdicts.set(c.id, verdict(results, c.geoBlocked));
      if (++done % 500 === 0) console.log(`  ${done} of ${candidates.length}`);
    }
  }
  await Promise.all(Array.from({ length: AT_ONCE }, worker));

  const result = report(verdicts, previous);
  const tally = {};
  for (const v of verdicts.values()) tally[v] = (tally[v] || 0) + 1;
  console.log(`tonight: ${JSON.stringify(tally)}`);
  console.log(`reported: ${result.dead.length} not answering for ${NIGHTS} nights, ${result.refused.length} that refuse web pages`);
  await writeFile(out, JSON.stringify(result));
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch((e) => { console.error(e); process.exit(1); });
}
