// Run with:  node --test web/test/guide.test.mjs
// The programme guide's rules (web/tv/guide.js), held to the examples in
// app/src/test/resources/fixture/guide.json. The Android tests read the same examples and must give
// the same answers, so the two apps cannot come to disagree about what is on.
// After changing the rules on purpose:  AIRWAVE_WRITE_FIXTURE=1 node --test web/test/guide.test.mjs
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { gzipSync } from "node:zlib";
import * as G from "../tv/guide.js";

const path = fileURLToPath(new URL("../../app/src/test/resources/fixture/guide.json", import.meta.url));
const fixture = JSON.parse(readFileSync(path, "utf8"));
const num = (n) => (Number.isNaN(n) ? null : n);

function readAll(guide) {
  const reading = new G.Reading(guide.ours, guide.byName, guide.now);
  const scanner = new G.Scanner((id, names) => reading.channel(id, names), (g, a, b, el) => reading.programme(g, a, b, el));
  for (let i = 0; i < guide.xml.length; i += guide.chunk) scanner.push(guide.xml.slice(i, i + guide.chunk));
  scanner.end();
  return reading.result();
}
const answers = {
  names: (x) => [G.strictKey(x.name), G.looseKey(x.name)],
  times: (x) => num(G.timeOf(x.text)),
  iso: (x) => num(G.isoTime(x.text)),
  texts: (x) => G.textOf(x.raw),
  guides: readAll,
  atlas: (x) => G.fromAtlas(x.json, x.now),
  moments: (x) => G.onNow(x.list, x.at),
};

if (process.env.AIRWAVE_WRITE_FIXTURE) {
  for (const [kind, answer] of Object.entries(answers)) for (const x of fixture[kind]) x.answer = answer(x);
  writeFileSync(path, JSON.stringify(fixture, null, 1) + "\n");
}

for (const [kind, answer] of Object.entries(answers)) {
  test(`${kind}: ${fixture[kind].length} examples`, () => {
    for (const x of fixture[kind]) assert.deepEqual(answer(x), x.answer, x.what || x.name || x.text || x.raw);
  });
}

test("a guide reads the same however the download is cut up", () => {
  for (const guide of fixture.guides) for (const chunk of [1, 3, 17, 64, 1 << 20]) assert.deepEqual(readAll({ ...guide, chunk }), guide.answer, `${guide.what} in pieces of ${chunk}`);
});

// ------------------------------------------------------ the guide at work

const HOUR = 3_600_000;
const T0 = Date.UTC(2026, 11, 25, 12, 0, 0);
const stamp = (ms) => new Date(ms).toISOString().replace(/[-:T]/g, "").slice(0, 14) + " +0000";
const xmltv = (channels, programmes) => `<?xml version="1.0"?><tv>${channels.map(([id, name]) => `<channel id="${id}"><display-name>${name}</display-name></channel>`).join("")}` +
  `${programmes.map(([id, from, to, title]) => `<programme start="${stamp(from)}" stop="${stamp(to)}" channel="${id}"><title>${title}</title></programme>`).join("")}</tv>`;
const day = (id, from, names) => names.map((title, i) => [id, from + i * HOUR, from + (i + 1) * HOUR, title]);
const answer = (body, status = 200, headers = {}) => new Response(body, { status, headers });

function world({ files, own = "", now = T0 }) {
  const calls = [];
  const state = { now, own, served: {}, atlas: {}, stored: new Map() };
  const fetcher = async (url) => {
    calls.push(url);
    if (url.startsWith(G.ATLAS_API)) {
      const id = decodeURIComponent(url.slice(G.ATLAS_API.length).replace("/schedule", ""));
      const hit = state.atlas[id];
      if (hit === undefined) return answer("{}", 404);
      if (typeof hit === "number") return answer("{}", hit, { "Retry-After": "30" });
      return answer(JSON.stringify({ programmes: hit }));
    }
    const body = state.served[url];
    return body === undefined ? answer("", 404) : answer(body);
  };
  const guide = new G.Guide({
    channels: () => [{ id: "Asianet.in@HD", name: "Asianet HD", country: "IN" }, { id: "ManoramaNews.in@SD", name: "Manorama News", country: "IN" }, { id: "DW.de@English", name: "DW English", country: "DE" }, { id: "u:abc", name: "Kerala Vision", country: "IN" }],
    own: () => state.own,
    read: (job) => G.loadFile(job, fetcher),
    clock: () => state.now,
    fetcher,
    store: { get: async (k) => state.stored.get(k) || null, put: async (k, v) => { state.stored.set(k, JSON.parse(JSON.stringify(v))); } },
    files,
  });
  return { guide, calls, state };
}
const INDIA = { key: "in", url: "https://guides.test/in.xml.gz", country: "IN", names: true, credit: "India guide" };
const ATLAS = { key: "atlas", url: "https://guides.test/atlas.xml.gz", country: null, names: false, credit: "Broadcast Atlas", readable: false };
const asianet = { id: "Asianet.in@HD", name: "Asianet HD", country: "IN" }, manorama = { id: "ManoramaNews.in@SD", name: "Manorama News", country: "IN" }, dw = { id: "DW.de@English", name: "DW English", country: "DE" };
const iso = (ms) => new Date(ms).toISOString();

test("an Indian channel is found by name in the country's guide, packed or not, and the file is fetched once", async () => {
  const w = world({ files: [INDIA, ATLAS] });
  w.state.served[INDIA.url] = gzipSync(xmltv([["101", "Asianet HD"], ["102", "Manorama News"]], [...day("101", T0 - HOUR, ["Santhwanam", "Kudumbavilakku", "Mounaragam"]), ...day("102", T0 - HOUR, ["Nere Chovve", "Counter Point", "Nine O'Clock News"])]));
  const first = await w.guide.scheduleFor(asianet);
  assert.equal(first.credit, "India guide");
  assert.equal(G.onNow(first.list, T0).now[2], "Kudumbavilakku");
  assert.equal(G.onNow(first.list, T0).next[2], "Mounaragam");
  assert.equal(G.onNow((await w.guide.scheduleFor(manorama)).list, T0).now[2], "Counter Point");
  assert.deepEqual(w.calls, [INDIA.url], "one download served both channels, and nobody else was asked");
});

test("a guide that has fallen behind shows nothing, the next guide is asked, and the stale one is looked at again later", async () => {
  const w = world({ files: [INDIA, ATLAS] });
  w.state.served[INDIA.url] = xmltv([["101", "Asianet HD"]], day("101", T0 - 26 * HOUR, ["Yesterday's serial", "Yesterday's news"]));
  assert.equal(await w.guide.scheduleFor(asianet), null, "yesterday's programmes are not today's");
  assert.deepEqual(w.calls, [INDIA.url, G.ATLAS_API + "Asianet.in%40HD/schedule", G.ATLAS_API + "Asianet.in/schedule"]);

  w.state.atlas["Asianet.in"] = [{ start: iso(T0 - HOUR / 2), stop: iso(T0 + HOUR / 2), title: "Chempaneer Poovu", subtitle: null, category: null, description: null }];
  w.state.now = T0 + 5 * 60_000; w.calls.length = 0;
  assert.equal(await w.guide.scheduleFor(asianet), null, "a channel Broadcast Atlas did not know is not asked about again so soon");
  assert.deepEqual(w.calls, [], "and the file, checked five minutes ago, is left alone too");

  w.state.served[INDIA.url] = xmltv([["101", "Asianet HD"]], day("101", T0 - HOUR, ["Santhwanam", "Kudumbavilakku"]));
  w.state.now = T0 + 25 * 60_000;
  const later = await w.guide.scheduleFor(asianet);
  assert.equal(G.onNow(later.list, w.state.now).now[2], "Kudumbavilakku", "twenty minutes on, the file is fetched again and has caught up");
});

test("a channel from elsewhere is asked of Broadcast Atlas by its id, once", async () => {
  const w = world({ files: [INDIA, ATLAS] });
  w.state.atlas["DW.de@English"] = [{ start: iso(T0 - HOUR), stop: iso(T0 + HOUR), title: "DW News", subtitle: "Africa", category: "News", description: "The day&apos;s headlines." }];
  const got = await w.guide.scheduleFor(dw);
  assert.equal(got.credit, "Broadcast Atlas");
  assert.deepEqual(got.list[0].slice(2), ["DW News", "Africa", "The day's headlines.", "News"]);
  await w.guide.scheduleFor(dw);
  assert.deepEqual(w.calls, [G.ATLAS_API + "DW.de%40English/schedule"], "the answer is kept; the India guide is not this channel's");
  assert.equal(await w.guide.scheduleFor({ id: "u:abc", name: "Kerala Vision", country: "" }), null);
  assert.equal(w.calls.length, 1, "a channel the list gives no id is never asked about");
});

test("told to slow down, the guide stops asking for a while", async () => {
  const w = world({ files: [ATLAS] });
  w.state.atlas["DW.de@English"] = 429;
  assert.equal(await w.guide.scheduleFor(dw), null);
  assert.equal(await w.guide.scheduleFor(asianet), null);
  assert.equal(w.calls.length, 1, "nothing more is asked inside the pause");
  w.state.now += 31_000;
  await w.guide.scheduleFor(asianet);
  assert.equal(w.calls.length, 3, "after the wait the server named, it asks again");
});

test("your own guide comes first and speaks for every channel; what was read is kept for the next visit", async () => {
  const own = "https://my.test/guide.xml";
  const w = world({ files: [INDIA, ATLAS], own });
  w.state.served[own] = xmltv([["DW.de@English", "Deutsche Welle"], ["x", "Kerala Vision"]], [...day("DW.de@English", T0 - HOUR, ["Euromaxx", "Arts Unveiled", "DW News"]), ...day("x", T0 - HOUR, ["Local news", "Phone-in", "Film"])]);
  assert.equal((await w.guide.scheduleFor(dw)).credit, "your own guide");
  assert.equal(G.onNow((await w.guide.scheduleFor({ id: "u:abc", name: "Kerala Vision", country: "IN" })).list, T0).now[2], "Phone-in");
  assert.deepEqual(w.calls, [own]);
  assert.equal(w.state.stored.get("own").url, own);

  const again = world({ files: [INDIA, ATLAS], own });
  again.state.stored = w.state.stored; again.state.now = T0 + 10 * 60_000;
  const kept = new G.Guide({ ...again.guide, store: { get: async (k) => again.state.stored.get(k), put: async () => {} } });
  assert.equal(G.onNow((await kept.scheduleFor(dw)).list, again.state.now).now[2], "Arts Unveiled");
  assert.deepEqual(again.calls, [], "ten minutes later, a new visit downloads nothing");
});

test("a guide that knows what is on but not what follows gives way to one that knows both", async () => {
  const w = world({ files: [INDIA, ATLAS] });
  // Towards midnight a guide that holds one day at a time has nothing after the programme now on.
  w.state.served[INDIA.url] = xmltv([["101", "Asianet HD"], ["102", "Manorama News"]], [...day("101", T0 - HOUR, ["Santhwanam", "Last of the day"]), ...day("102", T0 - HOUR, ["Nere Chovve", "Last of the day"])]);
  w.state.atlas["Asianet.in@HD"] = [{ start: iso(T0), stop: iso(T0 + HOUR), title: "Last of the day", subtitle: null, category: null, description: null }, { start: iso(T0 + HOUR), stop: iso(T0 + 3 * HOUR), title: "Midnight Film", subtitle: null, category: null, description: null }];
  const both = await w.guide.scheduleFor(asianet);
  assert.equal(both.credit, "Broadcast Atlas");
  assert.equal(G.onNow(both.list, T0).next[2], "Midnight Film");
  const partial = await w.guide.scheduleFor(manorama);
  assert.equal(partial.credit, "India guide", "where no other guide knows more, what there is is shown");
  assert.equal(G.onNow(partial.list, T0).now[2], "Last of the day");
  assert.equal(G.onNow(partial.list, T0).next, null);
});

test("an unchanged file is recognised and not read twice", async () => {
  const w = world({ files: [INDIA] });
  w.state.served[INDIA.url] = xmltv([["101", "Asianet HD"]], day("101", T0 - HOUR, ["A", "B", "C", "D", "E", "F"]));
  await w.guide.scheduleFor(asianet);
  let read = 0; const reader = w.guide.read; w.guide.read = async (job) => { const got = await reader(job); if (!got.unchanged) read++; return got; };
  w.state.now = T0 + 3.5 * HOUR;
  assert.equal(G.onNow((await w.guide.scheduleFor(asianet)).list, w.state.now).now[2], "E");
  assert.equal(w.calls.length, 2, "it was asked for again after three hours");
  assert.equal(read, 0, "but the same bytes were not read a second time");
});
