// Finds the newest Android build and points the download buttons at it.
// Order: a GitHub release with an .apk attached, the copy bundled with this site, then the Releases page.
import { REPO_URL, RELEASES_URL, LATEST_RELEASE_API } from "/assets/config.js";

for (const a of document.querySelectorAll("[data-repo]")) a.href = REPO_URL;
for (const a of document.querySelectorAll("[data-releases]")) a.href = RELEASES_URL;

const megabytes = (bytes) => `${(bytes / 1048576).toFixed(1)} MB`;

/** Compares dotted versions: 1.10 is newer than 1.9. */
function newer(a, b) {
  const pa = String(a || "0").split(/[.-]/).map((n) => parseInt(n, 10) || 0), pb = String(b || "0").split(/[.-]/).map((n) => parseInt(n, 10) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) > (pb[i] || 0);
  return false;
}

async function bundled() {
  try {
    const r = await fetch("/download/latest.json", { cache: "no-cache" });
    const j = r.ok ? await r.json() : null;
    return j && j.url ? j : null;
  } catch { return null; }
}

async function released() {
  try {
    const kept = sessionStorage.getItem("airwave.release");
    if (kept) return JSON.parse(kept);
  } catch { /* no storage: ask again */ }
  let found = null;
  try {
    const r = await fetch(LATEST_RELEASE_API, { headers: { Accept: "application/vnd.github+json" } });
    if (r.ok) {
      const j = await r.json();
      const asset = (j.assets || []).find((a) => /\.apk$/i.test(a.name));
      if (asset) found = { url: asset.browser_download_url, file: asset.name, version: String(j.tag_name || "").replace(/^v/i, ""), bytes: asset.size, page: j.html_url };
    }
  } catch { /* offline, or GitHub's hourly limit for this address: the bundled copy still works */ }
  try { sessionStorage.setItem("airwave.release", JSON.stringify(found)); } catch { /* fine */ }
  return found;
}

function show(build) {
  const detail = document.querySelector("[data-apk-detail]"), sum = document.querySelector("[data-apk-sum]");
  if (!build) {
    for (const el of document.querySelectorAll("[data-apk-label]")) el.textContent = "Get it from GitHub";
    if (detail) detail.textContent = "No build is published here yet. The README has the steps to build it yourself.";
    return;
  }
  for (const a of document.querySelectorAll("[data-apk]")) {
    a.href = build.url;
    if (build.url.startsWith("/")) a.setAttribute("download", build.file || "");
  }
  for (const el of document.querySelectorAll("[data-apk-label]")) el.textContent = "Download for Android";
  const facts = [build.version && `Version ${build.version}`, build.bytes && megabytes(build.bytes), "Android 7 or later"].filter(Boolean);
  if (detail) detail.textContent = facts.join(", ");
  if (sum && build.sha256) { sum.textContent = `SHA-256 ${build.sha256}`; sum.hidden = false; }
}

(async () => {
  const mine = await bundled();
  if (mine) show(mine); // on screen at once; replaced below only if GitHub has something newer
  const theirs = await released();
  if (theirs && (!mine || newer(theirs.version, mine.version))) show(theirs);
  else if (!mine) show(null);
})();
