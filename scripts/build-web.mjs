#!/usr/bin/env node
// Assembles the website and the web app into public/, which is what Vercel serves.
// No dependencies and nothing to install: `node scripts/build-web.mjs`.
//
//   web/                        -> public/                (the site, and the app under /tv/)
//   app/src/main/res/font       -> public/assets/fonts    (the same typeface the Android app uses)
//   docs/                       -> public/assets/img      (screenshots)
//   app/.../extra_channels.json -> public/tv/             (the same additions the Android app ships)
//   AirwaveIPTV-<version>.apk   -> public/download/       (newest one found in the project folder)

import { cp, mkdir, rm, readdir, readFile, writeFile, stat, copyFile } from "node:fs/promises";
import { createHash } from "node:crypto";
import { existsSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const out = join(root, "public");
const at = (...parts) => join(root, ...parts);

await rm(out, { recursive: true, force: true });
await cp(at("web"), out, { recursive: true, filter: (src) => !src.startsWith(at("web", "test")) });

// Shared with the Android app, so the two never drift apart.
await mkdir(join(out, "assets", "fonts"), { recursive: true });
for (const name of await readdir(at("app", "src", "main", "res", "font"))) {
  if (name.endsWith(".ttf")) await copyFile(at("app", "src", "main", "res", "font", name), join(out, "assets", "fonts", name));
}
if (existsSync(at("licenses", "AnekLatin-OFL.txt"))) await copyFile(at("licenses", "AnekLatin-OFL.txt"), join(out, "assets", "fonts", "OFL.txt"));
if (existsSync(at("licenses", "AnekMalayalam-OFL.txt"))) await copyFile(at("licenses", "AnekMalayalam-OFL.txt"), join(out, "assets", "fonts", "OFL-Malayalam.txt"));
await copyFile(at("app", "src", "main", "assets", "extra_channels.json"), join(out, "tv", "extra_channels.json"));

await mkdir(join(out, "assets", "img"), { recursive: true });
// The website shows the WebP copies of the screenshots, a fifteenth of the size; the PNGs are for the README.
for (const name of await readdir(at("docs", "screenshots"))) if (name.endsWith(".webp")) await copyFile(at("docs", "screenshots", name), join(out, "assets", "img", name));

// The newest APK in the project folder, if there is one. Without it the site's download button
// uses the latest GitHub release instead, so either way of publishing works.
const versionOf = (name) => (name.match(/(\d+(?:\.\d+)*)\.apk$/i) || [])[1] || "";
const newer = (a, b) => {
  const pa = a.split(".").map(Number), pb = b.split(".").map(Number);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) - (pb[i] || 0);
  return 0;
};
const apks = (await readdir(root)).filter((name) => /^AirwaveIPTV.*\.apk$/i.test(name)).sort((a, b) => newer(versionOf(b), versionOf(a)));
await mkdir(join(out, "download"), { recursive: true });
let latest = {};
if (apks.length) {
  const file = apks[0], bytes = await readFile(at(file));
  await writeFile(join(out, "download", file), bytes);
  let version = versionOf(file);
  if (!version) { // fall back to what the Android build says
    const gradle = await readFile(at("app", "build.gradle.kts"), "utf8").catch(() => "");
    version = (gradle.match(/versionName\s*=\s*"([^"]+)"/) || [])[1] || "";
  }
  latest = { file, url: `/download/${file}`, version, bytes: bytes.length, sha256: createHash("sha256").update(bytes).digest("hex") };
}
await writeFile(join(out, "download", "latest.json"), JSON.stringify(latest, null, 2) + "\n");

// A new name for the offline copy on every deploy, so browsers drop the old files.
const build = (process.env.VERCEL_GIT_COMMIT_SHA || "").slice(0, 10) || new Date().toISOString().replace(/\D/g, "").slice(0, 14);
const worker = join(out, "tv", "sw.js");
await writeFile(worker, (await readFile(worker, "utf8")).replace("__BUILD__", build));

let files = 0, size = 0;
for (const entry of await readdir(out, { recursive: true, withFileTypes: true })) {
  if (entry.isFile()) { files++; size += (await stat(join(entry.parentPath ?? entry.path, entry.name))).size; }
}
console.log(`public/ is ready: ${files} files, ${(size / 1048576).toFixed(1)} MB, build ${build}`);
console.log(latest.file ? `Android download: ${latest.file} (version ${latest.version || "unknown"})` : "No APK in the project folder: the download button will use the latest GitHub release.");
