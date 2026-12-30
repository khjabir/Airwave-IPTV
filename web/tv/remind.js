// Programme reminders in a browser: they ring while Airwave is open, in this tab or another one in
// the background. A page that is closed can't ring; the Android app can.

export const EARLY_MS = 60_000;

export class Reminders {
  /** `ring(reminder)` is called when one is due. A reminder: { id, channel, title, start, stop }. */
  constructor({ store, ring, clock = Date.now, later = (fn, ms) => setTimeout(fn, ms), cancel = (t) => clearTimeout(t) }) {
    Object.assign(this, { store, ring, clock, later, cancel });
    this.timer = null;
    this.all = (store.get("airwave.reminders", []) || []).filter((r) => r && typeof r.id === "string" && r.stop > clock()).sort((a, b) => a.start - b.start);
    this.arm();
  }
  isSet(id, start) { return this.all.some((r) => r.id === id && r.start === start); }
  save() { this.store.set("airwave.reminders", this.all); this.arm(); }
  /** Sets the reminder, or takes it back. Returns whether it is set afterwards. */
  toggle(r) {
    const had = this.isSet(r.id, r.start);
    this.all = had ? this.all.filter((x) => x.id !== r.id || x.start !== r.start) : [...this.all, r].sort((a, b) => a.start - b.start);
    this.save();
    return !had;
  }
  arm() {
    if (this.timer !== null) this.cancel(this.timer);
    this.timer = null;
    if (!this.all.length) return;
    // (never set further ahead than an hour: a computer that slept would otherwise ring late by as long as it slept)
    this.timer = this.later(() => this.look(), Math.max(0, Math.min(this.all[0].start - EARLY_MS - this.clock(), 60 * 60_000)));
  }
  look() {
    const now = this.clock(), ready = this.all.filter((r) => r.start - EARLY_MS <= now + 1000);
    if (ready.length) { this.all = this.all.filter((r) => !ready.includes(r)); this.save(); } else this.arm();
    for (const r of ready) if (r.stop > now) this.ring(r);
  }
}
