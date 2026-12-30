// The app's words in other languages. The code is written in English and every sentence shown goes
// through tr(). A language is one file, lang/<code>.json, listing the English next to its
// translation; the Android app reads the same file. A sentence with no translation yet stays in
// English, so a new language can be added a few lines at a time: put its file in lang/, and its
// name here and in data/Words.kt.

export const TONGUES = [["en", "English"], ["ml", "മലയാളം"]];

let code = "en", table = {};
export const tongue = () => code;

/** `choice`: a code, or "" to follow the browser's own language where there is a translation for it. */
export async function useWords(choice, load = (c) => fetch(`/tv/lang/${c}.json`).then((r) => (r.ok ? r.json() : {}))) {
  const wanted = choice || (globalThis.navigator?.languages || []).map((l) => l.split("-")[0]).find((l) => TONGUES.some(([c]) => c === l)) || "en";
  const next = TONGUES.some(([c]) => c === wanted) ? wanted : "en";
  if (next !== code || (next !== "en" && !Object.keys(table).length)) {
    let words = {};
    if (next !== "en") try { words = await load(next); } catch { return code; } // out of reach: the language in use stays
    table = words; code = next; names.clear();
  }
  return code;
}

/** `text` in the app's language, with {0}, {1} and so on replaced by what follows. */
export function tr(text, ...put) {
  const said = table[text] || text;
  return put.length ? said.replace(/\{(\d)\}/g, (whole, i) => (put[i] === undefined ? whole : String(put[i]))) : said;
}

// Languages and countries need no table: the browser knows their names in every language it speaks.
const names = new Map();
function namer(type, locale) {
  const key = `${type} ${locale}`;
  if (!names.has(key)) { let n = null; try { n = new Intl.DisplayNames([locale], { type }); } catch { /* an old browser: English it is */ } names.set(key, n); }
  return names.get(key);
}

const ISO = "as bn bho brx doi gu hi kn kok ks mai ml mni mr ne or pa sa sat sd ta te ur ar am az be bg bs ca cs da de el en es et fa fi fil fr ga he hr hu hy id is it ja ka kk km ko ku ky lo lt lv mk mn ms mt my nl no pl ps pt ro ru si sk sl so sq sr sv sw tg th tk tr uk uz vi zh".split(" ");
let codes = null;
/** "Malayalam", as the list names it, in the app's language. */
export function languageName(name) {
  if (code === "en") return name;
  if (table[name]) return table[name];
  if (!codes) { codes = new Map([["Odia", "or"], ["Punjabi", "pa"]]); const english = namer("language", "en"); if (english) for (const c of ISO) codes.set(english.of(c), c); }
  const iso = codes.get(name), here = namer("language", code);
  return (iso && here && here.of(iso)) || name;
}

/** An ISO country code as a name in the app's language. */
export function countryName(iso) {
  if (!iso) return tr("Other");
  try { return namer("region", code)?.of(iso) || iso; } catch { return iso; }
}

/** The words that are written in the page itself: said again in the language in use. */
export function dressPage(...roots) {
  for (const root of roots) {
    for (const el of [root, ...root.querySelectorAll("[aria-label]")]) if (el.hasAttribute("aria-label")) {
      el._label ??= el.getAttribute("aria-label"); el.setAttribute("aria-label", tr(el._label));
    }
    const walk = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    for (let n = walk.nextNode(); n; n = walk.nextNode()) if (n.nodeValue.trim()) { n._words ??= n.nodeValue.trim(); n.nodeValue = tr(n._words); }
  }
}
