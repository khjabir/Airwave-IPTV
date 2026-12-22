// The full-screen player: plays a channel, falls through its links when one fails,
// and handles the remote while watching. Screen-drawing helpers are handed in by app.js.

import { scoreOf, order, DEAD, SLOW, UNKNOWN } from "./catalog.js";

const START_TIMEOUT_MS = 14_000;
const PROBE_MS = 1_300;
const BANNER_MS = 4_500;
const PANEL_MS = 9_000;
const ZAP_DELAY_MS = 350;
const REFUSED = 300; // a link scripts may not read: behind any link known to work, ahead of slow ones

const HLS_TYPE = "application/vnd.apple.mpegurl";
const pathOf = (url) => url.split(/[?#]/)[0];
const looksLikeHls = (url) => /\.m3u8?$/i.test(pathOf(url)) || /\.m3u8/i.test(url);
const looksLikeFile = (url) => /\.(mp4|m4v|webm|mp3|aac|ogg|oga|flv|mkv|ts)$/i.test(pathOf(url));
/** true: a playlist, false: a plain media file, null: can't tell from the address. */
const guessHls = (url) => (looksLikeHls(url) ? true : looksLikeFile(url) ? false : null);
// Safari plays these lists itself, and does it better (and with AirPlay) than a script can.
const PREFER_NATIVE = /^((?!chrome|chromium|android|crios|fxios|edg).)*safari/i.test(navigator.userAgent);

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
  if (saved && Date.now() - saved.at < 20 * 60_000) return saved.links;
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
   *                toggleFavourite(channel), onPlayed(channel), onChannel(channel), requestClose(), focus(el), keysMode() }
   */
  constructor(hooks) {
    this.hooks = hooks;
    this.root = document.getElementById("player");
    this.video = document.getElementById("video");
    this.$ = (id) => document.getElementById(id);
    this.queue = []; this.index = 0; this.isOpen = false; this.panel = false; this.failed = false;
    this.token = 0; this.hls = null; this.timers = {};

    this.root.addEventListener("click", (e) => this.onClick(e));
    let at = null;
    this.root.addEventListener("mousemove", (e) => {
      const moved = !at || Math.abs(e.clientX - at.x) + Math.abs(e.clientY - at.y) > 6;
      if (!moved) return; // the page shifting under a still pointer is not the viewer asking for the list
      const first = !at; at = { x: e.clientX, y: e.clientY };
      if (!first && !this.hooks.keysMode() && !this.failed) this.showPanel(false);
    });
    this.native = this.video.canPlayType(HLS_TYPE) !== "";
    document.addEventListener("fullscreenchange", () => { this.$("p-full").textContent = document.fullscreenElement ? "Leave full screen" : "Full screen"; });
    if (!document.fullscreenEnabled) this.$("p-full").hidden = true;
  }

  get channel() { return this.queue[this.index]; }

  // ------------------------------------------------------------ lifecycle

  open(queue, index) {
    this.queue = queue; this.index = Math.max(0, Math.min(index, queue.length - 1));
    this.isOpen = true; this.root.hidden = false;
    this.buildStrip();
    this.hidePanel();
    this.start(0);
  }

  close() {
    if (!this.isOpen) return;
    this.isOpen = false; this.token++;
    this.teardown();
    for (const t of Object.values(this.timers)) clearTimeout(t);
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    this.video.muted = false; this.show("p-unmute", false);
    if ("mediaSession" in navigator) { try { navigator.mediaSession.metadata = null; } catch { /* fine */ } }
    this.root.hidden = true;
  }

  // -------------------------------------------------------------- actions

  zap(delta) { if (this.queue.length > 1) this.select((this.index + delta + this.queue.length) % this.queue.length, true); }

  select(target, debounce = false) {
    if (target < 0 || target >= this.queue.length) return;
    this.index = target;
    this.hooks.onChannel(this.channel);
    this.markStrip();
    this.start(debounce ? ZAP_DELAY_MS : 0); // holding Down flicks through channels; only the one you stop on is opened
  }

  start(delay) {
    const token = ++this.token;
    this.teardown();
    this.failed = false;
    this.restarts = 0;
    this.show("p-error", false); this.show("p-sound", false); this.show("p-wait", true);
    this.renderNow();
    this.showBanner();
    clearTimeout(this.timers.start);
    this.timers.start = setTimeout(() => this.play(token), delay);
  }

  async play(token) {
    const channel = this.channel;
    const links = await rank(channel, this.native);
    if (token !== this.token) return;
    for (const link of links) {
      const ok = await this.tryLink(link, token);
      if (token !== this.token) return;
      if (ok) return;
      this.teardown();
    }
    this.fail();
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
    this.hooks.onPlayed(this.channel);
    this.announce();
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
      this.show("p-unmute", true);
      video.play().catch(() => {});
    });
  }

  unmute() {
    if (!this.video.muted) return;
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
    this.show("p-wait", false); this.show("p-sound", false);
    const c = this.channel;
    this.$("p-error-title").textContent = `${c.name} isn't playing here`;
    this.$("p-error-text").textContent =
      (c.geo ? "This stream is limited to viewers in its home country, or is offline for now."
        : "The stream is offline, or its server doesn't allow playback in a web browser. The Android app can often play what a browser can't.")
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
    video.onwaiting = video.onplaying = video.onerror = null;
    if (this.hls) { try { this.hls.destroy(); } catch {} this.hls = null; }
    video.pause();
    video.removeAttribute("src");
    video.load();
  }

  // ---------------------------------------------------------------- panel

  show(id, on) { this.$(id).hidden = !on; }

  renderNow() {
    const c = this.channel;
    const info = document.createElement("div");
    const name = document.createElement("div"); name.className = "heading one-line"; name.textContent = c.name;
    const meta = document.createElement("div"); meta.className = "meta one-line";
    for (const part of this.hooks.describe(c)) { const s = document.createElement("span"); s.textContent = part; meta.append(s); }
    if (this.queue.length > 1) { const s = document.createElement("span"); s.className = "faint"; s.textContent = `${this.index + 1} of ${this.queue.length}`; meta.append(s); }
    info.append(name, meta);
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
    const b = this.$("p-fav"); b.textContent = on ? "In Favourites" : "Add to Favourites"; b.classList.toggle("selected", on);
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
      this.root.classList.add("panel-open");
      this.show("p-panel", true); this.show("p-banner", false);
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
    if (this.root.contains(document.activeElement)) document.activeElement.blur();
  }

  /** Any key, tap or mouse movement keeps the panel up a little longer. */
  touch() {
    clearTimeout(this.timers.panel);
    if (this.panel) this.timers.panel = setTimeout(() => this.hidePanel(), PANEL_MS);
  }

  // ---------------------------------------------------------------- input

  toggleFullscreen() {
    if (!document.fullscreenEnabled) return;
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {}); else this.root.requestFullscreen().catch(() => {});
  }

  onClick(e) {
    this.unmute(); // any touch of the player is the viewer's go-ahead for sound
    const button = e.target.closest("[data-act], .card");
    if (!button) { // a tap on the picture
      if (this.video.paused && this.playing) this.video.play().catch(() => {});
      if (!this.failed) this.panel ? this.hidePanel() : this.showPanel(false);
      return;
    }
    this.touch();
    if (button.classList.contains("card")) { this.select(Number(button.dataset.q)); this.hidePanel(); return; }
    switch (button.dataset.act) {
      case "unmute": break; // done above
      case "close": this.hooks.requestClose(); break;
      case "prev": this.zap(-1); break;
      case "next": this.zap(1); break;
      case "retry": this.start(0); break;
      case "youtube": window.open(this.channel.youtube, "_blank", "noopener"); break;
      case "favourite": this.hooks.toggleFavourite(this.channel); this.renderFavourite(); break;
      case "fill": { const on = this.root.classList.toggle("fill"); this.$("p-fill").textContent = `Fill screen: ${on ? "on" : "off"}`; break; }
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
    if (k === "f" || k === "F") { this.toggleFullscreen(); return true; }
    if (k === "ChannelUp" || k === "PageUp" || k === "MediaTrackNext") { this.zap(1); return true; }
    if (k === "ChannelDown" || k === "PageDown" || k === "MediaTrackPrevious") { this.zap(-1); return true; }
    if (k === "MediaPlayPause" || (k === " " && !this.panel)) { this.video.paused ? this.video.play().catch(() => {}) : this.video.pause(); return true; }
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
