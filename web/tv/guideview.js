// The guide page: what is on, channel by channel, over the next hours. With keys or a remote the
// whole grid is one thing to focus and the arrows walk its programmes; a mouse or a finger scrolls
// it both ways, and choosing a programme opens a card. Only the lines and hours near the window are
// ever built, so a day of three hundred channels costs what a screenful does.
import { tr, countryName, languageName } from "./words.js";

const HALF = 30 * 60_000, SPAN = 24 * 60 * 60_000;

const at = (list, moment, now) => list.find((p) => p[0] <= moment && p[1] > moment) || list.find((p) => p[0] > moment) || [...list].reverse().find((p) => p[1] > now) || null;

export class GuideView {
  /** hooks: { h, plate, glide(el, prop, to, instant), play(queue, index), remind(channel, p), isSet(id, start), time(ms), keys(), clock(), categoryLabel(c), look() } */
  constructor(hooks) {
    Object.assign(this, hooks);
    this.picked = "all"; this.lines = []; this.row = 0; this.moment = 0; this.card = null; this.grid = null; this.rows = [];
  }

  /** Fills `root`. `board`: channel id -> { list, credit }, or null while it is on its way; `off` when the guide is switched off. */
  render(root, { catalog, board, favourites, busy, off, head, switchOn }) {
    const { h } = this;
    const kept = this.grid && { left: this.scroll.scrollLeft, top: this.scroll.scrollTop, on: document.activeElement === this.grid, id: this.lines[this.row]?.channel.id, moment: this.moment, card: this.card };
    this.root = root; this.grid = null; this.card = null;
    const note = (title, text, ...more) => root.replaceChildren(head, h("div", { class: "notice" }, title && h("h2", { class: "heading", text: title }), h("p", { text }), ...more));
    if (off) return note(tr("The guide is switched off"), tr("It shows what is on now and later, where a public guide knows."), h("button", { class: "pill", type: "button", data: { focus: "", act: "guide-on" }, text: tr("Switch it on") }));
    if (!board || !board.size) {
      if (busy || !board) return root.replaceChildren(head, h("div", { class: "notice" }, h("div", { class: "spinner" }), h("p", { text: tr("Fetching the guide") })));
      return note(tr("No guide just now"), tr("The public guides couldn't be reached, or none of them covers the channels in your list. It is tried again by itself."));
    }
    const { language, country } = catalog.taste, loved = new Set(favourites);
    const known = catalog.channels.filter((c) => board.has(c.id));
    const picks = [
      ["all", tr("All"), () => true], ["fav", tr("Favourites"), (c) => loved.has(c.id)],
      language && ["lang", languageName(language), (c) => c.languages.includes(language)],
      country && ["country", countryName(country), (c) => c.country === country],
      ...["Movies", "Entertainment", "Music", "Sports", "News", "Kids"].map((k) => [`cat:${k}`, this.categoryLabel(k), (c) => c.categories.includes(k)]),
    ].filter((p) => p && (p[0] === "all" || known.filter(p[2]).length >= 2));
    const pick = picks.find((p) => p[0] === this.picked) || picks[0];
    // The order Home has them in: own playlists, the home language, the home country, then the rest by name.
    const rank = new Map();
    for (const r of catalog.home) if (/^(own:|home:lang|home:country-all$)/.test(r.key)) for (const c of r.channels) if (!rank.has(c.id)) rank.set(c.id, rank.size);
    const place = (c) => (loved.has(c.id) ? -1 : rank.get(c.id) ?? 1e9);
    this.lines = known.filter(pick[2]).map((c, i) => [c, i]).sort((a, b) => place(a[0]) - place(b[0]) || a[1] - b[1]).map(([channel]) => ({ channel, list: board.get(channel.id).list }));

    const now = this.clock();
    this.from = Math.floor(now / HALF) * HALF;
    const same = kept ? this.lines.findIndex((l) => l.channel.id === kept.id) : -1;
    this.row = Math.max(0, same); this.moment = kept && same >= 0 ? kept.moment : now;
    this.about = h("div", { class: "g-about", "aria-live": "polite" });
    const pills = h("div", { class: "pills g-pills", data: { group: "" } }, ...picks.map(([key, title]) =>
      h("button", { class: key === pick[0] ? "pill selected" : "pill", type: "button", data: { focus: "", guide: key }, text: title })));
    pills.addEventListener("click", (e) => { const b = e.target.closest("[data-guide]"); if (b) { this.picked = b.dataset.guide; this.redraw(b.dataset.guide); } });
    this.hours = h("div", { class: "g-hours" });
    this.lineNow = h("i", { class: "g-line" });
    this.body = h("div", { class: "g-body" }, h("div", { class: "g-top" }, h("div", { class: "g-corner" }), this.hours), this.lineNow);
    this.rows = this.lines.map((l, i) => {
      const strip = h("div", { class: "g-strip" });
      const el = h("div", { class: "g-row" }, h("button", { class: "g-ch", type: "button", tabindex: "-1", title: l.channel.name }), strip);
      el.line = l; el.index = i; el.strip = strip;
      return el;
    });
    this.body.append(...this.rows);
    this.scroll = h("div", { class: "g-scroll", tabindex: "0", role: "application", "aria-label": tr("Programme guide"), data: { focus: "", group: "" } }, this.body);
    this.grid = this.scroll;
    const back = h("button", { class: "round g-shift", type: "button", tabindex: "-1", "aria-label": tr("Earlier"), text: "‹" }), on = h("button", { class: "round g-shift", type: "button", tabindex: "-1", "aria-label": tr("Later"), text: "›" });
    back.addEventListener("click", () => this.shift(-1)); on.addEventListener("click", () => this.shift(1));
    root.replaceChildren(head, this.about, h("div", { class: "g-bar-top" }, pills, h("div", { class: "g-shifts" }, back, on)), this.scroll);
    this.measure();
    let queued = false;
    this.scroll.addEventListener("scroll", () => { if (!queued) { queued = true; requestAnimationFrame(() => { queued = false; this.paint(); }); } }, { passive: true });
    this.scroll.addEventListener("click", (e) => this.click(e));
    this.scroll.addEventListener("focus", () => this.select(true));
    this.scroll.addEventListener("blur", () => this.select(true));
    if (kept) { this.scroll.scrollLeft = kept.left; this.scroll.scrollTop = kept.top; }
    this.paint(true);
    this.select(true);
    if (kept && kept.on) this.scroll.focus({ preventScroll: true });
    if (kept && kept.card) { const l = this.lines.find((x) => x.channel.id === kept.card.id), p = l && l.list.find((x) => x[0] === kept.card.start); if (p) this.open(l, p); }
  }

  redraw(key) {
    this.scroll.scrollTop = 0; this.grid = null; this.row = 0; this.again();
    const b = this.root.querySelector(`[data-guide="${CSS.escape(key)}"]`);
    if (b && this.keys()) b.focus({ preventScroll: true });
  }

  measure() {
    // The sizes are the style sheet's, given in rem there.
    const css = getComputedStyle(this.scroll), rem = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16;
    const size = (name, otherwise) => (parseFloat(css.getPropertyValue(name)) || otherwise) * rem;
    this.name = size("--g-name", 6); this.per = size("--g-minute", 0.25); this.line = size("--g-line", 3.75);
    this.body.style.width = `${this.name + (SPAN / 60_000) * this.per}px`;
    this.window = Math.max(200, this.scroll.clientWidth - this.name);
  }
  x(ms) { return ((ms - this.from) / 60_000) * this.per; }

  /** Builds what the window shows, and a little around it. */
  paint(force = false) {
    if (!this.grid) return;
    const now = this.clock(), left = this.scroll.scrollLeft, step = Math.floor(left / (30 * this.per)), shown = Math.ceil(this.window / (30 * this.per)) + 1;
    const top = Math.floor(this.scroll.scrollTop / this.line) - 3, bottom = top + Math.ceil((this.scroll.clientHeight || 600) / this.line) + 7;
    if (!force && step === this.step && top === this.top) return this.stick(left);
    const fresh = force || step !== this.step;
    if (fresh) this.hours.replaceChildren(...Array.from({ length: shown + 1 }, (_, i) => {
      const t = this.from + (step + i) * HALF, el = this.h("span", { text: this.time(t) });
      el.style.left = `${this.x(t)}px`; return el;
    }));
    this.lineNow.style.left = `${this.name + this.x(now)}px`;
    const a = this.from + (step - 1) * HALF, b = this.from + (step + shown + 1) * HALF;
    this.rows.forEach((el, i) => {
      const near = i >= top && i <= bottom;
      if (!near) { if (el.built) { el.strip.replaceChildren(); el.built = null; } return; }
      const c = el.line.channel;
      if (!el.named) { el.named = true; el.firstChild.append(this.plate(c), this.h("span", { text: c.name })); el.firstChild.setAttribute("aria-label", c.name); }
      if (el.built === step && !force) return;
      el.built = step;
      el.strip.replaceChildren(...el.line.list.filter((p) => p[1] > a && p[0] < b && p[1] > this.from).map((p) => this.cell(el, p, now)));
    });
    this.step = step; this.top = top;
    this.mark();
    this.stick(left);
  }

  cell(row, p, now) {
    const from = Math.max(p[0], this.from), x = this.x(from), wide = Math.max(3, this.x(p[1]) - x - 3), live = p[0] <= now && p[1] > now;
    const el = this.h("button", { class: live ? "g-cell live" : "g-cell", type: "button", tabindex: "-1", "aria-label": `${p[2]}, ${this.time(p[0])} – ${this.time(p[1])}, ${row.line.channel.name}` },
      this.h("span", { class: "g-in" }, this.h("b", { text: p[2] }), this.h("small", { text: this.time(p[0]) })));
    el.style.left = `${x}px`; el.style.width = `${wide}px`;
    if (live) el.style.setProperty("--gone", `${Math.round(((now - from) / (p[1] - from)) * 100)}%`);
    if (this.isSet(row.line.channel.id, p[0])) el.classList.add("belled");
    el.p = p; el.left = x; el.wide = wide;
    return el;
  }

  /** A programme that began before the window's edge keeps its title in view. */
  stick(left) {
    for (const row of this.rows) if (row.built != null) for (const el of row.strip.children) {
      const by = Math.max(0, Math.min(left - el.left, el.wide - 30));
      if (by !== el.by) { el.by = by; el.firstChild.style.transform = by ? `translateX(${by}px)` : ""; }
    }
  }

  chosen() { const l = this.lines[this.row], now = this.clock(); return l ? { line: l, p: at(l.list, Math.max(this.moment, now), now) } : null; }

  mark() {
    const c = this.keys() && document.activeElement === this.grid ? this.chosen() : null;
    this.rows.forEach((row, i) => { row.classList.toggle("here", Boolean(c) && i === this.row); if (row.built != null) for (const el of row.strip.children) el.classList.toggle("sel", Boolean(c) && i === this.row && el.p === c.p); });
  }

  /** Shows what is chosen: in the words above the grid, and by bringing it into the window. */
  select(instant = false) {
    if (!this.grid) return;
    const c = this.chosen(), { h } = this;
    if (c && c.p) {
      const now = this.clock(), live = c.p[0] <= now;
      this.about.replaceChildren(h("h2", { class: "heading one-line", text: c.p[2] }), h("div", { class: "meta one-line" }, h("span", { class: "gold", text: `${this.time(c.p[0])} – ${this.time(c.p[1])}` }), h("span", { class: "dim", text: c.line.channel.name }),
        h("span", { class: "faint-text", text: live ? tr("Press Enter to watch") : this.isSet(c.line.channel.id, c.p[0]) ? tr("Reminder set. Press Enter to remove it") : tr("Press Enter to be reminded") })),
        h("p", { class: "dim", text: c.p[4] || c.p[3] || "" }));
    }
    if (this.keys() && document.activeElement === this.grid && c) {
      this.glide(this.scroll, "scrollTop", Math.max(0, (this.row - 2) * this.line), instant);
      if (c.p) {
        const a = this.x(Math.max(c.p[0], this.from)), b = this.x(c.p[1]), left = this.scroll.scrollLeft;
        const to = a < left ? a : b > left + this.window ? Math.min(a, b - this.window * 0.75) : left;
        if (to !== left) this.glide(this.scroll, "scrollLeft", Math.max(0, to), instant);
      }
    }
    this.mark();
  }

  /** An arrow key. False means it is not for the grid any more: on to the buttons above, or the menu. */
  move(dir, repeat) {
    const c = this.chosen(), now = this.clock();
    if (!c || this.card) return Boolean(this.card);
    if (dir === "up") { if (this.row === 0) return false; this.row--; }
    else if (dir === "down") { if (this.row < this.lines.length - 1) this.row++; }
    else if (dir === "right") { const next = c.p && c.line.list.find((p) => p[0] > c.p[0] && p[0] < this.from + SPAN); if (next) this.moment = next[0]; }
    else {
      const before = c.p && [...c.line.list].reverse().find((p) => p[0] < c.p[0] && p[1] > now);
      if (!before) { this.moment = now; this.select(); return false; }
      this.moment = Math.max(before[0], now);
    }
    this.select(repeat);
    return true;
  }

  enter() {
    const c = this.chosen();
    if (!c) return;
    if (!c.p || c.p[0] <= this.clock()) return this.watch(c.line);
    this.remind(c.line.channel, c.p); this.refreshBells(); this.select(true);
  }
  watch(line) { this.play(this.lines.map((l) => l.channel), this.lines.indexOf(line)); }
  refreshBells() { for (const row of this.rows) if (row.built != null) for (const el of row.strip.children) el.classList.toggle("belled", this.isSet(row.line.channel.id, el.p[0])); }

  click(e) {
    const row = e.target.closest(".g-row"), cell = e.target.closest(".g-cell");
    if (!row) return;
    this.row = row.index;
    if (cell) { this.moment = Math.max(cell.p[0], this.clock()); this.open(row.line, cell.p); } else if (e.target.closest(".g-ch")) this.watch(row.line);
  }

  /** A chosen programme, and what to do about it. */
  open(line, p) {
    this.close();
    const { h } = this, now = this.clock(), id = line.channel.id;
    const button = (text, pick, cls = "pill") => { const b = h("button", { class: cls, type: "button", text }); b.addEventListener("click", pick); return b; };
    const actions = h("div", { class: "line" });
    const fill = () => actions.replaceChildren(...(p[0] <= now ? [button(tr("Watch"), () => { this.close(); this.watch(line); }, "pill selected")]
      : [button(this.isSet(id, p[0]) ? tr("Remove the reminder") : tr("Remind me"), () => { this.remind(line.channel, p); this.refreshBells(); fill(); }, this.isSet(id, p[0]) ? "pill" : "pill selected"),
        button(tr("Watch the channel"), () => { this.close(); this.watch(line); })]));
    fill();
    const shut = button("×", () => this.close(), "round g-shut"); shut.setAttribute("aria-label", tr("Close"));
    const el = h("div", { class: "g-card", role: "dialog", "aria-label": p[2] },
      h("div", { class: "g-card-head" }, this.plate(line.channel), h("div", null, h("span", { class: "dim one-line", text: line.channel.name }), h("span", { class: "gold", text: `${this.time(p[0])} – ${this.time(p[1])}` })), shut),
      h("h2", { class: "title", text: p[2] }), p[3] && h("p", { class: "dim", text: p[3] }), p[4] && h("p", { class: "dim g-desc", text: p[4] }), actions);
    const veil = h("div", { class: "g-veil" }, el);
    veil.addEventListener("click", (e) => { if (e.target === veil) this.close(); });
    this.root.append(veil);
    this.card = { el: veil, id, start: p[0] };
    actions.firstChild.focus({ preventScroll: true });
  }
  close() { if (!this.card) return false; this.card.el.remove(); this.card = null; return true; }

  shift(by) { this.glide(this.scroll, "scrollLeft", Math.max(0, this.scroll.scrollLeft + by * this.window * 0.8), false); }

  /** Each minute: the line moves on, and what has ended leaves. A new half hour starts the grid afresh. */
  tick() {
    if (!this.grid || !this.root.isConnected) return;
    if (Math.floor(this.clock() / HALF) * HALF !== this.from) this.again(); else this.paint(true);
  }
}
