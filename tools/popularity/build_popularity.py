#!/usr/bin/env python3
"""
Builds data/popularity.json: how many people looked up each catalog game on English Wikipedia
over the last 30 days. Runs weekly in GitHub Actions (.github/workflows/popularity.yml), so the
app downloads one small file instead of making hundreds of requests on the device.

Catalog titles come from the same places the app's catalog does:
  - OpenVGDB (the bundled app/src/main/assets/openvgdb.zip): retro consoles
  - libretro-thumbnails box-art lists: PS2, Dreamcast, 3DS, Wii U, Vita
  - titledb (US.en.json): Switch

Standard library only. Usage:
  build_popularity.py --out data/popularity.json [--limit N]
"""
import argparse
import datetime
import io
import json
import os
import re
import sqlite3
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
OPENVGDB_ZIP = os.path.join(REPO_ROOT, "app", "src", "main", "assets", "openvgdb.zip")

# Which OpenVGDB systems and libretro box-art lists the app catalogs. Written from the app's own
# code by CatalogSourcesManifestTest (which fails if this copy goes stale), so the two never drift.
MANIFEST = os.path.join(os.path.dirname(os.path.abspath(__file__)), "catalog_sources.json")


def catalog_sources():
    with open(MANIFEST, encoding="utf-8") as f:
        return json.load(f)

TITLEDB_URL = "https://raw.githubusercontent.com/blawar/titledb/master/US.en.json"
WIKI_API = "https://en.wikipedia.org/w/api.php"
USER_AGENT = "RetroCrate-popularity/1.0 (weekly batch job for a personal game catalog app)"

ENGLISH_REGION_WORDS = ("usa", "world", "europe", "australia", "canada", "uk", "united kingdom", "united states")
JUNK_TAG = re.compile(r"\((demo|beta|proto|prototype|sample|debug|test)", re.I)
BATCH = 50          # the API's limit on titles per request


def log(*args):
    print(*args, file=sys.stderr, flush=True)


def is_english(region):
    if not region:
        return True
    r = region.lower()
    return any(w in r for w in ENGLISH_REGION_WORDS)


def dedupe_key(title):
    """Only to avoid asking twice about the same game listed on several platforms."""
    return re.sub(r"[^a-z0-9]+", " ", title.lower().replace("&", " and ")).strip()


def http_get(url, headers=None, timeout=60):
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, **(headers or {})})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


# ---- catalog titles -------------------------------------------------------------------------

def openvgdb_titles():
    systems = catalog_sources()["openvgdbSystems"]
    with zipfile.ZipFile(OPENVGDB_ZIP) as z:
        name = next(n for n in z.namelist() if n.endswith(".sqlite") and "__MACOSX" not in n)
        with tempfile.TemporaryDirectory() as tmp:
            path = z.extract(name, tmp)
            db = sqlite3.connect(path)
            rows = db.execute(
                f"""SELECT DISTINCT R.releaseTitleName, REG.regionName FROM RELEASES R
                    JOIN ROMs M ON R.romID = M.romID JOIN SYSTEMS S ON M.systemID = S.systemID
                    LEFT JOIN REGIONS REG ON R.regionLocalizedID = REG.regionID
                    WHERE S.systemShortName IN ({','.join('?' * len(systems))})
                      AND R.releaseCoverFront IS NOT NULL""",
                systems,
            ).fetchall()
            db.close()
    return [t for t, region in rows if t and is_english(region)]


def libretro_title(base):
    title = re.sub(r"(\s*\([^)]*\))+$", "", base).strip()
    return title


def libretro_titles():
    token = os.environ.get("GITHUB_TOKEN")
    headers = {"Accept": "application/vnd.github+json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    titles = []
    for repo in catalog_sources()["libretroRepos"]:
        try:
            root = json.loads(http_get(f"https://api.github.com/repos/libretro-thumbnails/{repo}/git/trees/master", headers))
            sha = next(t["sha"] for t in root["tree"] if t["path"] == "Named_Boxarts")
            tree = json.loads(http_get(f"https://api.github.com/repos/libretro-thumbnails/{repo}/git/trees/{sha}", headers))
        except Exception as e:  # one platform failing shouldn't sink the whole job
            log(f"libretro {repo}: {e}")
            continue
        count = 0
        for entry in tree.get("tree", []):
            path = entry["path"]
            if not path.lower().endswith(".png") or JUNK_TAG.search(path):
                continue
            base = path[:-4]
            regions = re.findall(r"\(([^)]*)\)", base)
            if regions and not any(is_english(r) for r in regions):
                continue
            title = libretro_title(base)
            if title:
                titles.append(title)
                count += 1
        log(f"libretro {repo}: {count} titles")
    return titles


def switch_titles():
    data = json.loads(http_get(TITLEDB_URL, timeout=300))
    titles = []
    for entry in data.values():
        name = (entry.get("name") or "").strip()
        tid = entry.get("id") or ""
        # Base games only: titledb marks demos, and updates/DLC have IDs not ending in 000. No other
        # guessing — every game is looked up, and Wikipedia decides which ones matter.
        if not name or entry.get("isDemo") or not tid.endswith("000"):
            continue
        titles.append(name)
    log(f"titledb: {len(titles)} titles")
    return titles


# ---- Wikipedia ------------------------------------------------------------------------------

def is_single_game(description):
    d = (description or "").lower()
    if "video game" not in d:
        return False
    return not any(w in d for w in ("series", "franchise", "list of", "character", "company",
                                    "developer", "publisher", "console"))


def year_in(description):
    m = re.search(r"\b(19[5-9]\d|20\d\d)\b", description or "")
    return int(m.group(1)) if m else None


def parse(body, requested):
    """Returns ({title: stat or None}, [titles that hit an article about something else])."""
    query = body.get("query") or {}
    normalized = {n["from"]: n["to"] for n in query.get("normalized", [])}
    redirects = {n["from"]: n["to"] for n in query.get("redirects", [])}
    pages = {p.get("title"): p for p in query.get("pages", [])}
    stats, not_a_game = {}, []
    for title in requested:
        resolved = normalized.get(title, title)
        resolved = redirects.get(resolved, resolved)
        page = pages.get(resolved)
        if not page or page.get("missing") or page.get("invalid"):
            stats[title] = None
            continue
        description = page.get("description") or ""
        if not is_single_game(description):
            stats[title] = None
            not_a_game.append(title)
            continue
        views = sum(v or 0 for v in (page.get("pageviews") or {}).values())
        stats[title] = {"views": views, "article": resolved, "year": year_in(description)}
    return stats, not_a_game


def query(titles):
    params = urllib.parse.urlencode({
        "action": "query", "format": "json", "formatversion": "2", "redirects": "1",
        "prop": "pageviews|description", "pvipdays": "30", "maxlag": "5",
        "titles": "|".join(titles),
    })
    for attempt in range(6):
        try:
            body = json.loads(http_get(f"{WIKI_API}?{params}"))
            if body.get("error", {}).get("code") == "maxlag":
                time.sleep(5)
                continue
            return parse(body, titles)
        except urllib.error.HTTPError as e:
            wait = int(e.headers.get("Retry-After") or 0) or 5 * (attempt + 1)
            log(f"HTTP {e.code}; waiting {wait}s")
            time.sleep(wait)
        except Exception as e:
            log(f"request failed: {e}")
            time.sleep(5 * (attempt + 1))
    raise RuntimeError("Wikipedia unreachable")


def lookup(titles):
    """One request at a time, as Wikimedia asks of API clients. Time doesn't matter here."""
    stats, not_a_game = {}, []
    batches = [titles[i:i + BATCH] for i in range(0, len(titles), BATCH)]
    for i, batch in enumerate(batches, 1):
        found, other = query(batch)
        stats.update({t: s for t, s in found.items() if s})
        not_a_game += other
        if i % 50 == 0:
            log(f"  {i}/{len(batches)} batches, {len(stats)} games so far")
    # "Cool World" is the film; "Cool World (video game)" redirects to the game.
    retries = {f"{t} (video game)": t for t in not_a_game}
    alts = list(retries)
    for i in range(0, len(alts), BATCH):
        found, _ = query(alts[i:i + BATCH])
        for alt, stat in found.items():
            if stat:
                stats[retries[alt]] = stat
    return stats


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--limit", type=int, default=0, help="only look up the first N titles (testing)")
    args = ap.parse_args()

    started = time.time()
    all_titles = openvgdb_titles() + libretro_titles() + switch_titles()
    unique = {}
    for t in all_titles:
        unique.setdefault(dedupe_key(t), t)
    titles = sorted(unique.values())
    if args.limit:
        titles = titles[: args.limit]
    log(f"{len(titles)} unique titles to look up")

    stats = lookup(titles)
    # Every game found is kept: the app ranks them, and "has an article about a video game" is
    # itself a useful, ever-current signal.
    kept = {t: s for t, s in stats.items() if s["views"] > 0}
    out = {
        "generatedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "days": 30,
        "stats": dict(sorted(kept.items(), key=lambda kv: -kv[1]["views"])),
    }
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    log(f"{len(stats)} games found, {len(kept)} kept, in {int(time.time() - started)}s")


if __name__ == "__main__":
    main()
