// The parts of the web app that came with version 2.0. The same rules hold in the Android app:
// see app/src/test/java/com/airwave/iptv/ExtrasOfTwoTest.kt, which checks many of the same cases.
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import * as C from "../tv/catalog.js";
import { linkOf, nameFrom, idOf, parseOwn, forAdults, unwanted } from "../tv/own.js";
import { writeSetup, readSetup, setupLink, setupFromLink } from "../tv/setup.js";
import { Pin } from "../tv/pin.js";
import { Checker, answers, candidates, unmetered } from "../tv/checker.js";
import { Reminders } from "../tv/remind.js";
import { tr, useWords, languageName, countryName } from "../tv/words.js";
import { Guide } from "../tv/guide.js";

const memory = (start = {}) => ({ data: { ...start }, get(k, f) { return k in this.data && this.data[k] !== null ? structuredClone(this.data[k]) : f; }, set(k, v) { this.data[k] = structuredClone(v); } });
const list = { id: "0a1b2c3d", name: "Home list", url: "http://192.168.1.9/list.m3u" };

test("a playlist of one's own becomes channels", () => {
  const got = parseOwn(list, `#EXTM3U
#EXTINF:-1 tvg-logo="http://x/a.png" group-title="Kerala",Asianet HD (1080p)
http://a.example/1.m3u8
#EXTINF:-1 group-title="Kerala",Asianet HD
http://b.example/1.ts|User-Agent=VLC
#EXTINF:-1,No Group
#EXTGRP:Sports
http://c.example/2.m3u8
#EXTINF:-1 group-title="XXX 18+",Late Show
http://d.example/3.m3u8
#EXTINF:-1 group-title="News",Janam TV
http://e.example/4.m3u8
#EXTINF:-1 group-title="News",Not a link
rtmp://e.example/5`);
  assert.deepEqual(got.map((c) => c.name), ["Asianet HD", "No Group", "Late Show"]);
  assert.deepEqual(got[0].streams.map((s) => s.url), ["http://a.example/1.m3u8", "http://b.example/1.ts"]);
  assert.deepEqual(got[1].categories, ["Sports"]);
  assert.equal(got[2].adult, true);
  assert.ok(got.every((c) => c.list === list.id && c.id.startsWith("my:0a1b2c3d:")));
});

test("words that mark a group as for adults, and the one channel this project leaves out", () => {
  for (const yes of ["XXX", "ADULTS", "+18", "For Adults", "Movies 18+"]) assert.ok(forAdults(yes), yes);
  for (const no of ["Adult Swim", "Essex TV", "Kids", "1800s"]) assert.ok(!forAdults(no), no);
  assert.ok(unwanted("Janam TV (576p)") && unwanted("JANAM TV HD") && !unwanted("Janam Janam Ka Saath"));
});

test("own channels have a row, groups and search, and stay out of the public categories", () => {
  const pub = C.merge(C.parseM3u(`#EXTM3U\n#EXTINF:-1 tvg-id="A.in@SD" group-title="Movies",Alpha\nhttps://a/1\n`));
  const own = parseOwn(list, `#EXTM3U\n#EXTINF:-1 group-title="Movies",Zebra Films\nhttps://z/1\n#EXTINF:-1 group-title="Sports",Zebra Sport\nhttps://z/2\n#EXTINF:-1 group-title="XXX",Zebra Night\nhttps://z/3\n`);
  const c = C.organize(pub, 0, C.DEFAULT_TASTE, [[list, own]]);
  assert.equal(c.home[0].key, "own:0a1b2c3d");
  assert.deepEqual(c.own.map((g) => g.title), ["Home list", "Movies", "Sports"]);
  assert.equal(C.search(c, "zebra").length, 2);
  assert.ok(!c.categories.find((g) => g.title === "Movies").channels.some((x) => x.list));
  assert.deepEqual(c.adult.map((x) => x.name), ["Zebra Night"]);
});

test("links are checked, named and numbered the way the Android app does", async () => {
  assert.equal(linkOf("  http://x.tv/a.m3u "), "http://x.tv/a.m3u");
  assert.equal(linkOf("x.tv/a.m3u"), "https://x.tv/a.m3u");
  for (const bad of ["ftp://x.tv/a", "hello", "", null]) assert.equal(linkOf(bad), null);
  assert.equal(nameFrom("https://x.tv/lists/my_channels.m3u8"), "my channels");
  assert.equal(nameFrom("http://user:pw@www.x.tv:80/get.php?username=a&password=b"), "x.tv");
  assert.equal(await idOf("http://192.168.1.9/list.m3u"), (await import("node:crypto")).createHash("sha256").update("http://192.168.1.9/list.m3u").digest("hex").slice(0, 8));
});

test("a setup goes out and comes back, by text and by link, and is not trusted blindly", async () => {
  const text = writeSetup({ favourites: ["A.in@SD", "മലയാളം"], lists: [list], taste: { ...C.DEFAULT_TASTE, language: null }, look: "glass", words: "ml" });
  const link = setupLink(text, "https://tv.example");
  assert.match(link, /^https:\/\/tv\.example\/tv\/#\/setup\/[\w-]+$/);
  const got = await readSetup(setupFromLink(link.split("#/setup/")[1]));
  assert.deepEqual([got.favourites, got.look, got.words, got.home, got.lists[0].name], [["A.in@SD", "മലയാളം"], "glass", "ml", { language: null, country: "IN" }, "Home list"]);
  assert.equal(await readSetup("{}"), null);
  assert.equal(await readSetup("hello"), null);
  const odd = await readSetup(JSON.stringify({ kind: "airwave-setup", favourites: [1, "a\nb", "ok"], lists: [{ url: "javascript:alert(1)" }, null], look: "<b>", language: 5 }));
  assert.deepEqual([odd.favourites, odd.lists, odd.look, odd.home], [["ok"], [], null, null]);
});

test("a PIN opens with its digits only, and guessing is slowed down", async () => {
  let now = 1e6; const store = memory(), pin = new Pin(store, () => now);
  assert.equal(pin.isSet, false);
  await pin.set("4821");
  assert.ok(!JSON.stringify(store.data).includes("4821"));
  assert.ok(await pin.check("4821"));
  for (let i = 0; i < 4; i++) assert.ok(!(await pin.check("0000")));
  assert.equal(pin.secondsToWait(), 0);
  await pin.check("0000"); assert.equal(pin.secondsToWait(), 30);
  assert.ok(!(await pin.check("4821")), "not even the right one, while waiting");
  assert.equal(new Pin(store, () => now).secondsToWait(), 30);
  now += 30_000; await pin.check("1111"); assert.equal(pin.secondsToWait(), 60);
  now += 60_000; assert.ok(await pin.check("4821")); assert.equal(pin.secondsToWait(), 0);
  pin.remove(); assert.equal(pin.isSet, false);
});

const channel = (id, more = {}) => ({ id, streams: [{ url: `https://x/${id}` }], ...more });

test("the check sorts channels into answering, dead and unsure, and stops when told", async () => {
  const noted = []; let online = true, now = 1e9;
  const make = (ask) => new Checker({ store: memory(), ask, online: async () => online, clock: () => now, note: (d, a) => noted.push([d.sort(), a.sort()]) });
  let c = make(async (x) => (x.id === "s" ? null : x.id !== "b"));
  await c.check(["a", "b", "s"].map((id) => channel(id)), true);
  assert.deepEqual(noted.pop(), [["b"], ["a"]]);
  assert.deepEqual([c.state.of, c.state.dead, c.state.running], [3, 1, false]);
  noted.length = 0; await c.check([channel("a")]); assert.equal(noted.length, 0, "asked a moment ago");
  now += 7 * 3600_000; await c.check([channel("a")]); assert.equal(noted.length, 1, "and again hours later");
  online = false; noted.length = 0; c = make(async () => false);
  await c.check(["a", "b"].map((id) => channel(id)));
  assert.equal(noted.length, 0, "with the internet down nothing is marked"); assert.equal(c.state.offline, true);
  online = true; c = make(async () => { c.rest(); return false; });
  await c.check(["a", "b"].map((id) => channel(id))); assert.equal(noted.length, 0); assert.equal(c.busy, false);
});

test("whether a channel answers", async () => {
  const say = (answers_) => async (url) => { const a = answers_[url.split("/").pop()]; if (a instanceof Error) throw a; return new Response(a.body ?? "", { status: a.status ?? 200, headers: { "content-type": a.type ?? "" } }); };
  const two = { streams: [{ url: "https://x/one" }, { url: "https://x/two" }] };
  const aborted = Object.assign(new Error("slow"), { name: "AbortError" });
  assert.equal(await answers(two, false, say({ one: { status: 404 }, two: { body: "#EXTM3U" } })), true);
  assert.equal(await answers(two, false, say({ one: { status: 404 }, two: new TypeError("refused") })), false);
  assert.equal(await answers(two, false, say({ one: { status: 404 }, two: aborted })), null);
  assert.equal(await answers(two, false, say({ one: { body: "<html>gone</html>" }, two: { status: 500 } })), false);
  let asked = 0; assert.equal(await answers(channel("a"), true, async (_, o) => { asked++; if (o.mode !== "no-cors") throw new TypeError("no leave"); return new Response(""); }), true, "a browser that plays HLS itself needs no leave to read it");
  assert.equal(asked, 2);
  assert.ok(unmetered(undefined) && unmetered({ type: "wifi" }) && !unmetered({ type: "cellular" }) && !unmetered({ saveData: true }));
});

test("favourites are tried first, and never adult channels or ones a browser can't play", () => {
  const all = [channel("a"), channel("b", { web: false }), channel("n", { adult: true }), channel("f")];
  const catalog = { channel: (id) => all.find((c) => c.id === id), home: [{ channels: all }] };
  assert.deepEqual(candidates(catalog, ["f", "n"], []).map((c) => c.id), ["f", "a"]);
});

test("a reminder rings a minute early, once, and not for what is over", () => {
  let now = 1e9, waiting = null; const rung = [], store = memory();
  const make = () => new Reminders({ store, ring: (r) => rung.push(r.title), clock: () => now, later: (fn, ms) => (waiting = { fn, ms }), cancel: () => { waiting = null; } });
  let r = make();
  assert.equal(r.toggle({ id: "b", channel: "B", title: "Film", start: now + 7200_000, stop: now + 9000_000 }), true);
  assert.equal(waiting.ms, 3600_000, "looked at again within the hour, in case the computer slept");
  assert.equal(r.toggle({ id: "a", channel: "A", title: "News", start: now + 600_000, stop: now + 1200_000 }), true);
  assert.equal(waiting.ms, 540_000);
  r = make(); assert.deepEqual(r.all.map((x) => x.title), ["News", "Film"], "kept over a reload, soonest first");
  now += 540_000; waiting.fn(); assert.deepEqual(rung, ["News"]); assert.equal(r.all.length, 1);
  assert.equal(r.toggle(r.all[0]), false); assert.equal(waiting, null);
  r.toggle({ id: "c", channel: "C", title: "Missed", start: now + 60_000, stop: now + 120_000 }); now += 500_000; r.look();
  assert.deepEqual(rung, ["News"]); assert.equal(r.all.length, 0);
});

test("one reading of a guide says what is on for every channel, own ones included", async () => {
  const now = 1.8e12, all = [{ id: "Sun.in@SD", name: "Sun TV", country: "IN" }, { id: "my:x::Sun TV HD", name: "Sun TV HD", country: "", list: "x" }, { id: "BBC.uk", name: "BBC", country: "GB" }];
  let read = 0;
  const g = new Guide({ channels: () => all, clock: () => now, store: { get: async () => null, put: async () => {} }, files: [{ key: "in", url: "u", country: "IN", names: true, credit: "x" }, { key: "far", url: "v", country: null, readable: false }],
    read: async (job) => { read++; assert.deepEqual(job.ours.map(([id]) => id), ["Sun.in@SD", "my:x::Sun TV HD"]); return { seen: null, map: Object.fromEntries(job.ours.map(([id]) => [id, [[now - 1000, now + 1000, "Serial", "", "", ""], [now + 1000, now + 2000, "Film", "", "", ""]]])) }; } });
  await g.fill(false); assert.equal(read, 0, "nothing is fetched on mobile data");
  await g.fill(true); await g.fill(true); assert.equal(read, 1);
  assert.deepEqual([...g.titles()], [["Sun.in@SD", "Serial"], ["my:x::Sun TV HD", "Serial"]]);
});

test("Malayalam: every sentence of the web app is there, and placeholders match", async () => {
  const table = JSON.parse(readFileSync(new URL("../tv/lang/ml.json", import.meta.url), "utf8")), missing = [];
  for (const f of readdirSync(new URL("../tv/", import.meta.url)).filter((n) => n.endsWith(".js"))) {
    for (const m of readFileSync(new URL(`../tv/${f}`, import.meta.url), "utf8").matchAll(/\btr\(\s*"((?:[^"\\]|\\.)*)"/g)) { const k = JSON.parse(`"${m[1]}"`); if (!table[k]) missing.push(k); }
  }
  const page = readFileSync(new URL("../tv/index.html", import.meta.url), "utf8").replace(/<script[\s\S]*?<\/script>|<svg[\s\S]*?<\/svg>|<noscript>[\s\S]*?<\/noscript>|<!--[\s\S]*?-->/g, "").split("<body>")[1];
  for (const m of page.matchAll(/>([^<>]*[A-Za-z][^<>]*)</g)) if (!table[m[1].trim()]) missing.push(m[1].trim());
  for (const m of page.matchAll(/aria-label="([^"]+)"/g)) if (!table[m[1]]) missing.push(m[1]);
  assert.deepEqual(missing, []);
  const marks = (t) => [...new Set(t.match(/\{\d\}/g) || [])].sort().join();
  for (const [en, ml] of Object.entries(table)) assert.equal(marks(ml), marks(en), en);
});

test("sentences are said in the chosen language, and English is never far", async () => {
  await useWords("ml", async () => ({ "{0} channels": "{0} ചാനലുകൾ" }));
  assert.equal(tr("{0} channels", 12), "12 ചാനലുകൾ"); assert.equal(tr("Not there yet {0}", "x"), "Not there yet x");
  assert.equal(languageName("Malayalam"), "മലയാളം"); assert.equal(countryName("IN"), "ഇന്ത്യ"); assert.equal(languageName("Klingonese"), "Klingonese");
  await useWords("en"); assert.equal(tr("{0} channels", 12), "12 channels"); assert.equal(countryName("IN"), "India");
  assert.equal(await useWords("xx"), "en");
});
