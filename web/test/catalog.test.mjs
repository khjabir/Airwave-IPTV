// Run with:  node --test web/test/catalog.test.mjs
// Checks the web catalogue against the same small sample list the Android tests use.
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import * as C from "../tv/catalog.js";

const fixture = (name) => readFileSync(fileURLToPath(new URL(`../../app/src/test/resources/fixture/${name}`, import.meta.url)), "utf8");
const channels = C.merge(
  C.parseM3u(fixture("index.m3u")),
  C.languagesByUrl(C.parseM3u(fixture("languages.m3u"))),
  JSON.parse(fixture("streams.json")),
);
const named = (name) => { const hit = channels.filter((c) => c.name === name); assert.equal(hit.length, 1, name); return hit[0]; };

test("names lose their quality and status suffixes", () => {
  assert.equal(C.cleanName("Asianet HD (1080p) [Geo-blocked]"), "Asianet HD");
  assert.equal(C.cleanName("UTV HD 24x7 (1080i)"), "UTV HD 24x7");
  assert.equal(C.cleanName("Kairali TV [Not 24/7]"), "Kairali TV");
  assert.equal(C.cleanName("Channel (Kerala) (720p)"), "Channel (Kerala)");
  named('Local, Access "Channel"');
});

test("country, language and category come through", () => {
  const a = named("Asianet Movies");
  assert.equal(a.country, "IN"); assert.deepEqual(a.categories, ["Movies"]); assert.deepEqual(a.languages, ["Malayalam"]);
  assert.ok(a.geo); assert.ok(named("Raj Musix Malayalam").part);
  assert.equal(named("BBC News").country, "GB");
  assert.deepEqual(named("Sun TV").categories, ["Entertainment", "General"]);
  assert.equal(C.countryName("IN"), "India");
  assert.equal(C.languageName("Oriya (macrolanguage)"), "Odia");
  assert.equal(C.languageName("Panjabi"), "Punjabi");
});

test("backup streams follow the list's own choice and stay with the same feed", () => {
  assert.deepEqual(named("Asianet Movies").streams.map((s) => s.url), [
    "https://streams.example.org/asianet-movies/index.m3u8",
    "https://backup.example.org/asianet-movies/a.m3u8",
    "https://backup.example.org/asianet-movies/b.m3u8",
  ]);
  assert.equal(named("BBC News").streams[0].ref, "https://player.example.org/");
});

test("nothing in the downloads is left out", () => {
  const village = named("Village Cable"); // a stream no channel claims
  assert.equal(village.streams.length, 2); assert.equal(village.id, "t:village cable");
  const only = named("Only In Streams"); // a channel the playlist skips but the stream file carries
  assert.equal(only.id, "OnlyStreams.az@SD"); assert.equal(only.country, "AZ"); assert.equal(only.streams.length, 2);
  assert.ok(named("Night Owl").adult);
});

test("adult channels sit apart in their own category", () => {
  const night = named("Night Owl");
  const catalog = C.organize(channels, 0);
  assert.deepEqual(catalog.adult, [night]);
  assert.ok(!catalog.channels.some((c) => c.adult), "not in the main list, so not in All channels or search");
  assert.equal(C.search(catalog, "night").length, 0);
  assert.ok(![...catalog.home, ...catalog.languages, ...catalog.countries].some((g) => g.channels.some((c) => c.adult)));
  const last = catalog.categories.at(-1);
  assert.equal(last.key, C.ADULT_KEY); assert.equal(last.title, "Adult (18+)"); assert.ok(last.adult);
  assert.deepEqual(last.channels.map((c) => c.name), ["Night Owl"]);
  assert.ok(!catalog.categories.slice(0, -1).some((g) => g.adult || g.channels.some((c) => c.adult)));
  assert.ok(catalog.channel(night.id), "still found by id, for a link straight to it");

  const marked = C.organize(C.applyExtras(channels, C.parseExtras({ adult: ["9XM.in", " "] })), 0);
  assert.deepEqual(marked.adult.map((c) => c.name), ["9XM", "Night Owl"]);
  assert.ok(!marked.group("cat:Music").channels.some((c) => c.name === "9XM"));

  const hidden = C.organize(channels, 0, { ...C.DEFAULT_TASTE, hiddenCategories: [C.ADULT] });
  assert.ok(!hidden.adult.length && !hidden.categories.some((g) => g.adult));
});

test("home follows the chosen language and country", () => {
  const hindi = C.organize(channels, 0, { ...C.DEFAULT_TASTE, language: "Hindi" });
  assert.equal(hindi.home[0].title, "Hindi"); assert.equal(hindi.home[0].key, "home:lang");
  assert.deepEqual(hindi.home[0].channels.map((c) => c.name), ["9XM"]);
  assert.equal(hindi.home[1].title, "Hindi news");
  assert.equal(hindi.languages[0].title, "Hindi");
  assert.equal(hindi.group("cat:News").channels[0].name, "Aaj Tak");

  const britain = C.organize(channels, 0, { ...C.DEFAULT_TASTE, language: null, country: "GB" });
  assert.equal(britain.home[0].section, "from United Kingdom");
  assert.equal(britain.countries[0].title, "United Kingdom");
  assert.ok(britain.home.filter((r) => r.section === C.SECTION_WORLD).some((r) => r.channels.some((c) => c.country === "IN")));

  const nowhere = C.organize(channels, 0, { ...C.DEFAULT_TASTE, language: null, country: null });
  assert.ok(nowhere.home.every((r) => r.section === null) && nowhere.home[0].key.startsWith("home:cat:"));
  assert.equal(new Set(nowhere.home.flatMap((r) => r.channels)).size, nowhere.channels.length);
});

test("hidden channels and categories are left out everywhere", () => {
  const asianet = named("Asianet Movies");
  const catalog = C.organize(channels, 0, { ...C.DEFAULT_TASTE, hiddenChannels: [asianet.id], hiddenCategories: ["News", C.NO_CATEGORY] });
  assert.ok(!catalog.channels.includes(asianet)); assert.equal(catalog.channel(asianet.id), null);
  assert.equal(catalog.group("cat:News"), null);
  assert.ok(!catalog.home.some((r) => /news/i.test(r.title)));
  assert.ok(!catalog.channels.some((c) => c.name === "Aaj Tak" || c.name === "Village Cable"));
  assert.ok(C.organize(channels, 0, { ...C.DEFAULT_TASTE, hiddenCategories: ["General"] }).channels.some((c) => c.name === "Sun TV"));
  assert.deepEqual(C.categoriesIn(channels), ["Movies", "Music", "Entertainment", "Classic", "News", "General"]);
});

test("home opens on Malayalam entertainment, then India, then the world", () => {
  const { home } = C.organize(channels, 0);
  assert.equal(home[0].title, "Malayalam");
  assert.deepEqual(home[0].channels.map((c) => c.name), ["Asianet Movies", "Mazhavil Manorama HD", "Raj Musix Malayalam"]);
  assert.equal(home[1].title, "Malayalam news");
  const india = home.findIndex((r) => r.section === "from India"), world = home.findIndex((r) => r.section === C.SECTION_WORLD);
  assert.ok(india >= 1 && india < world);
  assert.ok(!home.filter((r) => r.section === C.SECTION_WORLD).flatMap((r) => r.channels).some((c) => c.country === "IN"));
});

test("browse lists everything with India first, and search ranks sensibly", () => {
  const catalog = C.organize(channels, 0);
  assert.equal(catalog.languages[0].title, "Malayalam");
  assert.equal(catalog.countries[0].title, "India");
  assert.deepEqual(catalog.group("cat:News").channels.map((c) => c.name), ["Manorama News", "Aaj Tak", "BBC News", "TV5Monde Info"]);
  assert.equal(C.search(catalog, "asia")[0].name, "Asianet Movies");
  assert.equal(C.search(catalog, "   ").length, 0);
  assert.equal(catalog.group("all").channels.length + catalog.adult.length, channels.length);
});

test("extras add links and a YouTube button, hide channels and add new ones", () => {
  const extras = C.parseExtras({
    channels: [
      { id: "AsianetMovies.in", youtube: "https://www.youtube.com/channel/abc/live", streams: ["https://official.example.org/hd.m3u8", { url: "https://official.example.org/b.m3u8", referrer: "https://official.example.org/" }] },
      { name: "My Camera", streams: ["https://home.example.org/cam.m3u8"], categories: ["Outdoor"], languages: ["Malayalam"], country: "in" },
      { name: "Nothing to play" },
    ],
    hidden: ["AajTak.in", "BBCNews.uk@SD"],
  });
  const out = C.applyExtras(channels, extras);
  const a = out.find((c) => c.name === "Asianet Movies");
  assert.equal(a.youtube, "https://www.youtube.com/channel/abc/live");
  assert.equal(a.streams[0].url, "https://official.example.org/hd.m3u8");
  assert.equal(a.streams.length, 5);
  assert.ok(!out.some((c) => c.name === "Aaj Tak" || c.name === "BBC News" || c.name === "Nothing to play"));
  assert.equal(out.find((c) => c.name === "My Camera").country, "IN");
  assert.equal(out.length, channels.length - 2 + 1);
});

test("the app's own extras file is valid", () => {
  const text = readFileSync(fileURLToPath(new URL("../../app/src/main/assets/extra_channels.json", import.meta.url)), "utf8");
  const extras = C.parseExtras(text);
  assert.ok(extras.channels.length >= 1);
  assert.ok(extras.channels.every((e) => e.id || e.name));
});

test("links are ordered sharpest first with dead ones last", () => {
  assert.equal(C.scoreOf("#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=640x360\na\n#EXT-X-STREAM-INF:RESOLUTION=1920x1080\nb\n"), 1080);
  assert.equal(C.scoreOf("#EXTM3U\n#EXTINF:6.0,\nseg1.ts\n"), C.UNKNOWN);
  assert.equal(C.scoreOf("<!DOCTYPE html><html>offline</html>"), C.DEAD);
  const links = ["dead", "sd", "plain", "hd", "slow", "hd2"].map((u) => ({ url: u }));
  assert.deepEqual(C.order(links, [C.DEAD, 396, C.UNKNOWN, 1080, C.SLOW, 1080]).map((s) => s.url), ["hd", "hd2", "plain", "sd", "slow", "dead"]);
});

test("a web page is only offered links a browser may play, and nothing is dropped", () => {
  const ch = (id, urls, youtube = null) => ({ id, name: id, key: id, streams: urls.map((url) => ({ url, ua: null, ref: null })), youtube });
  const all = [
    ch("secure", ["https://a.example/live.m3u8"]),
    ch("mixed", ["http://a.example/live.m3u8", "https://b.example/live.m3u8?token=1"]),
    ch("plain", ["http://a.example/live.m3u8"]),
    ch("dash", ["https://a.example/manifest.mpd?x=1"]),
    ch("plain-with-youtube", ["http://a.example/live.m3u8"], "https://www.youtube.com/channel/x/live"),
  ];
  const web = C.forBrowser(all);
  assert.deepEqual(web.map((c) => c.id), all.map((c) => c.id), "every channel is still listed");
  assert.deepEqual(web.map((c) => c.web !== false), [true, true, false, false, true]);
  assert.deepEqual(web[1].streams.map((s) => s.url), ["https://b.example/live.m3u8?token=1"]);
  assert.equal(web[2].streams.length, 0);
  assert.equal(all[1].streams.length, 2); // the full list is left untouched
  // served from a plain-http address (a local preview), only DASH cannot play
  assert.deepEqual(C.forBrowser(all, false).map((c) => c.web !== false), [true, true, true, false, true]);
});

test("the link checker's scores put the sharpest picture first and dead links last", () => {
  const master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720\nhigh.m3u8\n";
  assert.equal(C.scoreOf(master), 720);
  assert.equal(C.scoreOf("#EXTM3U\n#EXTINF:6,\nseg1.ts\n"), C.UNKNOWN);
  assert.equal(C.scoreOf("<!DOCTYPE html><html><body>Not found</body></html>"), C.DEAD);
  const links = ["first", "dead", "hd", "slow"].map((url) => ({ url }));
  assert.deepEqual(C.order(links, [576, C.DEAD, 1080, C.SLOW]).map((l) => l.url), ["hd", "first", "slow", "dead"]);
  assert.deepEqual(C.order(links, [600, 600, 600, 600]).map((l) => l.url), ["first", "dead", "hd", "slow"]); // ties keep the list's order
});
