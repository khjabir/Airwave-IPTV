#!/usr/bin/env node
// A small local server for public/, to look at the site before deploying:
//   node scripts/build-web.mjs && node scripts/serve-web.mjs   then open http://localhost:4173
import { createServer } from "node:http";
import { readFile, stat } from "node:fs/promises";
import { dirname, extname, join, normalize, sep } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..", "public");
const port = Number(process.env.PORT || process.argv[2] || 4173);
const TYPES = {
  ".html": "text/html; charset=utf-8", ".css": "text/css; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".mjs": "text/javascript; charset=utf-8",
  ".json": "application/json", ".webmanifest": "application/manifest+json", ".png": "image/png", ".svg": "image/svg+xml",
  ".ttf": "font/ttf", ".txt": "text/plain; charset=utf-8", ".apk": "application/vnd.android.package-archive",
};

createServer(async (request, response) => {
  try {
    const path = decodeURIComponent(new URL(request.url, "http://localhost").pathname);
    let file = normalize(join(root, path));
    if (file !== root && !file.startsWith(root + sep)) throw new Error("outside public/");
    if ((await stat(file)).isDirectory()) {
      if (!path.endsWith("/")) { response.writeHead(308, { Location: `${path}/` }); return response.end(); } // as Vercel does
      file = join(file, "index.html");
    }
    const body = await readFile(file);
    response.writeHead(200, { "Content-Type": TYPES[extname(file)] || "application/octet-stream", "Cache-Control": "no-cache" });
    response.end(body);
  } catch {
    const body = await readFile(join(root, "404.html")).catch(() => "Not found");
    response.writeHead(404, { "Content-Type": "text/html; charset=utf-8" });
    response.end(body);
  }
}).listen(port, () => console.log(`Airwave is at http://localhost:${port}  (the TV is at /tv/)`));
