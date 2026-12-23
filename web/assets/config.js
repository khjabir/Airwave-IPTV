// The one place that names the GitHub project. A fork only has to change this line.
export const REPO = "khjabir/Airwave-IPTV";

export const REPO_URL = `https://github.com/${REPO}`;
// Written every night by .github/workflows/stream-check.yml; the web app works without it.
export const HEALTH_URL = `https://raw.githubusercontent.com/${REPO}/stream-health/health.json`;
export const RELEASES_URL = `${REPO_URL}/releases`;
export const LATEST_RELEASE_API = `https://api.github.com/repos/${REPO}/releases/latest`;
