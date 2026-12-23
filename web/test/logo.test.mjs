// Run with:  node --test web/test/logo.test.mjs
// How logos are made to sit on dark tiles (web/tv/logo.js), held to the made-up logos in
// app/src/test/resources/fixture/logos.json. The Android tests paint the same logos and must give
// the same answers, down to the pixel, so the two apps cannot drift apart unnoticed.
// After changing the rules on purpose:  AIRWAVE_WRITE_FIXTURE=1 node --test web/test/logo.test.mjs
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { read, dress, readable } from "../tv/logo.js";

const path = fileURLToPath(new URL("../../app/src/test/resources/fixture/logos.json", import.meta.url));
const fixture = JSON.parse(readFileSync(path, "utf8"));

function paint({ w, h, base, rects }) {
  const px = new Uint8ClampedArray(w * h * 4);
  for (let i = 0; i < w * h; i++) px.set(base, i * 4);
  for (const [x0, y0, rw, rh, ...colour] of rects) for (let y = y0; y < y0 + rh; y++) for (let x = x0; x < x0 + rw; x++) if (x >= 0 && y >= 0 && x < w && y < h) px.set(colour, (y * w + x) * 4);
  return px;
}
/** What came out, in a few numbers: every byte weighed by its place, and how much is light, dark and not there. */
function tally(px) {
  let sum = 0, light = 0, dark = 0, clear = 0;
  for (let i = 0; i < px.length; i++) sum = (sum + px[i] * ((i % 251) + 1)) % 1000000007;
  for (let i = 0; i < px.length; i += 4) { if (px[i + 3] < 40) clear++; else if (Math.max(px[i], px[i + 1], px[i + 2]) > 200) light++; else dark++; }
  return { sum, light, dark, clear };
}
function answer(scene) {
  const px = paint(scene), verdict = read(px, scene.w, scene.h);
  if (verdict.kind === "ink" || verdict.kind === "paper") dress(px, scene.w, scene.h, verdict);
  return { kind: verdict.kind, ground: verdict.ground ? verdict.ground.map((c) => Math.round(c * 255)) : null, ...tally(px) };
}

if (process.env.AIRWAVE_WRITE_FIXTURE) {
  for (const scene of fixture.scenes) scene.answer = answer(scene);
  writeFileSync(path, JSON.stringify(fixture, null, 1) + "\n");
}

for (const scene of fixture.scenes) {
  test(`${scene.name}: ${scene.what}`, () => assert.deepEqual(answer(scene), scene.answer));
}

const by = Object.fromEntries(fixture.scenes.map((s) => [s.name, s.answer]));
test("each kind of logo is told apart", () => {
  assert.deepEqual(Object.fromEntries(Object.entries(by).map(([name, a]) => [name, a.kind])), {
    ink: "ink", white: "plain", paper: "paper", own: "own", card: "inset", badge: "plain", mixed: "ink", shut: "ink",
    navy: "ink", small: "ink", fringe: "paper", ring: "ink", picture: "inset",
  });
});
test("dark lettering turns light, and nothing dark is left behind", () => {
  for (const name of ["ink", "small", "navy"]) { assert.ok(by[name].light > 0, name); assert.equal(by[name].dark, 0, name); }
});
test("paper goes, and with soft grey edges the lettering still turns light all through", () => {
  const scene = fixture.scenes.find((s) => s.name === "fringe"), px = paint(scene);
  dress(px, scene.w, scene.h, read(px, scene.w, scene.h));
  assert.equal(px[3], 0, "the corner of the sheet is see-through");
  const middle = (48 * scene.w + 33) * 4; // the heart of the first letter
  assert.ok(px[middle] > 230 && px[middle + 3] > 230, `the middle of a letter is light: ${px.slice(middle, middle + 4)}`);
});
test("a ground of its own is reported in its own colour", () => {
  assert.deepEqual(by.own.ground, [16, 28, 84]);
  assert.deepEqual(by.card.ground, [250, 205, 20]);
});
test("black on a bright badge stays black while black in the open turns light", () => {
  const scene = fixture.scenes.find((s) => s.name === "shut"), px = paint(scene);
  dress(px, scene.w, scene.h, read(px, scene.w, scene.h));
  const at = (x, y) => Array.from(px.slice((y * scene.w + x) * 4, (y * scene.w + x) * 4 + 4));
  assert.ok(at(30, 30)[3] < 20, `on the badge, black became all but see-through, which on a dark tile is black: ${at(30, 30)}`);
  assert.deepEqual(at(14, 12), [255, 209, 20, 250], "the badge keeps its yellow");
  assert.ok(at(158, 40)[0] > 230 && at(158, 40)[3] > 230, `in the open, black became light: ${at(158, 40)}`);
});
test("only hosts that let a page read their pictures are asked to", () => {
  assert.equal(readable("https://i.imgur.com/abc.png"), true);
  assert.equal(readable("https://upload.wikimedia.org/wikipedia/commons/a/b.png"), true);
  assert.equal(readable("http://i.imgur.com/abc.png"), false);
  assert.equal(readable("https://logos.example/abc.png"), false);
  assert.equal(readable("not an address"), false);
});
