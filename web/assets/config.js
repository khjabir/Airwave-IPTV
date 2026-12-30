// The one place that names the GitHub project. A fork only has to change this line.
export const REPO = "khjabir/Airwave-IPTV";

export const REPO_URL = `https://github.com/${REPO}`;
// Written every night by stream-check.yml once that job is switched on (see the README); the web app works without it.
export const HEALTH_URL = `https://raw.githubusercontent.com/${REPO}/stream-health/health.json`;
export const RELEASES_URL = `${REPO_URL}/releases`;
export const LATEST_RELEASE_API = `https://api.github.com/repos/${REPO}/releases/latest`;

// Optional: the address of your own programme guide, in XMLTV (plain or .gz). It is asked before the
// public guides, for every channel, matching them by id and then by name. A web page can only read
// it from a host that allows that (GitHub's raw files do). The Android app has the same setting in
// app/src/main/res/values/strings.xml.
export const GUIDE_URL = "";
