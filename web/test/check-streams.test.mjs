import test from "node:test";
import assert from "node:assert/strict";
import { judge, verdict, report, OK, REFUSED, DOWN, UNSURE } from "../../scripts/check-streams.mjs";

const playlist = "#EXTM3U\n#EXT-X-VERSION:3\n";

test("one answer: playing, refusing web pages, down, or not for us to say", () => {
  assert.equal(judge({ status: 200, allowOrigin: "*", body: playlist }), OK);
  assert.equal(judge({ status: 200, allowOrigin: "https://airwave.example", body: playlist }), OK);
  assert.equal(judge({ status: 200, allowOrigin: null, body: playlist }), REFUSED);
  assert.equal(judge({ status: 200, allowOrigin: "https://the-broadcaster.example", body: playlist }), REFUSED);
  assert.equal(judge({ status: 200, allowOrigin: "*", body: "<html>Gone fishing</html>" }), DOWN, "an error page sent as 200 is not a stream");
  assert.equal(judge({ status: 404, allowOrigin: "*" }), DOWN);
  assert.equal(judge({ status: 502 }), DOWN);
  assert.equal(judge({ error: "timeout" }), DOWN);
  assert.equal(judge({ error: "network" }), DOWN);
  for (const status of [401, 403, 451, 429]) assert.equal(judge({ status }), UNSURE, `${status} may only mean "not from a data centre"`);
});

test("a channel is as good as its best link", () => {
  assert.equal(verdict([DOWN, OK], false), OK);
  assert.equal(verdict([DOWN, REFUSED], false), REFUSED);
  assert.equal(verdict([DOWN, DOWN], false), DOWN);
  assert.equal(verdict([DOWN, UNSURE], false), UNSURE);
  assert.equal(verdict([DOWN, DOWN], true), UNSURE, "a geo-blocked channel failing from abroad proves nothing");
  assert.equal(verdict([], false), UNSURE);
});

test("dead means two nights in a row; one good night clears the count", () => {
  const night1 = report(new Map([["a", DOWN], ["b", OK], ["c", REFUSED], ["d", DOWN]]), {}, 1000);
  assert.deepEqual(night1.dead, [], "one bad night is not reported");
  assert.deepEqual(night1.refused, ["c"]);
  assert.deepEqual(night1.failing, { a: 1, d: 1 });
  assert.equal(night1.checked, 4);
  assert.equal(night1.at, 1000);

  const night2 = report(new Map([["a", DOWN], ["b", DOWN], ["c", REFUSED], ["d", OK]]), night1, 2000);
  assert.deepEqual(night2.dead, ["a"]);
  assert.deepEqual(night2.failing, { a: 2, b: 1 }, "d answered again and starts from nothing");

  const night3 = report(new Map([["a", UNSURE], ["b", UNSURE], ["c", OK]]), night2, 3000);
  assert.deepEqual(night3.dead, ["a"], "a night without news leaves the tally as it was");
  assert.deepEqual(night3.failing, { a: 2, b: 1 });
  assert.deepEqual(night3.refused, []);

  const night4 = report(new Map([["a", OK], ["b", DOWN]]), night3, 4000);
  assert.deepEqual(night4.dead, ["b"]);
  assert.deepEqual(night4.failing, { b: 2 });
});
