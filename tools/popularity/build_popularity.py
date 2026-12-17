#!/usr/bin/env python3
"""
Builds data/popularity.json: how many people looked up each catalog game on English Wikipedia
over the last week. Runs weekly in GitHub Actions (.github/workflows/popularity.yml), so the
app downloads one small file instead of making hundreds of requests on the device.

Catalog titles come from the same places the app's catalog does:
  - OpenVGDB (the bundled app/src/main/assets/openvgdb.zip): retro consoles
  - libretro-thumbnails box-art lists: PS2, Dreamcast, 3DS, Wii U, Vita
  - titledb (US.en.json): Switch and Switch 2
  - consoles.json (tools/consoles): PS3, Xbox 360, Switch 2, from Wikipedia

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
# Wikimedia's daily page-view files: every page's views for a day, one file per day, no rate limit.
# The per-article API allows anonymous callers 10 requests a minute (2026), far too few for
# thousands of games; a week of these files covers every game in a few minutes.
DUMPS = "https://dumps.wikimedia.org/other/pageview_complete"
VIEW_DAYS = 7       # a week: fresh enough for "trending", the same days every game is counted over
DUMP_WORKERS = 3    # files read at once; the dumps server asks for no more than a few connections
WIKI = "en.wikipedia"
USER_AGENT = "RetroCrate-popularity/1.0 (weekly batch job for a personal game catalog app)"

ENGLISH_REGION_WORDS = ("usa", "world", "europe", "australia", "canada", "uk", "united kingdom", "united states")
JUNK_TAG = re.compile(r"\((demo|beta|proto|prototype|sample|debug|test)", re.I)
BATCH = 50          # the API's limit on titles per request
PAUSE = 0.5         # between lookups: Wikimedia asks bots to go one request at a time, unhurried


def log(*args):
    print(*args, file=sys.stderr, flush=True)


def is_english(region):
    if not region:
        return True
    r = region.lower()
    return any(w in r for w in ENGLISH_REGION_WORDS)


COMMA_ARTICLE = re.compile(r"^(.*?),\s*(The|A|An)(\s+-\s+.*)?$")
TRADEMARKS = re.compile(r"[\u2122\u00ae\u00a9]")
INVALID_IN_TITLE = re.compile(r"[|#<>\[\]{}_]")
# Errors that mean "slow down and ask again". Any other error is about the request itself.
TRANSIENT = ("maxlag", "ratelimited", "readonly", "internal_api_error")


def wiki_title(title):
    """A catalog name as Wikipedia writes it: "Legend of Zelda, The - Ocarina of Time" and
    "The Legend of Zelda™ - Ocarina of Time" are both "The Legend of Zelda: Ocarina of Time"."""
    t = TRADEMARKS.sub("", title).strip()
    m = COMMA_ARTICLE.match(t)
    if m:
        t = f"{m.group(2)} {m.group(1)}{m.group(3) or ''}"
    t = re.sub(r"\s+-\s+", ": ", t)
    # Characters no Wikipedia title can hold; "|" would even split one title into two in a request.
    t = INVALID_IN_TITLE.sub(" ", t)
    return re.sub(r"\s+", " ", t).strip()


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


def console_titles():
    """Games of the consoles catalogued from Wikipedia (tools/consoles), from the published file."""
    repo = os.environ.get("GITHUB_REPOSITORY")
    if not repo:
        return []
    try:
        doc = json.loads(http_get(f"https://raw.githubusercontent.com/{repo}/data/consoles.json", timeout=120))
    except Exception as e:  # not published yet, or unreachable: the other sources still count
        log(f"consoles.json: {e}")
        return []
    titles = [(g["title"], g.get("year"), g.get("article"))
              for games in doc.get("consoles", {}).values() for g in games if g.get("title")]
    log(f"consoles.json: {len(titles)} titles")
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
        date = entry.get("releaseDate")
        titles.append((name, int(str(date)[:4]) if date and str(date)[:4].isdigit() else None, None))
    log(f"titledb: {len(titles)} titles")
    return titles


# ---- Wikipedia ------------------------------------------------------------------------------

NOT_A_VIDEO_GAME = ("series", "franchise", "list of", "character", "company", "developer", "publisher",
                    "console", "board game", "card game", "tabletop", "game show", "film", "novel")


def is_single_game(description):
    """'1998 video game', and also '2017 action-adventure game', but not a series or a board game."""
    d = (description or "").lower()
    if "video game" not in d and not re.search(r"\b(19[5-9]\d|20\d\d)\b.*\bgame\b", d):
        return False
    return not any(w in d for w in NOT_A_VIDEO_GAME)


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
        stats[title] = {"article": resolved, "year": year_in(description)}
    return stats, not_a_game


def query(titles):
    params = urllib.parse.urlencode({
        "action": "query", "format": "json", "formatversion": "2", "redirects": "1",
        "prop": "description", "maxlag": "5",
        "titles": "|".join(titles),
    })
    for attempt in range(10):
        try:
            body = json.loads(http_get(f"{WIKI_API}?{params}"))
            # Any error (maxlag, ratelimited, ...) or an answer without results means "ask again
            # later", never "these games have no article": reading it that way once dropped most of
            # the catalog without a word.
            code = (body.get("error") or {}).get("code")
            if code and not any(code.startswith(t) for t in TRANSIENT):
                # Something in the request itself (a title Wikipedia can't read): halve the batch until
                # the one title it can't take is alone, and count only that one as not found.
                log(f"Wikipedia said {code} for a batch of {len(titles)}")
                if len(titles) == 1:
                    return {titles[0]: None}, []
                half = len(titles) // 2
                a, a_other = query(titles[:half])
                b, b_other = query(titles[half:])
                return {**a, **b}, a_other + b_other
            if code or "query" not in body:
                code = code or "no results"
                wait = 5 * (attempt + 1)
                log(f"Wikipedia said {code}; waiting {wait}s")
                time.sleep(wait)
                continue
            time.sleep(PAUSE)
            return parse(body, titles)
        except urllib.error.HTTPError as e:
            wait = int(e.headers.get("Retry-After") or 0) or 5 * (attempt + 1)
            log(f"HTTP {e.code}; waiting {wait}s")
            time.sleep(wait)
        except Exception as e:
            log(f"request failed: {e}")
            time.sleep(5 * (attempt + 1))
    raise RuntimeError("Wikipedia unreachable")


def dump_url(day):
    return f"{DUMPS}/{day:%Y}/{day:%Y-%m}/pageviews-{day:%Y%m%d}-user.bz2"


def recent_days(today=None, exists=None, n=VIEW_DAYS):
    """The last [n] days whose file is out (a day's file appears a few hours after it ends)."""
    exists = exists or url_exists
    day = (today or datetime.datetime.now(datetime.timezone.utc).date()) - datetime.timedelta(days=1)
    days = []
    for _ in range(n + 7):
        if len(days) == n:
            break
        if exists(dump_url(day)):
            days.append(day)
        day -= datetime.timedelta(days=1)
    return days


def url_exists(url):
    req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": USER_AGENT})
    try:
        with urllib.request.urlopen(req, timeout=60):
            return True
    except urllib.error.HTTPError:
        return False


def bz2_lines(chunks):
    """Text lines of a bzip2 file arriving in [chunks]. Handles files made of several bzip2
    streams back to back, as Wikimedia's are."""
    import bz2
    decompressor = bz2.BZ2Decompressor()
    tail = b""
    for chunk in chunks:
        while chunk:
            data = decompressor.decompress(chunk)
            tail += data
            *lines, tail = tail.split(b"\n")
            for line in lines:
                yield line.decode("utf-8", "replace")
            if decompressor.eof:
                chunk = decompressor.unused_data
                decompressor = bz2.BZ2Decompressor()
            else:
                chunk = b""
    if tail:
        yield tail.decode("utf-8", "replace")


def day_views(lines, wanted):
    """Each wanted article's views in one day's file. A line is "wiki title page_id access views
    hourly"; an article has one line per access type (desktop, mobile web, app), summed here. The
    file is sorted by wiki, so reading stops once English Wikipedia's lines are behind it."""
    prefix = WIKI + " "
    views = {}
    seen = False
    for line in lines:
        if not line.startswith(prefix):
            if seen:
                break
            continue
        seen = True
        parts = line.split(" ", 5)
        if len(parts) >= 5 and parts[1] in wanted:
            try:
                views[parts[1]] = views.get(parts[1], 0) + int(parts[4])
            except ValueError:
                pass
    return views


def read_day(day, wanted):
    """One day's views for the wanted articles, streamed: nothing is written to disk."""
    url = dump_url(day)
    for attempt in range(3):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(req, timeout=120) as resp:
                chunks = iter(lambda: resp.read(1 << 20), b"")
                views = day_views(bz2_lines(chunks), wanted)
            log(f"  {day}: {len(views)} articles viewed")
            return views
        except Exception as e:  # a dropped connection: read the day again
            log(f"  {day}: {e}; retrying")
            time.sleep(30 * (attempt + 1))
    return None


def add_views(stats, days=None, read=read_day):
    """Fills in each game's views over the last week's days, read in parallel processes (the
    decompression is the work). Fails rather than publish when most days couldn't be read."""
    from concurrent.futures import ProcessPoolExecutor
    days = days if days is not None else recent_days()
    wanted = frozenset(s["article"].replace(" ", "_") for s in stats.values())
    if read is read_day:
        with ProcessPoolExecutor(DUMP_WORKERS) as pool:
            results = list(pool.map(read, days, [wanted] * len(days)))
    else:  # tests
        results = [read(day, wanted) for day in days]
    per_day = [v for v in results if v is not None]
    if len(per_day) < (len(days) + 1) // 2 or not per_day:
        raise RuntimeError(f"only {len(per_day)} of {len(days)} days of page views could be read")
    total = {}
    for views in per_day:
        for article, n in views.items():
            total[article] = total.get(article, 0) + n
    # Days that couldn't be read are made up from the rest, so every game is counted over a week.
    scale = len(days) / len(per_day)
    for s in stats.values():
        s["views"] = round(total.get(s["article"].replace(" ", "_"), 0) * scale)
    log(f"page views from {len(per_day)} of {len(days)} days for {len(wanted)} articles")
    return stats, len(days)


def lookup(titles):
    """Resolves titles to video-game articles, one request at a time as Wikimedia asks. Each title
    is asked in Wikipedia's own form (wiki_title); the result is keyed by the catalog's name."""
    asked = {}
    for t in titles:
        asked.setdefault(wiki_title(t), []).append(t)
    names = list(asked)
    stats, not_a_game = {}, []
    batches = [names[i:i + BATCH] for i in range(0, len(names), BATCH)]
    for i, batch in enumerate(batches, 1):
        found, other = query(batch)
        for name, stat in found.items():
            if stat:
                for t in asked[name]:
                    stats[t] = stat
        not_a_game += [t for name in other for t in asked[name]]
        if i % 50 == 0:
            log(f"  {i}/{len(batches)} batches, {len(stats)} games so far")
    # "Cool World" is the film; "Cool World (video game)" redirects to the game.
    retries = {f"{wiki_title(t)} (video game)": t for t in not_a_game}
    alts = list(retries)
    for i in range(0, len(alts), BATCH):
        found, _ = query(alts[i:i + BATCH])
        for alt, stat in found.items():
            if stat:
                stats[retries[alt]] = stat
    return stats


def remake_stats(dated, stats):
    """Remakes and reboots share their original's name ("The Legend of Zelda: Ocarina of Time",
    1998 and 2026), so the name alone finds the original's article. For a catalog game released
    years after the article it found, Wikipedia's own name for the newer game ("... (2026 video
    game)") is looked up, or the exact article when the catalog source knows it. A hit is stored
    as "Title (2026)", which the app checks before the plain title."""
    wanted = {}
    for title, year, article in dated:
        if not year:
            continue
        base = stats.get(title)
        if article and (not base or base["article"] != article):
            wanted.setdefault(article, (title, year))
        elif base and base.get("year") and year - base["year"] > 1:
            wanted.setdefault(f"{wiki_title(title)} ({year} video game)", (title, year))
    names = list(wanted)
    found_count = 0
    for i in range(0, len(names), BATCH):
        found, _ = query(names[i:i + BATCH])
        for name, stat in found.items():
            title, year = wanted[name]
            base = stats.get(title)
            if stat and (not base or base["article"] != stat["article"]):
                stats[f"{title} ({year})"] = stat
                found_count += 1
    log(f"remakes: {found_count} of {len(names)} found")
    return stats


def previous_count(path):
    try:
        with open(path, encoding="utf-8") as f:
            return len(json.load(f).get("stats") or {})
    except (OSError, ValueError, TypeError):
        return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--limit", type=int, default=0, help="only look up the first N titles (testing)")
    ap.add_argument("--previous", help="the currently published file; fail rather than publish one far thinner")
    args = ap.parse_args()

    started = time.time()
    dated = switch_titles() + console_titles()  # (title, year, article or None)
    all_titles = openvgdb_titles() + libretro_titles() + [t for t, _, _ in dated]
    unique = {}
    for t in all_titles:
        unique.setdefault(dedupe_key(t), t)
    titles = sorted(unique.values())
    if args.limit:
        titles = titles[: args.limit]
    log(f"{len(titles)} unique titles to look up")

    stats, days = add_views(remake_stats(dated, lookup(titles)))
    # Every game found is kept, views or not: the app ranks them, "has an article about a video
    # game" is itself a useful signal, and the article links a game's regional names (Bully and
    # Canis Canem Edit) whatever its views were this month, or if its views couldn't be read.
    kept = stats
    out = {
        "generatedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "days": days,
        "stats": dict(sorted(kept.items(), key=lambda kv: -kv[1]["views"])),
    }
    previous = previous_count(args.previous)
    if previous and not args.limit and len(kept) < previous / 2:
        log(f"Only {len(kept)} games kept against {previous} last time; keeping the published file.")
        sys.exit(1)
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    log(f"{len(stats)} games found, {len(kept)} kept, in {int(time.time() - started)}s")


if __name__ == "__main__":
    main()
