// Keeps the app's own files on the device so it opens without a connection and survives a flaky one.
// The channel lists are cached by the app itself (see app.js); video is never cached.
const BUILD = "__BUILD__"; // stamped by scripts/build-web.mjs so every deploy replaces the old files
const SHELL = `airwave-shell-${BUILD}`;
const FILES = [
  "/tv/", "/tv/app.css", "/tv/app.js", "/tv/catalog.js", "/tv/player.js", "/tv/logo.js", "/tv/logo-worker.js", "/tv/guide.js", "/tv/guide-worker.js", "/tv/guideview.js", "/tv/checker.js", "/tv/remind.js", "/tv/pin.js", "/tv/own.js", "/tv/setup.js", "/tv/words.js", "/tv/welcome.js", "/tv/lang/ml.json", "/tv/shared/places.json", "/tv/vendor/hls.min.js",
  "/tv/manifest.webmanifest", "/tv/extra_channels.json",
  "/assets/fonts/anek_regular.ttf", "/assets/fonts/anek_medium.ttf", "/assets/fonts/anek_semibold.ttf", "/assets/fonts/anek_display.ttf",
  "/assets/config.js", "/assets/icons/mark.png", "/assets/icons/favicon.png", "/assets/icons/icon-192.png",
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(SHELL)
      .then((cache) => Promise.all(FILES.map((url) => cache.add(url).catch(() => null)))) // one missing file must not block the rest
      .then(() => self.skipWaiting()),
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k.startsWith("airwave-shell-") && k !== SHELL).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  const url = new URL(request.url);
  if (request.method !== "GET" || url.origin !== self.location.origin) return; // lists, logos and video go straight to the network
  if (!url.pathname.startsWith("/tv/") && !url.pathname.startsWith("/assets/")) return;
  // Fresh from the network when there is one, from the device when there isn't.
  event.respondWith(
    fetch(request)
      .then((response) => {
        if (response.ok) { const copy = response.clone(); caches.open(SHELL).then((cache) => cache.put(request, copy)); }
        return response;
      })
      .catch(() => caches.match(request, { ignoreSearch: true }).then((hit) => hit || caches.match("/tv/"))),
  );
});

// A reminder was pressed: the page that is open goes to the channel, or a new one opens on it.
self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  const url = new URL((event.notification.data && event.notification.data.url) || "/tv/", self.location.origin).href;
  event.waitUntil(self.clients.matchAll({ type: "window", includeUncontrolled: true }).then(async (open) => {
    const page = open.find((c) => new URL(c.url).pathname.startsWith("/tv"));
    if (!page) return self.clients.openWindow(url);
    await page.focus();
    return page.navigate(url).catch(() => null);
  }));
});
