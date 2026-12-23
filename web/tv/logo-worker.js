// Reads and redraws channel logos away from the page's own thread, so that looking at a few
// hundred logos never holds up a key press or a frame. app.js names a logo the page has just
// loaded; it is taken here from the browser's own copy, unpacked, and judged, and the answer is
// what kind it is and, where it had to be redrawn, the new picture. Rules: logo.js.
import { read, dress, cssOf } from "./logo.js";

let canvas = null, context = null;
try { canvas = new OffscreenCanvas(1, 1); context = canvas.getContext("2d", { willReadFrequently: true }); } catch { context = null; }
self.postMessage({ ready: Boolean(context) }); // where this cannot be done here, the page does it itself, a little at a time

// Answers go back a few at a time, so the page is interrupted once for several logos and not
// once for each. Every answer changes a tile, and a batch of changes is drawn in one go.
let outbox = [], posting = 0;
function answer(out) {
  outbox.push(out);
  if (!posting) posting = setTimeout(() => { posting = 0; const answers = outbox; outbox = []; self.postMessage({ answers }); }, 80);
}

async function look({ id, url, w, h }) {
  const out = { id, kind: "plain", ground: null, blob: null, sure: false };
  try {
    const file = await (await fetch(url, { mode: "cors", credentials: "omit" })).blob();
    const bitmap = await createImageBitmap(file, { resizeWidth: w, resizeHeight: h, resizeQuality: "medium" }).catch(() => createImageBitmap(file)); // (an older browser takes no sizes: drawing it scales it)
    canvas.width = w; canvas.height = h; // (setting the size also wipes it)
    context.drawImage(bitmap, 0, 0, w, h);
    bitmap.close();
    const data = context.getImageData(0, 0, w, h), verdict = read(data.data, w, h);
    out.kind = verdict.kind; out.sure = true;
    if (verdict.kind === "own") out.ground = cssOf(verdict.ground);
    if (verdict.kind === "ink" || verdict.kind === "paper") {
      dress(data.data, w, h, verdict);
      context.putImageData(data, 0, 0);
      out.blob = await canvas.convertToBlob({ type: "image/png" });
    }
  } catch { /* not to be read after all: it is shown as it came */ }
  answer(out);
}

// One at a time, as they share the canvas, and in the order they came. But when it has fallen
// well behind, as after a quick scroll through a long list, the newest go first: those are the
// ones in front of the viewer, and should not wait behind logos long gone by.
const waiting = [], BEHIND = 60;
let busy = false;
async function work() {
  busy = true;
  while (waiting.length) await look(waiting.length > BEHIND ? waiting.pop() : waiting.shift());
  busy = false;
}
self.onmessage = (event) => { waiting.push(event.data); if (!busy) work(); };
