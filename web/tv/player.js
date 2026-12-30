// The full-screen player: plays a channel, falls through its links when one fails,
// and handles the remote while watching. Screen-drawing helpers are handed in by app.js.

import { tr } from "./words.js";
import { scoreOf, order, DEAD, SLOW, UNKNOWN } from "./catalog.js";
import { onNow } from "./guide.js";

const START_TIMEOUT_MS = 14_000;
const PROBE_MS = 1_300;
const BANNER_MS = 4_500;
const PANEL_MS = 9_000;
const ZAP_DELAY_MS = 350;
const MENU_MS = 20_000;
const NOTE_MS = 2_200;
const TYPE_MS = 1_600;
const LEVEL_MS = 700;
const GUIDE_DELAY_MS = 250;   // on top of the wait before a channel is opened, so channels flicked past are never asked about
const GUIDE_TICK_MS = 20_000; // how often the programme lines catch up with the clock
const SWIPE_FRACTION = 0.18; // how far across the screen a sideways swipe must go to change channel
const DIMMEST = 0.25;        // a web page can only darken the picture, and never to black
const REFUSED = 300; // a link scripts may not read: behind any link known to work, ahead of slow ones

const HLS_TYPE = "application/vnd.apple.mpegurl";
const pathOf = (url) => url.split(/[?#]/)[0];
const looksLikeHls = (url) => /\.m3u8?$/i.test(pathOf(url)) || /\.m3u8/i.test(url);
const looksLikeFile = (url) => /\.(mp4|m4v|webm|mp3|aac|ogg|oga|flv|mkv|ts)$/i.test(pathOf(url));
/** true: a playlist, false: a plain media file, null: can't tell from the address. */
const guessHls = (url) => (looksLikeHls(url) ? true : looksLikeFile(url) ? false : null);
// Safari plays these lists itself, and does it better (and with AirPlay) than a script can.
const PREFER_NATIVE = /^((?!chrome|chromium|android|crios|fxios|edg).)*safari/i.test(navigator.userAgent);

const ICON = {
  play: "M8 5v14l11-7z",
  pause: "M6 19h4V5H6v14zm8-14v14h4V5h-4z",
  sound: "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z",
  silent: "M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z",
  bright: "M20 8.69V4h-4.69L12 .69 8.69 4H4v4.69L.69 12 4 15.31V20h4.69L12 23.31 15.31 20H20v-4.69L23.31 12 20 8.69zM12 18c-3.31 0-6-2.69-6-6s2.69-6 6-6 6 2.69 6 6-2.69 6-6 6zm0-10c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4z",
};
const ASPECTS = [
  { id: "fit", title: "Fit", detail: "The whole picture, with bars if needed" },
  { id: "fill", title: "Fill", detail: "Fills the screen and crops the edges" },
  { id: "stretch", title: "Stretch", detail: "Fills the screen and changes the shape" },
];
const clamp = (v) => Math.max(0, Math.min(1, v));
const prefs = {
  get() { try { return JSON.parse(localStorage.getItem("airwave.player") || "{}") || {}; } catch { return {}; } },
  set(v) { try { localStorage.setItem("airwave.player", JSON.stringify({ ...prefs.get(), ...v })); } catch { /* this visit only */ } },
};

let hlsLoading = null;
/** hls.js is large, so it is fetched the first time something is played, not when the app opens. */
function loadHls() {
  hlsLoading ||= new Promise((resolve) => {
    if (window.Hls) return resolve(window.Hls);
    const s = document.createElement("script");
    s.src = "/tv/vendor/hls.min.js";
    s.onload = () => resolve(window.Hls || null);
    s.onerror = () => resolve(null);
    document.head.append(s);
  });
  return hlsLoading;
}

function languageName(code) {
  if (!code || code === "und") return "";
  try { const name = new Intl.DisplayNames(["en"], { type: "language" }).of(code); return name && name !== code ? name[0].toUpperCase() + name.slice(1) : ""; } catch { return ""; }
}

const remembered = new Map(); // channel id -> { at, links }

/**
 * Orders a channel's links: sharpest picture first, dead ones last. A script may only read a
 * playlist whose server allows it; links that refuse are kept and handed to the browser's own
 * player where it has one, which needs no such permission.
 */
async function rank(channel, native) {
  const streams = channel.streams;
  if (!streams.length) return [];
  const saved = remembered.get(channel.id);
  // Used again only if the channel still has exactly those links: the list may have been refreshed since.
  if (saved && Date.now() - saved.at < 20 * 60_000 && saved.links.length === streams.length && saved.links.every((l) => streams.some((s) => s.url === l.url))) return saved.links;
  const results = await Promise.all(streams.map(async (s) => {
    const abort = new AbortController();
    const timer = setTimeout(() => abort.abort(), PROBE_MS);
    try {
      const response = await fetch(s.url, { signal: abort.signal, credentials: "omit", cache: "no-store", referrerPolicy: "no-referrer" });
      if (!response.ok) return { score: DEAD, readable: true, hls: guessHls(s.url) };
      const type = (response.headers.get("content-type") || "").toLowerCase();
      if ((type.startsWith("video/") || type.startsWith("audio/")) && !type.includes("mpegurl")) {
        abort.abort(); // a file or an endless stream: knowing it answers is enough
        return { score: UNKNOWN, readable: true, hls: false };
      }
      const text = (await response.text()).slice(0, 65536);
      const playlist = text.includes("#EXTM3U");
      return { score: scoreOf(text), readable: true, hls: playlist ? true : guessHls(s.url) };
    } catch (e) {
      if (e && e.name === "AbortError") return { score: SLOW, readable: null, hls: guessHls(s.url) }; // too slow to say
      // Refused to scripts, or not there at all. The two look the same from inside a page.
      return { score: native ? REFUSED : DEAD, readable: false, hls: guessHls(s.url) };
    } finally { clearTimeout(timer); }
  }));
  const tagged = streams.map((s, i) => ({ ...s, readable: results[i].readable, hls: results[i].hls }));
  const links = order(tagged, results.map((r) => r.score));
  if (results.some((r) => r.score > SLOW)) remembered.set(channel.id, { at: Date.now(), links });
  return links;
}

export class Player {
  /**
   * @param hooks { card(channel, {now}), plate(channel), describe(channel), caution(channel), isFavourite(id),
   *                toggleFavourite(channel), onPlayed(channel), onChannel(channel), requestClose(), focus(el), keysMode(), toast(text),
   *                guide(channel) -> { list, credit } or null, clockTime(ms) }
   */
  constructor(hooks) {
    this.hooks = hooks;
    this.root = document.getElementById("player");
    this.video = document.getElementById("video");
    this.$ = (id) => document.getElementById(id);
    this.queue = []; this.index = 0; this.isOpen = false; this.panel = false; this.failed = false;
    this.token = 0; this.hls = null; this.timers = {};
    this.guide = null; this.guideToken = 0;

    this.root.addEventListener("click", (e) => this.onClick(e));
    let at = null;
    this.root.addEventListener("mousemove", (e) => {
      const moved = !at || Math.abs(e.clientX - at.x) + Math.abs(e.clientY - at.y) > 6;
      if (!moved) return; // the page shifting under a still pointer is not the viewer asking for the list
      const first = !at; at = { x: e.clientX, y: e.clientY };
      if (first || this.hooks.keysMode() || this.failed) return;
      if (this.menu) this.touch(); // on its way to a line of the menu: keep it open
      else this.showPanel(false);
    });
    this.native = this.video.canPlayType(HLS_TYPE) !== "";
    document.addEventListener("fullscreenchange", () => { this.$("p-full").setAttribute("aria-label", document.fullscreenElement ? tr("Leave full screen") : tr("Full screen")); });
    if (!document.fullscreenEnabled) this.$("p-full").hidden = true;

    this.previous = null; this.typed = ""; this.menu = null; this.sleepAt = null; this.brightness = 1; this.swallow = 0;
    this.aspect = ASPECTS.some((a) => a.id === prefs.get().aspect) ? prefs.get().aspect : "fit";
    this.root.classList.add(this.aspect);
    const video = this.video, saved = Number(prefs.get().volume);
    video.volume = saved >= 0 && saved <= 1 ? saved : 1;
    // Phones from Apple keep the volume to the hardware buttons: a page may ask, but nothing changes.
    this.volumeFixed = (() => { const was = video.volume; try { video.volume = was > 0.5 ? 0.4 : 0.6; const stuck = video.volume === was; video.volume = was; return stuck; } catch { return true; } })();
    if (this.volumeFixed) this.$("p-volume").hidden = true;
    this.$("p-volume").addEventListener("input", (e) => { this.setVolume(Number(e.target.value) / 100); this.touch(); });
    video.addEventListener("volumechange", () => this.renderSound());
    video.addEventListener("pause", () => this.renderPlayState());
    video.addEventListener("play", () => this.renderPlayState());
    video.addEventListener("resize", () => { if (this.isOpen) this.renderNow(); });
    this.bindGestures();
    this.renderSound();
  }

  get channel() { return this.queue[this.index]; }

  // ------------------------------------------------------------ lifecycle

  open(queue, index) {
    this.queue = queue; this.index = Math.max(0, Math.min(index, queue.length - 1));
    this.previous = null; this.typed = ""; this.quality = null;
    this.video.muted = false; this.autoMuted = false;
    this.isOpen = true; this.root.hidden = false;
    this.closeMenu();
    this.buildStrip();
    this.hidePanel();
    this.start(0);
  }

  close() {
    if (!this.isOpen) return;
    this.isOpen = false; this.token++;
    this.guideToken++; this.guide = null;
    this.teardown();
    for (const t of Object.values(this.timers)) clearTimeout(t);
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    if (document.pictureInPictureElement) document.exitPictureInPicture().catch(() => {});
    this.video.muted = false; this.autoMuted = false; this.show("p-unmute", false);
    this.sleepAt = null; this.typed = ""; this.setBrightness(1);
    for (const id of ["p-menu", "p-paused", "p-typed", "p-note", "p-level", "p-swipe"]) this.show(id, false);
    this.menu = null;
    if ("mediaSession" in navigator) { try { navigator.mediaSession.metadata = null; } catch { /* fine */ } }
    this.root.hidden = true;
  }

  // -------------------------------------------------------------- actions

  zap(delta) { if (this.queue.length > 1) this.select((this.index + delta + this.queue.length) % this.queue.length, true); }

  /** Takes a hidden channel out of the queue, keeping the place of the one that is playing. */
  drop(channel) {
    const at = this.queue.indexOf(channel);
    if (at < 0 || this.queue.length < 2) return;
    this.queue = this.queue.filter((c) => c !== channel);
    if (this.index > at) this.index--;
    if (this.previous != null) this.previous = this.previous === at ? null : this.previous > at ? this.previous - 1 : this.previous;
    this.buildStrip();
  }

  select(target, debounce = false) {
    if (target < 0 || target >= this.queue.length) return;
    if (target !== this.index) this.previous = this.index;
    this.index = target;
    this.hooks.onChannel(this.channel);
    this.markStrip();
    this.start(debounce ? ZAP_DELAY_MS : 0); // holding Down flicks through channels; only the one you stop on is opened
  }

  start(delay) {
    const token = ++this.token;
    this.teardown();
    this.failed = false; this.checked = false;
    this.restarts = 0;
    this.quality = null;
    this.show("p-error", false); this.show("p-sound", false); this.show("p-paused", false); this.show("p-wait", true);
    this.$("p-wait-note").textContent = "";
    this.guide = null;
    this.renderNow();
    this.showBanner();
    clearTimeout(this.timers.start);
    this.timers.start = setTimeout(() => this.play(token), delay);
    this.lookInGuide(delay + GUIDE_DELAY_MS);
  }

  // ---------------------------------------------------------------- guide

  /** What is on now and next, or null when no guide says. */
  onNow() { return this.guide ? onNow(this.guide.list, Date.now()) : null; }

  /**
   * Finds out what is on, once a channel has been settled on. An answer that comes after the
   * name banner has gone brings the banner back once, with the programme on it.
   */
  lookInGuide(delay) {
    const token = ++this.guideToken, channel = this.channel;
    clearTimeout(this.timers.guide); clearInterval(this.timers.guideTick);
    if (!this.hooks.guide) return;
    const ask = async () => { try { return await this.hooks.guide(channel); } catch { return null; } };
    this.timers.guide = setTimeout(async () => {
      const found = await ask();
      if (token !== this.guideToken || !found) return;
      this.guide = found;
      this.renderGuide();
      if (this.$("p-banner").hidden && !this.panel && !this.menu && !this.failed) this.showBanner();
      this.timers.guideTick = setInterval(async () => {
        if (!this.onNow()) {
          // The list has run out: there may be a newer one.
          const newer = await ask();
          if (token !== this.guideToken) return;
          this.guide = newer && onNow(newer.list, Date.now()) ? newer : null;
          if (!this.guide) clearInterval(this.timers.guideTick);
        }
        this.renderGuide();
      }, GUIDE_TICK_MS);
    }, delay);
  }

  /** The programme lines under the channel's name, or null when there is nothing to say. */
  guideLines() {
    const on = this.onNow();
    if (!on) return null;
    const time = this.hooks.clockTime;
    const line = (cls, label, title, when) => {
      const row = document.createElement("div"); row.className = cls;
      const b = document.createElement("b"); b.textContent = label;
      const t = document.createElement("span"); t.className = "g-title"; t.textContent = title;
      const w = document.createElement("span"); w.className = "g-time"; w.textContent = when;
      row.append(b, t, w);
      return row;
    };
    const box = document.createElement("div"); box.className = "p-guide";
    if (on.now) {
      const [from, to, title] = on.now;
      const bar = document.createElement("div"); bar.className = "g-bar";
      const done = document.createElement("i"); done.style.width = `${(Math.max(0, Math.min(1, (Date.now() - from) / (to - from))) * 100).toFixed(1)}%`;
      bar.append(done);
      box.append(line("g-now", tr("Now"), title, `${time(from)} – ${time(to)}`), bar);
    }
    if (on.next) box.append(line("g-next", tr("Next"), on.next[2], time(on.next[0])));
    return box;
  }

  /** Puts the programme lines where the channel's name is shown, without redrawing the rest. */
  renderGuide() {
    for (const info of this.root.querySelectorAll(".p-info")) {
      const old = info.querySelector(".p-guide"), fresh = this.guideLines();
      if (old && fresh) old.replaceWith(fresh); else if (old) old.remove(); else if (fresh) info.append(fresh);
    }
    if (this.menu === "main") this.renderMenu();
  }

  async play(token) {
    const channel = this.channel;
    const links = await rank(channel, this.native);
    if (token !== this.token) return;
    if (await this.tryEach(links, token)) return; // (playing, or another channel was picked meanwhile)

    // Every link the app knew has been tried. Before the viewer is told, the latest list is asked
    // once whether the channel has a link that was not among them: links are repaired upstream
    // every day, and the list on this device can be hours old. If there is one it plays, with
    // nobody pressing anything, and the channel carries it from then on.
    this.checked = false;
    if (this.hooks.latest) {
      this.$("p-wait-note").textContent = tr("Looking for a newer link");
      let found = null;
      try { found = await this.hooks.latest(channel); } catch { /* could not ask: told as before */ }
      if (token !== this.token) return;
      this.$("p-wait-note").textContent = "";
      this.checked = Boolean(found && found.checked);
      const tried = new Set([...channel.streams, ...links].map((l) => l.url));
      const newer = found && found.channel ? found.channel.streams.filter((l) => !tried.has(l.url)) : [];
      if (newer.length) {
        this.queue = this.queue.slice(); // (the list it came from is not ours to change)
        this.queue[this.index] = found.channel;
        if (found.channel.id !== channel.id) this.hooks.onChannel(found.channel); // (one found again by name has a new id: the address bar should name it)
        this.renderNow();
        this.say(tr("Found a newer link"));
        const ranked = await rank({ ...found.channel, streams: newer }, this.native);
        if (token !== this.token) return;
        if (await this.tryEach(ranked, token)) return;
      }
    }
    this.fail();
  }

  /** Tries links in order. True when one is playing, and also when another channel was picked meanwhile: either way there is nothing more to do. */
  async tryEach(links, token) {
    for (const link of links) {
      const ok = await this.tryLink(link, token);
      if (token !== this.token || ok) return true;
      this.teardown();
    }
    return false;
  }

  /** Resolves true once picture or sound is actually running, false if this link will not play here. */
  async tryLink(link, token) {
    const video = this.video;
    const attempt = (ms, setup) => new Promise((resolve) => {
      let done = false;
      const finish = (ok) => {
        if (done) return;
        done = true; clearTimeout(timer);
        video.removeEventListener("playing", onPlaying); video.removeEventListener("error", onError);
        resolve(ok);
      };
      const onPlaying = () => finish(true), onError = () => finish(false);
      const timer = setTimeout(() => finish(false), ms);
      video.addEventListener("playing", onPlaying);
      video.addEventListener("error", onError);
      setup(finish);
    });

    // With hls.js: needs the server's permission to read the playlist, works in every modern browser.
    const withScript = async () => {
      if (link.hls === false || link.readable === false) return false;
      const Hls = await loadHls();
      if (token !== this.token || !Hls || !Hls.isSupported()) return false;
      const ok = await attempt(START_TIMEOUT_MS, (finish) => {
        const hls = this.hls = new Hls({ enableWorker: true, backBufferLength: 30 });
        hls.on(Hls.Events.MANIFEST_PARSED, () => this.playNow());
        hls.on(Hls.Events.ERROR, (_, data) => {
          if (!data.fatal) return;
          if (!this.playing) return finish(false);
          if (data.type === Hls.ErrorTypes.MEDIA_ERROR && !this.recovered) { this.recovered = true; hls.recoverMediaError(); return; }
          this.onStall(token);
        });
        hls.loadSource(link.url);
        hls.attachMedia(video);
      });
      if (!ok && token === this.token) this.teardown();
      return ok;
    };
    // Handing the address to the browser: plain files anywhere, playlists where the browser plays them itself.
    const direct = async () => {
      if (link.hls === true && !this.native) return false;
      const ok = await attempt(link.hls === null ? 9_000 : START_TIMEOUT_MS, () => { video.src = link.url; this.playNow(); });
      if (!ok && token === this.token) this.teardown();
      return ok;
    };

    let ok = false;
    for (const way of PREFER_NATIVE && link.hls !== false ? [direct, withScript] : [withScript, direct]) {
      ok = await way();
      if (token !== this.token) return false;
      if (ok) break;
    }
    if (!ok) return false;

    this.playing = true;
    this.show("p-wait", false);
    const soundOnly = video.videoWidth === 0 && video.readyState >= 1;
    this.show("p-sound", soundOnly);
    if (soundOnly) {
      const plate = this.hooks.plate(this.channel);
      plate.classList.add("big"); plate.id = "p-sound-plate";
      this.$("p-sound-plate").replaceWith(plate);
      this.$("p-sound-name").textContent = this.channel.name;
    }
    video.onwaiting = () => { if (this.playing) this.show("p-wait", true); };
    video.onplaying = () => this.show("p-wait", false);
    video.onerror = () => { if (this.playing) this.onStall(token); };
    video.onended = () => { if (this.playing) this.onStall(token); }; // live TV has no end: treat one as a dropped stream
    this.hooks.onPlayed(this.channel);
    this.announce();
    this.renderNow(); this.renderPlayState();
    if (this.menu) this.renderMenu(); // the stream's own choices are known now
    return true;
  }

  /** Tells the device what is playing, so a lock screen, a headset or a keyboard's media keys can show and change it. */
  announce() {
    if (!("mediaSession" in navigator) || typeof MediaMetadata === "undefined") return;
    try {
      const c = this.channel;
      navigator.mediaSession.metadata = new MediaMetadata({ title: c.name, artist: "Airwave IPTV", artwork: c.logo ? [{ src: c.logo }] : [] });
      const more = this.queue.length > 1;
      navigator.mediaSession.setActionHandler("nexttrack", more ? () => this.zap(1) : null);
      navigator.mediaSession.setActionHandler("previoustrack", more ? () => this.zap(-1) : null);
      navigator.mediaSession.setActionHandler("play", () => this.setPlaying(true));
      navigator.mediaSession.setActionHandler("pause", () => this.setPlaying(false));
    } catch { /* an older browser: nothing lost */ }
  }

  /**
   * Browsers only start sound after the viewer has touched the page. Opened from a link, the
   * picture starts silent with a button for the sound instead of not starting at all.
   */
  playNow() {
    const video = this.video;
    const started = video.play();
    if (!started) return;
    started.catch((e) => {
      if (!e || e.name !== "NotAllowedError" || video.muted) return;
      video.muted = true;
      this.autoMuted = true; // the browser's doing, not the viewer's: the first touch undoes it
      this.show("p-unmute", true);
      video.play().catch(() => {});
    });
  }

  unmute() {
    if (!this.autoMuted) return;
    this.autoMuted = false;
    this.video.muted = false;
    this.show("p-unmute", false);
  }

  /** The link that was playing broke. Start over once; if it breaks again, say so instead of looping. */
  onStall(token) {
    if (token !== this.token) return;
    if (this.restarts >= 1) return this.fail();
    this.restarts++;
    const again = ++this.token;
    this.teardown();
    this.show("p-wait", true);
    this.play(again);
  }

  fail() {
    this.teardown();
    this.failed = true;
    if (this.hooks.onFailed) this.hooks.onFailed(this.channel); // remembered, so the lists can show it faint
    this.closeMenu();
    this.show("p-wait", false); this.show("p-sound", false); this.show("p-paused", false);
    const c = this.channel;
    this.$("p-error-title").textContent = tr("{0} isn't playing here", c.name);
    this.$("p-error-text").textContent =
      (c.geo ? tr("This stream is limited to viewers in its home country, or its broadcaster has taken it offline for now.")
        : tr("The stream is offline, or its server doesn't allow playback in a web browser. The Android app can often play what a browser can't."))
      + (this.checked ? " The channel list was checked just now and has no newer link for it." : "")
      + (c.youtube ? " Its official stream is also on YouTube." : "");
    const error = this.$("p-error");
    error.querySelector('[data-act="next"]').hidden = this.queue.length < 2;
    error.querySelector('[data-act="youtube"]').hidden = !c.youtube;
    this.show("p-error", true);
    this.hidePanel();
    if (this.hooks.keysMode()) this.hooks.focus(error.querySelector(this.queue.length > 1 ? '[data-act="next"]' : '[data-act="retry"]'));
  }

  teardown() {
    this.playing = false; this.recovered = false;
    const video = this.video;
    video.onwaiting = video.onplaying = video.onerror = video.onended = null;
    if (this.hls) { try { this.hls.destroy(); } catch {} this.hls = null; }
    video.pause();
    video.removeAttribute("src");
    video.load();
  }

  // ---------------------------------------------------------------- panel

  show(id, on) { this.$(id).hidden = !on; }

  renderNow() {
    const c = this.channel;
    const info = document.createElement("div"); info.className = "p-info";
    const name = document.createElement("div"); name.className = "heading one-line"; name.textContent = c.name;
    const meta = document.createElement("div"); meta.className = "meta one-line";
    for (const part of this.hooks.describe(c)) { const s = document.createElement("span"); s.textContent = part; meta.append(s); }
    const note = (text, cls) => { const s = document.createElement("span"); if (cls) s.className = cls; s.textContent = text; meta.append(s); };
    if (this.playing && this.video.videoHeight > 0) note(`${this.video.videoHeight}p`);
    if (this.queue.length > 1) note(`${this.index + 1} of ${this.queue.length}`, "faint");
    if (this.video.muted && !this.autoMuted) note(tr("Sound off"), "gold");
    if (this.sleepAt) note(tr("Sleep in {0} min", this.sleepMinutesLeft()), "gold");
    info.append(name, meta);
    const lines = this.guideLines();
    if (lines) info.append(lines);
    for (const id of ["p-now", "p-banner"]) {
      const box = this.$(id); const plate = this.hooks.plate(c);
      const wrap = document.createElement("div"); wrap.className = "p-now"; wrap.append(plate, info.cloneNode(true));
      if (id === "p-now") box.replaceChildren(plate, info); else box.replaceChildren(wrap);
    }
    const caution = this.hooks.caution(c);
    this.$("p-caution").hidden = !caution; this.$("p-caution").textContent = caution || "";
    this.root.querySelectorAll('.p-actions [data-act="youtube"]').forEach((b) => { b.hidden = !c.youtube; });
    this.root.querySelectorAll('.p-actions [data-act="prev"], .p-actions [data-act="next"]').forEach((b) => { b.hidden = this.queue.length < 2; });
    this.renderFavourite();
  }

  renderFavourite() {
    const on = this.hooks.isFavourite(this.channel.id);
    const b = this.$("p-fav"); b.textContent = on ? tr("In Favourites") : tr("Add to Favourites"); b.classList.toggle("selected", on);
  }

  /** The list being zapped through. Long lists show a window around the current channel. */
  buildStrip() {
    const strip = this.$("p-strip");
    const from = Math.max(0, this.index - 40), to = Math.min(this.queue.length, this.index + 80);
    const cards = [];
    for (let i = from; i < to; i++) { const card = this.hooks.card(this.queue[i]); card.dataset.q = i; cards.push(card); }
    strip.replaceChildren(...cards);
    this.stripFrom = from; this.stripTo = to;
    this.markStrip();
  }

  markStrip() {
    if (this.index < this.stripFrom || this.index >= this.stripTo) return this.buildStrip();
    for (const card of this.$("p-strip").children) card.classList.toggle("now", Number(card.dataset.q) === this.index);
  }

  currentCard() { return this.$("p-strip").querySelector(`[data-q="${this.index}"]`); }

  showBanner() {
    this.show("p-banner", !this.panel);
    clearTimeout(this.timers.banner);
    this.timers.banner = setTimeout(() => this.show("p-banner", false), BANNER_MS);
  }

  showPanel(withFocus = true) {
    if (!this.panel) {
      this.panel = true;
      if (this.menu) this.closeMenu();
      this.root.classList.add("panel-open");
      this.show("p-panel", true); this.show("p-banner", false);
      this.renderNow(); this.renderPlayState();
      const card = this.currentCard();
      if (card) { const strip = this.$("p-strip"); strip.scrollLeft = card.offsetLeft - parseFloat(getComputedStyle(strip).paddingLeft); }
      if (withFocus && card) this.hooks.focus(card);
    }
    this.touch();
  }

  hidePanel() {
    this.panel = false;
    this.root.classList.remove("panel-open");
    this.show("p-panel", false);
    clearTimeout(this.timers.panel);
    this.renderPlayState();
    if (this.root.contains(document.activeElement)) document.activeElement.blur();
  }

  /** Any key, tap or mouse movement keeps the panel up a little longer. */
  touch() {
    clearTimeout(this.timers.panel);
    if (this.panel) this.timers.panel = setTimeout(() => this.hidePanel(), PANEL_MS);
    clearTimeout(this.timers.menu);
    if (this.menu) this.timers.menu = setTimeout(() => this.closeMenu(), MENU_MS);
  }

  // ------------------------------------------------------------- controls

  /** On live TV, playing again means "now", not the moment it was paused. */
  setPlaying(on) {
    const v = this.video;
    if (!this.playing) return;
    if (!on) return v.pause();
    try {
      const live = this.hls && this.hls.liveSyncPosition;
      if (typeof live === "number" && live > v.currentTime + 4) v.currentTime = live;
      else if (!this.hls && v.seekable.length && !isFinite(v.duration)) {
        const end = v.seekable.end(v.seekable.length - 1);
        if (end - v.currentTime > 12) v.currentTime = end - 6;
      }
    } catch { /* not seekable: carry on from here */ }
    v.play().catch(() => {});
  }

  togglePlay() { this.setPlaying(this.video.paused); this.touch(); }

  renderPlayState() {
    const paused = this.playing && this.video.paused;
    for (const b of this.root.querySelectorAll('[data-act="play"]')) {
      b.setAttribute("aria-label", paused ? tr("Play") : tr("Pause"));
      b.querySelector("path").setAttribute("d", paused ? ICON.play : ICON.pause);
    }
    this.show("p-paused", paused && !this.panel && !this.menu && !this.failed);
  }

  toggleMute() {
    this.autoMuted = false; this.show("p-unmute", false);
    this.video.muted = !this.video.muted;
    this.say(this.video.muted ? tr("Sound off") : tr("Sound on"));
  }

  setVolume(value) {
    const v = clamp(value);
    this.video.volume = v;
    if (v > 0 && this.video.muted) { this.video.muted = false; this.autoMuted = false; this.show("p-unmute", false); }
    prefs.set({ volume: v });
  }

  renderSound() {
    const silent = this.video.muted || this.video.volume === 0, b = this.$("p-mute");
    b.setAttribute("aria-label", silent ? tr("Turn sound on") : tr("Turn sound off"));
    b.querySelector("path").setAttribute("d", silent ? ICON.silent : ICON.sound);
    this.$("p-volume").value = String(Math.round((this.video.muted ? 0 : this.video.volume) * 100));
  }

  /** A page cannot reach the screen's backlight, so this darkens the picture instead. */
  setBrightness(value) {
    this.brightness = Math.max(DIMMEST, clamp(value));
    this.video.style.filter = this.brightness < 1 ? `brightness(${this.brightness.toFixed(2)})` : "";
  }

  setAspect(id) {
    for (const a of ASPECTS) this.root.classList.toggle(a.id, a.id === id);
    this.aspect = id;
    prefs.set({ aspect: id });
  }

  recall() { if (this.previous != null) this.select(this.previous); }

  canPip() {
    const v = this.video;
    return (document.pictureInPictureEnabled && typeof v.requestPictureInPicture === "function")
      || (typeof v.webkitSupportsPresentationMode === "function" && v.webkitSupportsPresentationMode("picture-in-picture"));
  }

  togglePip() {
    const v = this.video;
    if (!this.canPip()) return this.say(tr("This browser has no small window"));
    try {
      if (document.pictureInPictureElement) document.exitPictureInPicture();
      else if (typeof v.requestPictureInPicture === "function") v.requestPictureInPicture().catch(() => this.say(tr("The small window could not be opened")));
      else v.webkitSetPresentationMode(v.webkitPresentationMode === "picture-in-picture" ? "inline" : "picture-in-picture");
    } catch { this.say(tr("The small window could not be opened")); }
  }

  /** Stops playback and leaves the player after `minutes`; null turns the timer off. */
  sleepIn(minutes) {
    clearTimeout(this.timers.sleep);
    this.sleepAt = minutes ? Date.now() + minutes * 60_000 : null;
    if (minutes) this.timers.sleep = setTimeout(() => {
      this.sleepAt = null;
      this.video.pause();
      if (this.hooks.toast) this.hooks.toast(tr("Sleep timer: playback stopped"));
      this.hooks.requestClose();
    }, minutes * 60_000);
  }

  sleepMinutesLeft() { return this.sleepAt ? Math.max(1, Math.ceil((this.sleepAt - Date.now()) / 60_000)) : null; }

  // Picture sizes, sound languages and subtitles, where the stream and the browser offer a choice.

  qualities() {
    const levels = this.hls ? this.hls.levels || [] : [];
    const heights = [...new Set(levels.map((l) => l.height).filter((h) => h > 0))].sort((a, b) => b - a);
    return heights.length > 1 ? heights : [];
  }

  chooseQuality(height) {
    if (!this.hls) return;
    if (height == null) this.hls.currentLevel = -1; // hand the choice back
    else {
      let best = -1;
      this.hls.levels.forEach((l, i) => { if (l.height === height && (best < 0 || l.bitrate > this.hls.levels[best].bitrate)) best = i; });
      if (best < 0) return;
      this.hls.currentLevel = best;
    }
    this.quality = height;
  }

  audioChoices() {
    const tracks = this.hls ? this.hls.audioTracks || [] : [];
    if (tracks.length < 2) return [];
    return tracks.map((t, i) => ({ label: t.name || languageName(t.lang) || tr("Sound {0}", i + 1), on: this.hls.audioTrack === i, pick: () => { this.hls.audioTrack = i; } }));
  }

  subtitleChoices() {
    const out = [];
    if (this.hls && (this.hls.subtitleTracks || []).length) {
      const hls = this.hls;
      out.push({ label: tr("Off"), on: hls.subtitleTrack < 0, pick: () => { hls.subtitleTrack = -1; } });
      hls.subtitleTracks.forEach((t, i) => out.push({ label: t.name || languageName(t.lang) || tr("Subtitles {0}", i + 1), on: hls.subtitleTrack === i, pick: () => { hls.subtitleDisplay = true; hls.subtitleTrack = i; } }));
      return out;
    }
    const tracks = [...this.video.textTracks].filter((t) => t.kind === "subtitles" || t.kind === "captions");
    if (!tracks.length) return out;
    const show = (chosen) => { for (const t of tracks) t.mode = t === chosen ? "showing" : "disabled"; };
    out.push({ label: tr("Off"), on: !tracks.some((t) => t.mode === "showing"), pick: () => show(null) });
    tracks.forEach((t, i) => out.push({ label: t.label || languageName(t.language) || tr("Subtitles {0}", i + 1), on: t.mode === "showing", pick: () => show(t) }));
    return out;
  }

  // ----------------------------------------------------------------- menu

  openMenu(page = "main") {
    if (this.panel) this.hidePanel();
    if (page !== "main") this.menuFrom = page; // so coming back lands on the line that led here
    else if (!this.menu) this.menuFrom = null;
    this.menu = page;
    this.show("p-menu", true); this.show("p-banner", false);
    this.renderMenu();
    this.renderPlayState();
    this.touch();
  }

  closeMenu() {
    if (!this.menu) return this.show("p-menu", false);
    this.menu = null;
    clearTimeout(this.timers.menu);
    if (this.$("p-menu").contains(document.activeElement)) document.activeElement.blur();
    this.show("p-menu", false);
    this.renderPlayState();
  }

  /** Back inside the menu: a list of choices returns to the menu, the menu closes. */
  menuBack() { if (this.menu && this.menu !== "main") this.openMenu("main"); else this.closeMenu(); }

  renderMenu() {
    const then = (action) => () => { action(); this.openMenu("main"); }; // after a choice, back to the menu to see it took
    let title = tr("Options"), items = [], note = "";
    const on = this.onNow(), time = this.hooks.clockTime;
    if (this.menu === "main") {
      const height = this.video.videoHeight;
      const page = (id) => ({ page: id, pick: () => this.openMenu(id) });
      if (on) items.push({ title: tr("Programme guide"), value: on.now ? tr("Now: {0}", on.now[2]) : `${time(on.next[0])}: ${on.next[2]}`, ...page("guide") });
      if (this.previous != null) items.push({ title: tr("Last channel"), value: this.queue[this.previous].name, pick: () => { this.recall(); this.closeMenu(); } });
      items.push({ title: tr("Picture size"), value: tr(ASPECTS.find((a) => a.id === this.aspect).title), ...page("picture") });
      if (this.qualities().length) items.push({ title: tr("Quality"), value: this.quality ? `${this.quality}p` : tr("Automatic") + (height ? tr(" ({0}p now)", height) : ""), ...page("quality") });
      const audio = this.audioChoices(), subtitles = this.subtitleChoices();
      if (audio.length) items.push({ title: tr("Sound language"), value: (audio.find((a) => a.on) || audio[0]).label, ...page("audio") });
      if (subtitles.length) items.push({ title: tr("Subtitles"), value: (subtitles.find((a) => a.on) || subtitles[0]).label, ...page("subtitles") });
      items.push({ title: tr("Sleep timer"), value: this.sleepAt ? tr("{0} min left", this.sleepMinutesLeft()) : tr("Off"), ...page("sleep") });
      if (this.canPip()) items.push({ title: tr("Small window"), value: tr("Keep watching over other pages"), pick: () => { this.closeMenu(); this.togglePip(); } });
      if (this.hooks.hide) items.push({ title: tr("Hide this channel"), value: tr("Takes it out of every list. Settings can bring it back."), pick: () => {
        const gone = this.channel;
        this.closeMenu();
        if (this.queue.length > 1) { this.zap(1); this.drop(gone); } else this.hooks.requestClose();
        this.hooks.hide(gone);
      } });
    } else if (this.menu === "guide") {
      title = tr("On {0}", this.channel.name);
      const about = (p, lead) => [lead, p[3], p[5], p[4]].filter(Boolean).join("  ·  ");
      const stay = () => this.touch();
      if (on && on.now) items.push({ title: on.now[2], value: about(on.now, tr("Now, {0} to {1}", time(on.now[0]), time(on.now[1]))), on: true, pick: stay });
      // One that comes later can be pressed for a reminder; the tick says it is set.
      const bell = (p) => ({ on: this.hooks.isReminded(this.channel.id, p[0]), pick: () => { this.hooks.remind(this.channel, p); this.openMenu("guide"); } });
      if (on && on.next) items.push({ title: on.next[2], value: about(on.next, tr("Next, at {0}", time(on.next[0]))), ...bell(on.next) });
      for (const p of on ? on.later : []) items.push({ title: p[2], value: about(p, time(p[0])), brief: true, ...bell(p) });
      note = on ? `${tr("Press a later programme to be reminded of it.")} ${tr("From {0}. Guides are kept by volunteers and can be wrong or late. Times are in this device's time zone.", tr(this.guide.credit))}` : tr("No programme guide covers this channel at the moment.");
    } else if (this.menu === "picture") {
      title = tr("Picture size");
      items = ASPECTS.map((a) => ({ title: tr(a.title), value: tr(a.detail), on: this.aspect === a.id, pick: then(() => this.setAspect(a.id)) }));
    } else if (this.menu === "quality") {
      title = tr("Quality");
      items = [{ title: tr("Automatic"), value: tr("Follows your connection"), on: !this.quality, pick: then(() => this.chooseQuality(null)) },
        ...this.qualities().map((h) => ({ title: `${h}p`, on: this.quality === h, pick: then(() => this.chooseQuality(h)) }))];
    } else if (this.menu === "audio") {
      title = tr("Sound language");
      items = this.audioChoices().map((a) => ({ title: a.label, on: a.on, pick: then(a.pick) }));
    } else if (this.menu === "subtitles") {
      title = tr("Subtitles");
      items = this.subtitleChoices().map((a) => ({ title: a.label, on: a.on, pick: then(a.pick) }));
    } else if (this.menu === "sleep") {
      title = tr("Sleep timer");
      items = [{ title: tr("Off"), on: !this.sleepAt, pick: then(() => this.sleepIn(null)) },
        ...[15, 30, 60, 90].map((m) => ({ title: tr("{0} minutes", m), pick: then(() => this.sleepIn(m)) }))];
    }
    this.$("p-menu-title").textContent = title;
    const rows = items.map((item) => {
      const row = document.createElement("button");
      row.type = "button"; row.className = (item.on ? "p-row on" : "p-row") + (item.brief ? " brief" : ""); row.dataset.focus = "";
      const text = document.createElement("span");
      const b = document.createElement("b"); b.textContent = item.title; text.append(b);
      if (item.value) { const small = document.createElement("small"); small.textContent = item.value; text.append(small); }
      row.append(text);
      row.pick = item.pick;
      if (item.page && item.page === this.menuFrom) row.classList.add("from");
      return row;
    });
    this.$("p-menu-items").replaceChildren(...rows);
    if (note) { const p = document.createElement("p"); p.className = "p-menu-note"; p.textContent = note; this.$("p-menu-items").append(p); }
    if (this.hooks.keysMode()) this.hooks.focus(rows.find((r) => r.classList.contains("on") || r.classList.contains("from")) || rows[0]);
  }

  // ---------------------------------------------------- notes and numbers

  say(text) {
    const el = this.$("p-note");
    el.textContent = text; el.hidden = false;
    clearTimeout(this.timers.note);
    this.timers.note = setTimeout(() => { el.hidden = true; }, NOTE_MS);
    if (this.panel) this.renderNow();
  }

  /** Channels are numbered by their place in the list being watched: 1 is the first. */
  type(digit) {
    if (this.queue.length < 2) return;
    this.typed = (this.typed + digit).replace(/^0+/, "").slice(0, 4);
    clearTimeout(this.timers.type);
    const n = Number(this.typed);
    if (this.typed && n * 10 > this.queue.length) return this.commitTyped(); // no longer number can follow
    if (this.typed) this.timers.type = setTimeout(() => this.commitTyped(), TYPE_MS);
    this.renderTyped();
  }

  commitTyped() {
    clearTimeout(this.timers.type);
    const n = Number(this.typed);
    this.typed = ""; this.renderTyped();
    if (!n) return;
    if (n <= this.queue.length) this.select(n - 1); else this.say(tr("No channel {0} in this list", n));
  }

  cancelTyped() { clearTimeout(this.timers.type); this.typed = ""; this.renderTyped(); }

  renderTyped() {
    const el = this.$("p-typed"), c = this.queue[Number(this.typed) - 1];
    el.hidden = !this.typed;
    el.querySelector("b").textContent = this.typed;
    el.querySelector("span").textContent = c ? c.name : tr("No channel with this number");
  }

  // ------------------------------------------------------- touch gestures

  showLevel(kind, value, active) {
    const el = this.$("p-level");
    clearTimeout(this.timers.level);
    if (!kind) { this.timers.level = setTimeout(() => { el.hidden = true; }, LEVEL_MS); return; }
    el.querySelector("path").setAttribute("d", kind === "brightness" ? ICON.bright : value <= 0 ? ICON.silent : ICON.sound);
    el.querySelector("i").style.width = `${Math.round(value * 100)}%`;
    el.querySelector("b").textContent = `${kind === "brightness" ? tr("Brightness") : tr("Volume")} ${Math.round(value * 100)}%`;
    el.hidden = false; this.$("p-note").hidden = true;
    if (!active) this.timers.level = setTimeout(() => { el.hidden = true; }, LEVEL_MS + 500);
  }

  showSwipe(fraction) {
    const el = this.$("p-swipe");
    if (Math.abs(fraction) < 0.04 || this.queue.length < 2) { el.hidden = true; return; }
    const forward = fraction < 0, armed = Math.abs(fraction) > SWIPE_FRACTION;
    const target = this.queue[(this.index + (forward ? 1 : -1) + this.queue.length) % this.queue.length];
    el.classList.toggle("armed", armed);
    el.querySelector("small").textContent = armed ? tr("{0}: let go to switch", forward ? tr("Next") : tr("Previous")) : forward ? tr("Next") : tr("Previous");
    el.querySelector("b").textContent = target.name;
    el.hidden = false;
  }

  /**
   * With a finger: up or down on the left half is brightness, on the right half volume, and
   * sideways is the next or previous channel. A swipe is read once it has clearly started.
   */
  bindGestures() {
    const root = this.root, SLOP = 12, EDGE = 24;
    let g = null;
    root.addEventListener("pointerdown", (e) => {
      g = null;
      if (e.pointerType === "mouse" || !e.isPrimary) return;
      if (e.target instanceof Element && e.target.closest("button, input, .p-strip, .p-menu, .p-card")) return;
      g = { id: e.pointerId, x: e.clientX, y: e.clientY, mode: null, from: 0, dx: 0 };
    });
    root.addEventListener("pointermove", (e) => {
      if (!g || e.pointerId !== g.id) return;
      const dx = e.clientX - g.x, dy = e.clientY - g.y, w = root.clientWidth, h = root.clientHeight;
      if (!g.mode && (Math.abs(dx) > SLOP || Math.abs(dy) > SLOP)) {
        if (g.y < EDGE || g.y > h - EDGE) g.mode = "ignore"; // the edges belong to the phone's own swipes
        else if (Math.abs(dy) <= Math.abs(dx)) g.mode = "channel";
        else if (g.x < w / 2) { g.mode = "brightness"; g.from = this.brightness; }
        else if (this.volumeFixed) { g.mode = "ignore"; this.say(tr("Use the volume buttons on your device")); }
        else { g.mode = "volume"; g.from = this.video.muted ? 0 : this.video.volume; }
        this.touch();
      }
      const value = clamp(g.from - dy / (h * 0.66)); // two thirds of the height is the whole range
      if (g.mode === "volume") { this.setVolume(value); this.showLevel("volume", value, true); }
      else if (g.mode === "brightness") { this.setBrightness(value); this.showLevel("brightness", this.brightness, true); }
      else if (g.mode === "channel") { g.dx = dx; this.showSwipe(dx / w); }
    });
    const end = (e) => {
      if (!g || e.pointerId !== g.id) return;
      const done = g; g = null;
      if (!done.mode) return; // a tap: the click that follows handles it
      this.swallow = performance.now() + 120; // some browsers still send a click after a drag
      if (done.mode === "volume" || done.mode === "brightness") this.showLevel(null);
      if (done.mode === "channel") {
        this.showSwipe(0);
        if (e.type === "pointerup" && Math.abs(done.dx) > root.clientWidth * SWIPE_FRACTION) this.zap(done.dx < 0 ? 1 : -1);
      }
    };
    root.addEventListener("pointerup", end);
    root.addEventListener("pointercancel", end);
  }

  // ---------------------------------------------------------------- input

  toggleFullscreen() {
    if (!document.fullscreenEnabled) return;
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {}); else this.root.requestFullscreen().catch(() => {});
  }

  onClick(e) {
    if (performance.now() < this.swallow) return; // the end of a swipe, not a tap
    this.unmute(); // any touch of the player is the viewer's go-ahead for sound
    const row = e.target.closest(".p-row");
    if (row) { this.touch(); row.pick(); return; }
    const button = e.target.closest("[data-act], .card, input");
    if (!button) { // a tap on the picture
      if (this.menu) return this.closeMenu();
      if (!this.failed) this.panel ? this.hidePanel() : this.showPanel(false);
      return;
    }
    this.touch();
    if (button.tagName === "INPUT") return;
    if (button.classList.contains("card")) { this.select(Number(button.dataset.q)); this.hidePanel(); return; }
    switch (button.dataset.act) {
      case "unmute": break; // done above
      case "close": this.hooks.requestClose(); break;
      case "prev": this.zap(-1); break;
      case "next": this.zap(1); break;
      case "retry": this.start(0); break;
      case "youtube": window.open(this.channel.youtube, "_blank", "noopener"); break;
      case "favourite": this.hooks.toggleFavourite(this.channel); this.renderFavourite(); break;
      case "play": this.togglePlay(); break;
      case "mute": this.toggleMute(); break;
      case "menu": this.openMenu(); break;
      case "menu-back": this.menuBack(); break;
      case "fullscreen": this.toggleFullscreen(); break;
    }
  }

  /**
   * Remote and keyboard keys while watching. Returns "back" when the app should leave the player,
   * true when the key was used here, false to let normal focus movement have it.
   */
  onKey(e, isBack) {
    this.touch();
    this.unmute();
    const k = e.key;
    if (/^[0-9]$/.test(k)) { if (!e.repeat) this.type(Number(k)); return true; }
    if (k === "f" || k === "F") { this.toggleFullscreen(); return true; }
    if (k === "m" || k === "M") { if (!e.repeat) this.toggleMute(); return true; }
    if (k === "p" || k === "P") { if (!e.repeat) this.togglePip(); return true; }
    if (k === "+" || k === "=" || k === "-") {
      if (this.volumeFixed) this.say(tr("Use the volume buttons on your device"));
      else { this.setVolume((this.video.muted ? 0 : this.video.volume) + (k === "-" ? -0.1 : 0.1)); this.showLevel("volume", this.video.volume, false); }
      return true;
    }
    if (k === "ChannelUp" || k === "PageUp" || k === "MediaTrackNext") { this.zap(1); return true; }
    if (k === "ChannelDown" || k === "PageDown" || k === "MediaTrackPrevious") { this.zap(-1); return true; }
    if (k === "MediaPlayPause" || k === "k" || k === "K" || (k === " " && !this.panel && !this.menu)) { if (!e.repeat) this.togglePlay(); return true; }
    if (k === "MediaPlay") { this.setPlaying(true); return true; }
    if (k === "MediaPause") { this.setPlaying(false); return true; }
    if (k === "MediaStop") return "back";
    if (this.typed) { // Enter jumps now, Back forgets the number
      if (isBack) { this.cancelTyped(); return true; }
      if (k === "Enter") { this.commitTyped(); return true; }
    }
    if (this.menu) {
      if (isBack) { this.menuBack(); return true; }
      return false; // arrows and Enter belong to the menu
    }
    if (isBack) {
      if (this.panel) { this.hidePanel(); return true; } // Back puts the list away; a second Back leaves the channel
      return "back";
    }
    if (this.panel) return false;
    if (k === "ArrowUp") { this.zap(-1); return true; }
    if (k === "ArrowDown") { this.zap(1); return true; }
    if (this.failed) return false; // Try again / Next channel have the focus
    if (k === "Enter" || k === "ArrowLeft" || k === "ArrowRight" || k === "ContextMenu") { if (!e.repeat) this.showPanel(true); return true; }
    return false;
  }
}
