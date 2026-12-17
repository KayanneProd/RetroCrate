#!/usr/bin/env python3
"""
Builds data/series.json: which game series each video game belongs to, from Wikidata. Runs weekly
in GitHub Actions (.github/workflows/series.yml); the app downloads the file and makes its
collections from it, so a collection is a real series ("Mario Kart", "Pokémon"), never a shared
title word ("Maker").

A game counts toward a series when Wikidata says it is part of that series (P179) or media
franchise (P8345), directly or through a parent series ("Super Mario Maker 2" -> "Super Mario"
-> "Mario"). Only series with their own English Wikipedia article are kept: that is what tells a
real series from a catalog grouping like "Pokémon Generation III core games".

Standard library only. Usage:
  build_series.py --out data/series.json [--previous data/series.json]
"""
import argparse
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

SPARQL = "https://query.wikidata.org/sparql"
USER_AGENT = "RetroCrate-series/1.0 (weekly batch job for a personal game catalog app)"

# Every (video game, series) pair. Two small queries instead of one with a UNION: each finishes in
# seconds, well inside the service's 60-second limit.
PAIRS_QUERIES = [
    "SELECT ?g ?s WHERE { ?g wdt:P31 wd:Q7889; wdt:P179 ?s }",   # part of the series
    "SELECT ?g ?s WHERE { ?g wdt:P31 wd:Q7889; wdt:P8345 ?s }",  # media franchise
]

# Names of a batch of games: English and language-neutral labels, English aliases, and the English
# Wikipedia article.
NAMES_QUERY = """
SELECT ?g ?label ?mul ?alias ?article WHERE {
  VALUES ?g { %s }
  OPTIONAL { ?g rdfs:label ?label FILTER(LANG(?label) = "en") }
  OPTIONAL { ?g rdfs:label ?mul FILTER(LANG(?mul) = "mul") }
  OPTIONAL { ?g skos:altLabel ?alias FILTER(LANG(?alias) = "en") }
  OPTIONAL { ?article schema:about ?g ; schema:isPartOf <https://en.wikipedia.org/> }
}
"""

# A batch of series: their names, English Wikipedia article and the series they are part of.
SERIES_QUERY = """
SELECT ?s ?label ?mul ?article ?parent WHERE {
  VALUES ?s { %s }
  OPTIONAL { ?s rdfs:label ?label FILTER(LANG(?label) = "en") }
  OPTIONAL { ?s rdfs:label ?mul FILTER(LANG(?mul) = "mul") }
  OPTIONAL { ?article schema:about ?s ; schema:isPartOf <https://en.wikipedia.org/> }
  OPTIONAL { { ?s wdt:P179 ?parent } UNION { ?s wdt:P8345 ?parent } }
}
"""
BATCH = 400


def log(*args):
    print(*args, file=sys.stderr, flush=True)


def qid(uri):
    return uri.rsplit("/", 1)[-1] if uri else ""


def article_title(url):
    """https://en.wikipedia.org/wiki/Mario_Kart_8 -> "Mario Kart 8"."""
    if not url:
        return ""
    return urllib.parse.unquote(url.rsplit("/wiki/", 1)[-1]).replace("_", " ")


def without_disambiguation(title):
    """"Doom (1993 video game)" -> "Doom"; "Mario (franchise)" -> "Mario"."""
    if title.endswith(")") and " (" in title:
        return title[: title.rindex(" (")]
    return title


def run(query, attempts=5):
    """Rows of a SPARQL query as dicts of plain strings.

    Asks for JSON on purpose: the service streams results, so a query that times out halfway can
    still answer 200 with the end missing. Cut-off JSON doesn't parse, and that is retried like
    any other failure instead of being read as a shorter answer.
    """
    body = urllib.parse.urlencode({"query": query}).encode()
    for attempt in range(attempts):
        req = urllib.request.Request(
            SPARQL, data=body,
            headers={"User-Agent": USER_AGENT, "Accept": "application/sparql-results+json",
                     "Content-Type": "application/x-www-form-urlencoded"},
        )
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                data = json.loads(r.read().decode("utf-8"))
            names = data["head"]["vars"]
            return [{n: b.get(n, {}).get("value", "") for n in names} for b in data["results"]["bindings"]]
        except (urllib.error.URLError, TimeoutError, ValueError, KeyError) as e:
            wait = 20 * (attempt + 1)
            log(f"query failed ({e}); retrying in {wait}s")
            time.sleep(wait)
    raise RuntimeError("Wikidata query kept failing")


def run_batched(template, ids, key):
    """Runs a VALUES query over ids in batches; every id must come back, or the answer is incomplete."""
    rows = []
    ids = sorted(ids)
    for i in range(0, len(ids), BATCH):
        batch = ids[i:i + BATCH]
        got = run(template % " ".join("wd:" + q for q in batch))
        missing = set(batch) - {qid(r[key]) for r in got}
        if missing:
            raise RuntimeError(f"{len(missing)} of {len(batch)} ids missing from a batch answer")
        rows += got
    return rows


def fetch():
    """Game rows (g, s, names) and series rows, the way build() takes them."""
    pairs = [r for q in PAIRS_QUERIES for r in run(q)]
    log(f"game/series pairs: {len(pairs)}")
    names = run_batched(NAMES_QUERY, {qid(r["g"]) for r in pairs}, "g")
    log(f"name rows: {len(names)}")
    by_game = {}
    for r in names:
        by_game.setdefault(qid(r["g"]), []).append(r)
    game_rows = [dict(n, s=p["s"]) for p in pairs for n in by_game.get(qid(p["g"]), [])]

    # Series, then the series they are part of, until there are no new ones.
    series_rows, fetched, todo = [], set(), {qid(r["s"]) for r in pairs}
    while todo:
        rows = run_batched(SERIES_QUERY, todo, "s")
        series_rows += rows
        fetched |= todo
        todo = {qid(r["parent"]) for r in rows if r["parent"]} - fetched
    log(f"series rows: {len(series_rows)}")
    return game_rows, series_rows


def build_series(rows):
    series = {}
    for r in rows:
        s = series.setdefault(qid(r["s"]), {"name": "", "label": "", "article": "", "parents": set()})
        s["label"] = s["label"] or r["label"] or r["mul"]
        s["article"] = s["article"] or article_title(r["article"])
        if r["parent"]:
            s["parents"].add(qid(r["parent"]))
    for s in series.values():
        # The Wikipedia article's title is the name people use: Wikidata labels the game series
        # "Pokémon video games", its article is "Pokémon (video game series)", so it reads "Pokémon"
        # like the franchise and the app shows one collection.
        s["name"] = common_name(s["article"]) or common_name(s["label"])
    return series


def common_name(title):
    """A series' name as people say it, out of Wikipedia's naming conventions for its articles:
    "Pokémon (video game series)", "List of Pokémon video games" and "Harry Potter video games"
    all name "Pokémon" / "Harry Potter"."""
    name = without_disambiguation(title or "").strip()
    if name.startswith("List of "):
        name = name[len("List of "):]
    for suffix in (" video games", " video game series", " video game"):
        if name.endswith(suffix) and len(name) > len(suffix):
            name = name[: -len(suffix)]
            break
    return name.strip()


def notable_ancestors(sid, series, seen=None):
    """The series and every series above it that has an English Wikipedia article."""
    seen = seen if seen is not None else set()
    if sid in seen or sid not in series:
        return set()
    seen.add(sid)
    out = {sid} if series[sid]["article"] and series[sid]["name"] else set()
    for parent in series[sid]["parents"]:
        out |= notable_ancestors(parent, series, seen)
    return out


def build_games(rows, series):
    games = {}
    for r in rows:
        g = games.setdefault(qid(r["g"]), {"names": set(), "series": set()})
        for name in (r["label"], r["mul"], r["alias"], without_disambiguation(article_title(r["article"]))):
            if name and name.strip():
                g["names"].add(name.strip())
        g["series"] |= notable_ancestors(qid(r["s"]), series)
    return {k: g for k, g in games.items() if g["series"] and g["names"]}


def build(game_rows, series_rows):
    series = build_series(series_rows)
    games = build_games(game_rows, series)
    used = sorted({s for g in games.values() for s in g["series"]})
    return {
        "generated": time.strftime("%Y-%m-%d", time.gmtime()),
        "series": {s: series[s]["name"] for s in used},
        "games": sorted([sorted(g["names"]), sorted(g["series"])] for g in games.values()),
    }


def previous_count(path):
    try:
        with open(path, encoding="utf-8") as f:
            return len(json.load(f).get("games", []))
    except (OSError, ValueError):
        return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--previous", help="the currently published file; fail rather than publish one far thinner")
    args = ap.parse_args()

    game_rows, series_rows = fetch()
    out = build(game_rows, series_rows)
    log(f"{len(out['games'])} games in {len(out['series'])} series")

    before = previous_count(args.previous) if args.previous else 0
    if before and len(out["games"]) < before / 2:
        log(f"Only {len(out['games'])} games against {before} last time; not publishing.")
        sys.exit(1)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))


if __name__ == "__main__":
    main()
