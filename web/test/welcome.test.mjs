// The welcome of a first visit. The same rules hold in the Android app: app/src/test/java/com/airwave/iptv/WelcomeTest.kt.
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { isFirstVisit, likelyCountries, likelyLanguages, search, KEY_WELCOMED } from "../tv/welcome.js";
import { DEFAULT_TASTE } from "../tv/catalog.js";

const places = JSON.parse(readFileSync(new URL("../tv/shared/places.json", import.meta.url), "utf8"));
const store = (data) => ({ get: (k, f) => (k in data ? data[k] : f) });

test("only someone new is asked, and until it is answered", () => {
  const keys = ["airwave.checked", "airwave.favourites"];
  assert.equal(isFirstVisit(store({}), keys), true);
  assert.equal(isFirstVisit(store({ "airwave.checked": 5 }), keys), false, "been here before this step existed");
  assert.equal(isFirstVisit(store({ [KEY_WELCOMED]: false, "airwave.checked": 5 }), keys), true, "asked, but closed before Start");
  assert.equal(isFirstVisit(store({ [KEY_WELCOMED]: true }), keys), false);
  for (const hash of ["#/watch/Asianet.in%40SD", "#/setup/abc", "#/list/lang:Hindi"]) assert.equal(isFirstVisit(store({}), keys, hash), false, hash);
  for (const hash of ["#/", "", "#/settings"]) assert.equal(isFirstVisit(store({}), keys, hash), true, hash);
});

test("the likely ones come first, each once", () => {
  assert.deepEqual(likelyCountries(places, "IN", "IN", "AE"), ["IN", "AE"]);
  assert.deepEqual(likelyCountries(places, "US", "IN", "XX"), ["US", "IN"]);
  const gulf = likelyLanguages(places, "Hindi", "AE", "Malayalam", "English");
  assert.deepEqual(gulf.slice(0, 2), ["Hindi", "Arabic"]); assert.ok(gulf.includes("Malayalam")); assert.equal(new Set(gulf).size, gulf.length);
  assert.deepEqual(likelyLanguages(places, null, null, "Malayalam", "English"), ["Malayalam", "English"]);
});

test("the shared list has what the app starts with, and every short name belongs to a country", () => {
  assert.ok(places.languages.includes(DEFAULT_TASTE.language)); assert.ok(DEFAULT_TASTE.country in places.countries);
  assert.ok(places.countries.IN.includes("Malayalam"));
  for (const code of Object.keys(places.also)) assert.ok(code in places.countries, code);
  for (const [code, spoken] of Object.entries(places.countries)) assert.ok(/^[A-Z]{2}$/.test(code) && spoken.length > 0, code);
});

test("typing finds a short name first, then names that begin with it", () => {
  const all = [["GB", "United Kingdom", "uk"], ["UA", "Ukraine", ""], ["AE", "United Arab Emirates", "uae"], ["DZ", "Algeria", ""]].map(([key, name, short]) => ({ key, words: [name.toLowerCase()], short: [key.toLowerCase(), short].filter(Boolean) }));
  assert.deepEqual(search(all, "UK").map((p) => p.key), ["GB", "UA"]);
  assert.deepEqual(search(all, " uae ").map((p) => p.key), ["AE"]);
  assert.deepEqual(search(all, "zzz"), []);
});
