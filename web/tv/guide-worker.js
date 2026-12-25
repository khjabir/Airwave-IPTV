// Reads a guide file away from the page, so unpacking and searching tens of megabytes of
// listings never makes the picture or the highlight stutter. The reading itself is guide.js.
import { loadFile } from "./guide.js";

self.onmessage = async (event) => {
  const { id, job } = event.data;
  try { self.postMessage({ id, got: await loadFile(job) }); }
  catch (error) { self.postMessage({ id, failed: String((error && error.message) || error) }); }
};
self.postMessage({ ready: true });
