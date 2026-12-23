// How a channel's logo is made to sit on a dark tile. Logos come in every shape: dark marks on
// nothing, white marks on nothing, artwork on white paper, and finished pictures with a ground
// of their own. A tile is never white, so:
//
//   plain   shows well as it is: left alone.
//   ink     has dark parts that would vanish: those turn light, colours stay as they are.
//   paper   sits on a white sheet: the sheet goes, and what was dark on it turns light.
//   own     has a dark ground of its own: the tile takes that colour, so the artwork runs to the edge.
//   inset   a picture, or a bright ground: shown whole, as a small card on the tile.
//
// No page is touched here. Numbers in, numbers out, so the rules can be checked outside a browser.
// The Android app follows the same rules, in LogoDress.kt: change one, change the other.

export const GRID = 24; // the coarse grid a logo's ground is found on
const FINE = 96;         // the fine grid its dark shapes are told apart on: this many cells along the longer side

/** Hosts that let a page read the pixels of their pictures. Elsewhere a logo is shown as it comes. */
const READABLE = new Set([
  "i.imgur.com", "upload.wikimedia.org", "thumb.wikimedia.org", "images.pluto.tv", "jiotvimages.cdn.jio.com",
  "static.wikia.nocookie.net", "i.ibb.co", "dtil.tmsimg.com", "i.postimg.cc", "provider-static.plex.tv", "raw.githubusercontent.com",
]);
export function readable(url) {
  try { const u = new URL(url); return u.protocol === "https:" && READABLE.has(u.hostname); } catch { return false; }
}

const CLEAR = 0; // nothing there: see-through, or the paper itself
const SHOWS = 1; // shows on a dark tile
const LOST = 2;  // would be lost on one
const PALE = 3;  // light and grey: white lettering

const luma = (r, g, b) => 0.2126 * r + 0.7152 * g + 0.0722 * b;
/** How well a colour shows on a dark tile, 0 to 1: by its lightness, or for a strong colour by its strength. */
const shows = (r, g, b) => Math.max(luma(r, g, b), 0.45 * Math.max(r, g, b));
const ease = (a, b, x) => { const t = Math.min(1, Math.max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); };

/** What one dot of a logo is, from its colour (0 to 1). On paper, white is the paper and not lettering. */
function stateOf(r, g, b, a, paper) {
  if (a < 0.5) return CLEAR;
  const max = Math.max(r, g, b), min = Math.min(r, g, b);
  if (min > 0.72 && max - min < 0.12) return paper ? CLEAR : PALE;
  if (paper && 3 - r - g - b < 0.2) return CLEAR;
  return shows(r, g, b) < 0.28 ? LOST : SHOWS;
}

/**
 * For each dot, on how many of its four sides it is shut in: a dark dot by something that shows,
 * a dot that shows by something dark. Four means all round. A sliver does not shut anything in:
 * the soft edge between black lettering and white paper is a few grey pixels wide, and is not a
 * bright badge the lettering stands on. So what shows must run `least` pixels before it counts.
 */
function shutIn(st, w, h) {
  const sides = new Uint8Array(w * h), least = Math.max(3, Math.round(Math.max(w, h) / 90));
  const pass = (start, step, count) => {
    let onLit = false, run = 0, afterDark = false; // standing on something that shows; how far it has run; the last thing passed was dark
    for (let n = 0, i = start; n < count; n++, i += step) {
      const s = st[i];
      if (s === LOST) { if (onLit) sides[i]++; run = 0; afterDark = true; }
      else if (s === CLEAR) { onLit = false; run = 0; afterDark = false; }
      else { if (afterDark) sides[i]++; if (++run >= least) onLit = true; }
    }
  };
  for (let y = 0; y < h; y++) { pass(y * w, 1, w); pass(y * w + w - 1, -1, w); }
  for (let x = 0; x < w; x++) { pass(x, w, h); pass((h - 1) * w + x, -w, h); }
  return sides;
}

/**
 * Looks at every pixel once: what each is and whether it is shut in, and the same counted up over
 * two grids. The coarse one, 24 by 24, is for finding a logo's own ground. The fine one, cells a
 * few pixels across, is for telling its dark shapes apart. `px` is RGBA bytes, row by row.
 */
function survey(px, w, h, paper) {
  const n = w * h, st = new Uint8Array(n);
  const pr = paper ? 1 / Math.max(paper[0], 0.5) : 1, pg = paper ? 1 / Math.max(paper[1], 0.5) : 1, pb = paper ? 1 / Math.max(paper[2], 0.5) : 1;
  const onPaper = Boolean(paper);
  for (let i = 0, o = 0; i < n; i++, o += 4) {
    st[i] = stateOf(Math.min(1, px[o] / 255 * pr), Math.min(1, px[o + 1] / 255 * pg), Math.min(1, px[o + 2] / 255 * pb), px[o + 3] / 255, onPaper);
  }
  const shut = shutIn(st, w, h);
  const size = Math.max(1, Math.ceil(Math.max(w, h) / FINE)), gw = Math.ceil(w / size), gh = Math.ceil(h / size), cells = gw * gh;
  const count = new Uint16Array(cells), dark = new Uint16Array(cells), darkShut = new Uint16Array(cells), lit = new Uint16Array(cells), litShut = new Uint16Array(cells);
  const sum = new Float64Array(GRID * GRID * 4), under = new Uint32Array(GRID * GRID); // red, green and blue weighted by cover, and cover; pixels per cell
  for (let y = 0, i = 0, o = 0; y < h; y++) {
    const row = Math.floor(y / size) * gw, coarse = Math.floor(y * GRID / h) * GRID;
    for (let x = 0; x < w; x++, i++, o += 4) {
      const c = row + Math.floor(x / size), s = st[i];
      count[c]++;
      if (s === LOST) { dark[c]++; if (shut[i] === 4) darkShut[c]++; }
      else if (s !== CLEAR) { lit[c]++; if (shut[i] === 4) litShut[c]++; }
      const k = coarse + Math.floor(x * GRID / w), al = px[o + 3];
      under[k]++; sum[k * 4] += px[o] * al; sum[k * 4 + 1] += px[o + 1] * al; sum[k * 4 + 2] += px[o + 2] * al; sum[k * 4 + 3] += al;
    }
  }
  return { st, shut, size, gw, gh, count, dark, darkShut, lit, litShut, sum, under };
}

/** Gives every unsettled cell (2) the value of the nearest settled one. */
function spread(grid, gw, gh, queue) {
  let head = 0, tail = 0;
  for (let c = 0; c < gw * gh; c++) if (grid[c] !== 2) queue[tail++] = c;
  while (head < tail) {
    const i = queue[head++], x = i % gw, y = (i - x) / gw, v = grid[i];
    if (x > 0 && grid[i - 1] === 2) { grid[i - 1] = v; queue[tail++] = i - 1; }
    if (x < gw - 1 && grid[i + 1] === 2) { grid[i + 1] = v; queue[tail++] = i + 1; }
    if (y > 0 && grid[i - gw] === 2) { grid[i - gw] = v; queue[tail++] = i - gw; }
    if (y < gh - 1 && grid[i + gw] === 2) { grid[i + gw] = v; queue[tail++] = i + gw; }
  }
  if (tail === 0) grid.fill(1);
  return grid;
}

const median = (list) => { list.sort((a, b) => a - b); const m = list.length >> 1; return list.length % 2 ? list[m] : (list[m - 1] + list[m]) / 2; };
const PLAIN = { kind: "plain", ground: null };

/**
 * Says what kind of logo these pixels are. `ground` is the logo's own ground where it has one
 * (the paper, or the colour to carry to the tile's edge), 0 to 1. For "ink" the verdict also
 * carries what dress() needs: which dark shapes turn light and which are badges to leave alone.
 */
export function read(px, w, h) {
  const G = GRID;
  if (w < 2 || h < 2) return PLAIN;
  const sv = survey(px, w, h, null), { gw, gh, count, dark, darkShut, lit, litShut, sum, under } = sv;
  const cover = (k) => (under[k] ? sum[k * 4 + 3] / 255 / under[k] : 0); // (a picture under 24 pixels a side leaves cells with nothing under them)
  const tone = (k, j) => (sum[k * 4 + 3] ? sum[k * 4 + j] / sum[k * 4 + 3] / 255 : 0);

  // A ground of its own: the same colour most of the way round the edge, and in the corners.
  const at = (x, y) => y * G + x, ring = [];
  for (let i = 0; i < G; i++) ring.push(at(i, 0), at(i, G - 1));
  for (let i = 1; i < G - 1; i++) ring.push(at(0, i), at(G - 1, i));
  const bg = [0, 1, 2].map((j) => median(ring.map((k) => tone(k, j))));
  const near = (k) => cover(k) > 0.9 && Math.abs(tone(k, 0) - bg[0]) + Math.abs(tone(k, 1) - bg[1]) + Math.abs(tone(k, 2) - bg[2]) < 0.12;
  const heldBy = ring.filter(near).length / ring.length;
  const corners = [at(0, 0), at(G - 1, 0), at(0, G - 1), at(G - 1, G - 1)].filter(near).length;
  if (corners >= 3 && heldBy >= 0.55 && luma(...bg) > 0.78 && Math.max(...bg) - Math.min(...bg) < 0.1) return { kind: "paper", ground: bg };
  if (corners === 4 && heldBy >= 0.75) return { kind: shows(...bg) <= 0.3 ? "own" : "inset", ground: bg };
  let solid = 0, under0 = 0;
  for (let k = 0; k < G * G; k++) { if (under[k]) under0++; if (cover(k) > 0.9) solid++; }
  if (solid > 0.97 * under0) return { kind: "inset", ground: null }; // a picture with no clear ground of its own

  // Each dark shape on its own. One with something light shut inside it is a badge: it can melt
  // into the tile and what it carries still reads. Any other is the lettering itself.
  const cells = gw * gh, isDark = (c) => dark[c] >= 0.15 * count[c] && dark[c] >= lit[c];
  const fate = new Uint8Array(cells).fill(2); // 2: not settled, 3: in the shape being walked, 1: turns light, 0: left alone
  const queue = new Int32Array(cells), rowMin = new Int16Array(gh), rowMax = new Int16Array(gh), colMin = new Int16Array(gw), colMax = new Int16Array(gw);
  for (let start = 0; start < cells; start++) {
    if (fate[start] !== 2 || !isDark(start)) continue;
    let head = 0, tail = 0;
    rowMin.fill(gw); rowMax.fill(-1); colMin.fill(gh); colMax.fill(-1);
    queue[tail++] = start; fate[start] = 3;
    const take = (j) => { if (fate[j] === 2 && isDark(j)) { fate[j] = 3; queue[tail++] = j; } };
    while (head < tail) {
      const i = queue[head++], x = i % gw, y = (i - x) / gw;
      if (x < rowMin[y]) rowMin[y] = x; if (x > rowMax[y]) rowMax[y] = x;
      if (y < colMin[x]) colMin[x] = y; if (y > colMax[x]) colMax[x] = y;
      if (x > 0) take(i - 1); if (x < gw - 1) take(i + 1); if (y > 0) take(i - gw); if (y < gh - 1) take(i + gw);
    }
    let x0 = gw, x1 = -1, y0 = gh, y1 = -1, inside = 0;
    for (let y = 0; y < gh; y++) {
      if (rowMax[y] < 0) continue;
      if (y < y0) y0 = y; if (y > y1) y1 = y; if (rowMin[y] < x0) x0 = rowMin[y]; if (rowMax[y] > x1) x1 = rowMax[y];
      for (let x = rowMin[y]; x <= rowMax[y]; x++) if (y >= colMin[x] && y <= colMax[x]) inside += litShut[y * gw + x] / count[y * gw + x];
    }
    const area = tail, slab = area / ((x1 - x0 + 1) * (y1 - y0 + 1)) >= 0.45;
    const badge = inside >= Math.max(0.0017 * cells, 0.03 * area) && (slab || inside >= 0.25 * area);
    for (let k = 0; k < tail; k++) fate[queue[k]] = badge ? 0 : 1;
  }
  spread(fate, gw, gh, queue); // a pixel at a shape's edge is treated as the shape is

  // Dark lettering shut in by something bright (black on a yellow badge) reads already and
  // stays. Where most of a cell's dark is like that, none of it counts as lost.
  const turning = new Uint8Array(cells).fill(2);
  let exposed = 0, there = 0;
  for (let c = 0; c < cells; c++) {
    there += dark[c] + lit[c];
    if (dark[c] === 0) continue;
    turning[c] = fate[c] === 1 && darkShut[c] * 2 < dark[c] ? 1 : 0;
    if (turning[c]) exposed += dark[c];
  }
  if (there < 16 || exposed < 0.08 * there) return PLAIN;
  return { kind: "ink", ground: null, fate, turning: spread(turning, gw, gh, queue), survey: sv };
}

/**
 * Redraws a logo's pixels in place for a dark tile, by the verdict read() gave. What would be lost
 * turns light, white lettering standing on it turns dark, paper goes; colours stay, and a dark
 * colour is brightened. What ends up black becomes see-through instead, so the tile shows there.
 */
export function dress(px, w, h, verdict) {
  const onPaper = verdict.kind === "paper", paper = onPaper ? verdict.ground : null;
  const sv = onPaper ? survey(px, w, h, paper) : verdict.survey, { st, shut, size, gw } = sv;
  const fate = onPaper ? null : verdict.fate, turning = onPaper ? null : verdict.turning; // on paper there are no badges: all that is dark and in the open turns
  const pr = paper ? 1 / Math.max(paper[0], 0.5) : 1, pg = paper ? 1 / Math.max(paper[1], 0.5) : 1, pb = paper ? 1 / Math.max(paper[2], 0.5) : 1;
  for (let y = 0, i = 0, o = 0; y < h; y++) {
    const row = Math.floor(y / size) * gw;
    for (let x = 0; x < w; x++, i++, o += 4) {
      const a = px[o + 3] / 255;
      if (a === 0) continue;
      let r = Math.min(1, px[o] / 255 * pr), g = Math.min(1, px[o + 1] / 255 * pg), b = Math.min(1, px[o + 2] / 255 * pb);
      const s = st[i], c = row + Math.floor(x / size);
      const turn = s === LOST ? shut[i] < 4 && (!fate || fate[c] === 1)
        : s === PALE ? shut[i] === 4 && turning[c] === 1
        : onPaper && s === CLEAR && a >= 0.5;
      if (turn) {
        const colour = ease(0.12, 0.35, Math.max(r, g, b) - Math.min(r, g, b)), f = 1 - colour;
        // Lightness turned over, hue kept: black to white, navy to pale blue.
        const fr = Math.min(1, Math.max(0, 1 + 0.574 * r - 1.430 * g - 0.144 * b));
        const fg = Math.min(1, Math.max(0, 1 - 0.426 * r - 0.430 * g - 0.144 * b));
        const fb = Math.min(1, Math.max(0, 1 - 0.426 * r - 1.430 * g + 0.856 * b));
        r += (fr - r) * f; g += (fg - g) * f; b += (fb - b) * f;
        const lift = colour * (1 - ease(0.2, 0.4, shows(r, g, b)));
        if (lift > 0) {
          const k = 1 + lift * (0.8 / Math.max(r, g, b, 0.02) - 1);
          r = Math.min(1, r * k); g = Math.min(1, g * k); b = Math.min(1, b * k);
        }
      }
      const v = Math.max(r, g, b);
      if (v > 0.004) { px[o] = Math.round(r / v * 255); px[o + 1] = Math.round(g / v * 255); px[o + 2] = Math.round(b / v * 255); px[o + 3] = Math.round(a * v * 255); }
      else { px[o] = px[o + 1] = px[o + 2] = px[o + 3] = 0; }
    }
  }
  return px;
}

/** A logo's own ground as a CSS colour. */
export const cssOf = (ground) => `rgb(${ground.map((c) => Math.round(c * 255)).join(" ")})`;
