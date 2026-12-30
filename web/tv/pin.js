// Four digits in front of the adult category. Only a salted hash is kept, and guessing is slowed
// down. In a browser this keeps children out of the list; it is not a safe, since whoever can clear
// the site's data clears the PIN with it. The same rules as data/Pin.kt.

export const LENGTH = 4;
const FREE_TRIES = 5, WAIT_MS = 30_000, ROUNDS = 5_000;

async function hash(salt, digits) {
  const text = new TextEncoder().encode(`${salt}:${digits}`);
  if (!globalThis.crypto?.subtle) { let n = 5381; for (const b of text) n = (Math.imul(n, 33) ^ b) >>> 0; return `d${n.toString(16)}`; } // a page on plain http
  const key = await crypto.subtle.importKey("raw", text, "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt: new TextEncoder().encode(salt), iterations: ROUNDS }, key, 256);
  return [...new Uint8Array(bits)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export class Pin {
  /** `store`: { get(key, fallback), set(key, value) }. */
  constructor(store, clock = Date.now) { this.store = store; this.clock = clock; this.saved = store.get("airwave.pin", null); }
  get isSet() { return Boolean(this.saved && this.saved.hash); }
  /** Seconds until another try is allowed; 0 when one is. */
  secondsToWait() {
    const left = this.saved ? (this.saved.until || 0) - this.clock() : 0;
    return left <= 0 || left > WAIT_MS * 20 ? 0 : Math.ceil(left / 1000);
  }
  async set(digits) {
    const salt = Array.from(crypto.getRandomValues(new Uint8Array(16)), (b) => b.toString(16).padStart(2, "0")).join("");
    this.saved = { salt, hash: await hash(salt, digits), wrong: 0, until: 0 };
    this.store.set("airwave.pin", this.saved);
  }
  /** Whether these are the digits. Five wrong ones in a row are followed by a wait, and longer waits after that. */
  async check(digits) {
    if (!this.isSet) return true;
    if (this.secondsToWait() > 0) return false;
    const right = (await hash(this.saved.salt, digits)) === this.saved.hash;
    if (right) Object.assign(this.saved, { wrong: 0, until: 0 });
    else {
      this.saved.wrong = (this.saved.wrong || 0) + 1;
      if (this.saved.wrong >= FREE_TRIES) this.saved.until = this.clock() + WAIT_MS * Math.min(this.saved.wrong - FREE_TRIES + 1, 10);
    }
    this.store.set("airwave.pin", this.saved);
    return right;
  }
  remove() { this.saved = null; this.store.set("airwave.pin", null); }
}
