// The first visit: which country and language come first on Home. Both are filled in already, so one
// press starts. The channel list loads meanwhile, and a choice takes effect as it is made. Someone who
// has used Airwave in this browser before is never asked. The Android app does the same (ui/Welcome.kt).

export const KEY_WELCOMED = "airwave.welcomed"; // absent: never asked. false: asked, not answered yet. true: answered.

/** Whether to ask. A shared channel link or a setup link is somebody wanting something particular: that comes first. */
export function isFirstVisit(store, keys, hash = "") {
  const said = store.get(KEY_WELCOMED, null);
  if (said === true || (said === null && keys.some((k) => store.get(k, null) !== null))) return false;
  return !/^#\/(watch|setup|list)\//.test(hash);
}

/** What to offer first, from shared/places.json. The same rules hold in data/Places.kt. */
export function likelyCountries(places, chosen, start, device) {
  return [...new Set([chosen, start, device])].filter((c) => c && Object.hasOwn(places.countries, c));
}
export function likelyLanguages(places, chosen, country, start, device) {
  const known = new Set(places.languages);
  return [...new Set([chosen, ...((Object.hasOwn(places.countries, country || "") && places.countries[country]) || []).slice(0, 8), start, device])].filter((l) => l && known.has(l));
}
/** Those whose name holds what was typed, the ones that begin with it first. A short name such as UAE counts too. */
export function search(all, typed) {
  const t = typed.trim().toLowerCase();
  const rank = (p) => (p.short.includes(t) ? 0 : p.words.some((w) => w.startsWith(t)) ? 1 : p.words.some((w) => w.includes(t)) ? 2 : 3);
  return all.map((p) => [p, rank(p)]).filter(([, r]) => r < 3).sort((a, b) => a[1] - b[1]).map(([p]) => p);
}

export class Welcome {
  /**
   * `d` holds what the page lends it: h, icon, ICON, tr, tongue, focus, keys(), appEl, under (what lies beneath),
   * taste(), start (the defaults), choose(change), country(code), english(type, value), language(name), flag(code), done(), sorry().
   */
  constructor(d) { this.d = d; this.el = null; this.asked = null; this.from = null; }
  get open() { return this.el !== null; }

  show() {
    const { h, appEl, under } = this.d;
    this.el = h("section", { class: "welcome", "aria-label": this.d.tr("Welcome to Airwave") });
    under.forEach((el) => el.setAttribute("inert", ""));
    appEl.classList.add("welcoming");
    appEl.append(this.el);
    this.fetchPlaces().catch(() => {}); // asked for again when it is needed
    this.front();
  }

  fetchPlaces() {
    this.places ||= fetch("/tv/shared/places.json").then((r) => { if (!r.ok) throw new Error(`HTTP ${r.status}`); return r.json(); });
    this.places.catch(() => { this.places = null; });
    return this.places;
  }

  button(cls, pick, ...children) {
    const b = this.d.h("button", { class: cls, type: "button", data: { focus: "" } }, ...children);
    b.addEventListener("click", pick);
    return b;
  }

  front() {
    const { h, tr, flag, country, language } = this.d, taste = this.d.taste();
    this.asked = null;
    const choice = (what, label, value, badge) => {
      const b = this.button("w-pick", () => this.ask(what), h("span", null, h("small", { text: label }), h("b", null, badge && h("i", { text: badge }), h("span", { text: value }))));
      b.setAttribute("aria-label", `${label}: ${value}`);
      return b;
    };
    this.picks = { country: choice("country", tr("Country"), taste.country ? country(taste.country) : tr("None"), taste.country && flag(taste.country)),
      language: choice("language", tr("Language"), taste.language ? language(taste.language) : tr("None")) };
    this.go = this.button("w-start", () => this.finish(), tr("Start watching"));
    this.el.replaceChildren(h("div", { class: "screen w-front" }, h("div", { class: "w-body" },
      h("img", { src: "/assets/icons/mark.png", alt: "", class: "w-mark" }),
      h("h1", { class: "display", text: tr("Welcome to Airwave") }),
      h("p", { text: tr("Channels from this country and in this language come first. You can change both later in Settings.") }),
      h("div", { class: "w-picks" }, this.picks.country, this.picks.language)), this.go));
    this.entry = this.from ? this.picks[this.from] : this.go; // back from a list, the highlight returns to what opened it
    if (this.d.keys()) this.d.focus(this.entry);
  }

  async ask(what) {
    const d = this.d;
    let places;
    try { places = await this.fetchPlaces(); } catch { return d.sorry(); }
    if (!this.open || this.asked) return;
    this.asked = this.from = what;
    // The browser's own Back, or a swipe, closes the list again rather than leaving the page.
    history.pushState({ n: ((history.state && history.state.n) || 0) + 1 }, "");
    this.list(places);
  }

  list(places) {
    const { h, tr, icon, ICON } = this.d, d = this.d, taste = d.taste(), forCountry = this.asked === "country", chosen = taste[this.asked];
    const place = (key) => {
      const name = forCountry ? d.country(key) : d.language(key);
      const words = [name, forCountry ? d.english(key) : key].map((w) => w.toLowerCase());
      return { key, name, words, short: forCountry ? [key.toLowerCase(), (places.also[key] || "").toLowerCase()] : [], badge: forCountry ? d.flag(key) : null };
    };
    const order = new Intl.Collator(d.tongue()).compare;
    const all = (forCountry ? Object.keys(places.countries) : places.languages).map(place).sort((a, b) => order(a.name, b.name));
    const likely = (forCountry ? likelyCountries(places, chosen, d.start.country, d.device.country) : likelyLanguages(places, chosen, taste.country, d.start.language, d.device.language)).map(place);
    const none = { key: null, name: tr("None") };
    const pick = (key) => { d.choose({ [this.asked]: key }); this.back(); };
    const tile = (p) => { const b = this.button(p.key === chosen ? "setting w-place on" : "setting w-place", () => pick(p.key), h("span", null, p.badge && h("i", { text: p.badge }), h("b", { text: p.name }))); if (p.key === chosen) b.setAttribute("aria-current", "true"); return b; };
    const title = (text) => h("h2", { class: "title grid-title", text });

    const grid = h("div", { class: "grid w-places" });
    const nothing = h("p", { class: "prose dim", role: "status" });
    const hint = forCountry ? tr("Find a country") : tr("Find a language");
    const field = h("input", { type: "text", placeholder: hint, "aria-label": hint, maxlength: "40", autocomplete: "off", autocapitalize: "off", spellcheck: "false", enterkeyhint: "search", data: { focus: "" } });
    const fill = () => {
      const typed = field.value.trim();
      const found = typed ? search(all, typed) : null;
      grid.replaceChildren(...(found ? found.map(tile) : [title(tr("Suggested")), ...(chosen === null ? [none, ...likely] : [...likely, none]).map(tile), title(tr("A to Z")), ...all.map(tile)]));
      nothing.textContent = found && !found.length ? tr("Nothing called \u201C{0}\u201D", typed) : "";
      screen.scrollTop = 0;
    };
    field.addEventListener("input", fill);
    field.addEventListener("keydown", (e) => {
      if (e.key !== "Enter" || e.isComposing) return;
      e.preventDefault(); e.stopPropagation();
      const first = grid.querySelector("[data-focus]");
      if (d.keys() && first) d.focus(first); else field.blur(); // done typing: a phone's keyboard goes away
    });
    const back = this.button("round", () => this.back(), icon(ICON.back));
    back.setAttribute("aria-label", tr("Back")); back.dataset.act = "w-back";
    const screen = h("div", { class: "screen w-list" },
      h("div", { class: "w-head" },
        h("header", { class: "screen-head list-head" }, back, h("h1", { class: "display one-line", text: forCountry ? tr("Choose a country") : tr("Choose a language") })),
        h("label", { class: "search-box" }, icon(ICON.search), field)),
      nothing, grid);
    fill();
    this.el.replaceChildren(screen);
    this.entry = grid.querySelector("[data-focus]"); // what is chosen now stands first
    if (d.keys()) d.focus(this.entry, true);
  }

  /** Back from a list of choices. The entry made for it in the history goes too. */
  back() {
    if (!this.asked) return;
    this.front();
    history.back();
  }
  /** The browser went back by itself. */
  popped() { if (this.asked) this.front(); }

  focusEntry() { if (!this.el.contains(document.activeElement)) this.d.focus(this.entry); }

  finish() {
    const { appEl, under } = this.d, el = this.el;
    this.el = null;
    under.forEach((x) => x.removeAttribute("inert"));
    appEl.classList.remove("welcoming");
    el.setAttribute("inert", ""); el.classList.add("gone");
    setTimeout(() => el.remove(), 450);
    this.d.done();
  }
}
