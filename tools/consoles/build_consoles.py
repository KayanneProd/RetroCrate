#!/usr/bin/env python3
"""
Builds data/consoles.json: the game catalog for consoles that no ROM-naming project lists well
(libretro has 67 PS3 and 12 Xbox 360 box arts; titledb only knows ~70 Switch 2 games). Runs weekly
in GitHub Actions (.github/workflows/consoles.yml).

Which games: every item Wikidata says runs on the console (P400) that is a video game and has an
English Wikipedia article. From Wikidata: release date, publisher, genre. From Wikipedia: the box
art (an article's lead image) and the first paragraph as a description.

Which consoles: the app's own list (tools/popularity/catalog_sources.json, "wikipediaConsoles",
written by the app's tests), found on Wikidata by their English Wikipedia article, so the console
names are all this needs.

Standard library only. Usage:
  build_consoles.py --out data/consoles.json [--previous data/consoles.json]
"""
import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
MANIFEST = os.path.join(HERE, "..", "popularity", "catalog_sources.json")
SPARQL = "https://query.wikidata.org/sparql"
WIKI_API = "https://en.wikipedia.org/w/api.php"
USER_AGENT = "RetroCrate-consoles/1.0 (weekly batch job for a personal game catalog app)"
BATCH = 300
ART_PX = 480
DESCRIPTION_CHARS = 700

CONSOLES_QUERY = """
SELECT ?article ?console WHERE {
  VALUES ?article { %s }
  ?article schema:about ?console ; schema:isPartOf <https://en.wikipedia.org/> .
}
"""

# Games on a console that have an English Wikipedia article.
GAMES_QUERY = """
SELECT ?g ?article WHERE {
  ?g wdt:P400 wd:%s .
  ?article schema:about ?g ; schema:isPartOf <https://en.wikipedia.org/> .
}
"""

# Details of a batch of those: is it a video game (not DLC, a soundtrack or a console bundle),
# its earliest release date, publishers and genres.
DETAILS_QUERY = """
SELECT ?g ?isGame ?date ?precision ?publisher ?genre WHERE {
  VALUES ?g { %s }
  BIND(EXISTS { ?g wdt:P31/wdt:P279* wd:Q7889 } AS ?isGame)
  OPTIONAL { ?g p:P577/psv:P577 [ wikibase:timeValue ?date ; wikibase:timePrecision ?precision ] }
  OPTIONAL { ?g wdt:P123 ?p . ?p rdfs:label ?publisher FILTER(LANG(?publisher) IN ("en", "mul")) }
  OPTIONAL { ?g wdt:P136 ?q . ?q rdfs:label ?genre FILTER(LANG(?genre) = "en") }
}
"""


def log(*args):
    print(*args, file=sys.stderr, flush=True)


def qid(uri):
    return uri.rsplit("/", 1)[-1] if uri else ""


def article_title(url):
    return urllib.parse.unquote(url.rsplit("/wiki/", 1)[-1]).replace("_", " ") if url else ""


def without_disambiguation(title):
    """"Doom (2016 video game)" -> "Doom"."""
    if title.endswith(")") and " (" in title:
        return title[: title.rindex(" (")]
    return title


def genre_name(label):
    """"role-playing video game" -> "Role-playing"; "action game" -> "Action"."""
    name = label.strip()
    for suffix in (" video game", " game"):
        if name.lower().endswith(suffix) and len(name) > len(suffix):
            name = name[: -len(suffix)]
            break
    return name[:1].upper() + name[1:]


def get(url, data=None, accept="application/json", attempts=6):
    for attempt in range(attempts):
        req = urllib.request.Request(url, data=data, headers={"User-Agent": USER_AGENT, "Accept": accept})
        if data is not None:
            req.add_header("Content-Type", "application/x-www-form-urlencoded")
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                return json.loads(r.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            wait = int(e.headers.get("Retry-After") or 0) or 15 * (attempt + 1)
            log(f"HTTP {e.code}; retrying in {wait}s")
            time.sleep(wait)
        except (urllib.error.URLError, TimeoutError, ValueError) as e:
            # ValueError: cut-off JSON, which the query service sends when it times out mid-answer.
            wait = 15 * (attempt + 1)
            log(f"request failed ({e}); retrying in {wait}s")
            time.sleep(wait)
    raise RuntimeError(f"kept failing: {url[:120]}")


def sparql(query):
    data = get(SPARQL, urllib.parse.urlencode({"query": query}).encode(), "application/sparql-results+json")
    names = data["head"]["vars"]
    return [{n: b.get(n, {}).get("value", "") for n in names} for b in data["results"]["bindings"]]


def find_consoles(names):
    values = " ".join("<https://en.wikipedia.org/wiki/%s>" % urllib.parse.quote(n.replace(" ", "_")) for n in names)
    found = {article_title(r["article"]): qid(r["console"]) for r in sparql(CONSOLES_QUERY % values)}
    missing = [n for n in names if n not in found]
    if missing:
        raise RuntimeError(f"no Wikipedia article for console(s): {missing}")
    return found


def date_of(value, precision):
    """Wikidata time -> (year, YYYYMMDD or None)."""
    year = int(value[:4]) if value[:4].isdigit() else None
    if year is None:
        return None, None
    if precision and int(precision) >= 11:  # day precision
        return year, int(value[:10].replace("-", ""))
    return year, None


def details(ids):
    out = {}
    ids = sorted(ids)
    for i in range(0, len(ids), BATCH):
        batch = ids[i:i + BATCH]
        rows = sparql(DETAILS_QUERY % " ".join("wd:" + q for q in batch))
        got = {qid(r["g"]) for r in rows}
        if set(batch) - got:
            raise RuntimeError(f"{len(set(batch) - got)} games missing from a details answer")
        for r in rows:
            d = out.setdefault(qid(r["g"]), {"game": False, "year": None, "date": None, "publishers": set(), "genres": set()})
            d["game"] = d["game"] or r["isGame"] == "true"
            if r["date"]:
                year, date = date_of(r["date"], r["precision"])
                if year and (d["year"] is None or year < d["year"] or (year == d["year"] and date and (d["date"] is None or date < d["date"]))):
                    d["year"], d["date"] = year, date
            if r["publisher"]:
                d["publishers"].add(r["publisher"])
            if r["genre"]:
                d["genres"].add(genre_name(r["genre"]))
    return out


def wiki_pages(titles, prop_params, per_request):
    """Runs a Wikipedia query over article titles, following redirects; returns {asked title: page}."""
    out = {}
    titles = sorted(set(titles))
    for i in range(0, len(titles), per_request):
        batch = titles[i:i + per_request]
        params = {"action": "query", "format": "json", "formatversion": "2", "redirects": "1",
                  "titles": "|".join(batch), **prop_params}
        data = get(WIKI_API + "?" + urllib.parse.urlencode(params))
        q = data.get("query", {})
        alias = {t: t for t in batch}
        for step in q.get("normalized", []) + q.get("redirects", []):
            for asked, now in list(alias.items()):
                if now == step["from"]:
                    alias[asked] = step["to"]
        pages = {p["title"]: p for p in q.get("pages", [])}
        for asked, now in alias.items():
            if now in pages:
                out[asked] = pages[now]
        time.sleep(0.2)
    return out


def art_and_descriptions(titles):
    art = wiki_pages(titles, {"prop": "pageimages", "piprop": "thumbnail", "pithumbsize": str(ART_PX),
                              "pilicense": "any"}, 50)
    text = wiki_pages(titles, {"prop": "extracts", "exintro": "1", "explaintext": "1", "exlimit": "20"}, 20)
    out = {}
    for t in titles:
        thumb = art.get(t, {}).get("thumbnail", {}).get("source")
        extract = (text.get(t, {}).get("extract") or "").strip()
        if len(extract) > DESCRIPTION_CHARS:
            cut = extract[:DESCRIPTION_CHARS]
            extract = cut[: cut.rfind(". ") + 1] if ". " in cut else cut
        out[t] = (thumb, extract)
    return out


def build_console(console_qid):
    rows = sparql(GAMES_QUERY % console_qid)
    articles = {}
    for r in rows:
        articles.setdefault(qid(r["g"]), article_title(r["article"]))
    info = details(articles.keys())
    games = {g: a for g, a in articles.items() if info.get(g, {}).get("game")}
    media = art_and_descriptions(games.values())
    out = []
    for g, article in games.items():
        d = info[g]
        art, description = media.get(article, (None, ""))
        if not art:
            continue  # a shelf of blank boxes helps nobody; most games have their cover
        entry = {"title": without_disambiguation(article), "article": article, "art": art}
        if d["year"]:
            entry["year"] = d["year"]
        if d["date"]:
            entry["date"] = d["date"]
        if d["publishers"]:
            entry["publisher"] = sorted(d["publishers"])[0]
        if d["genres"]:
            entry["genres"] = sorted(d["genres"])[:3]
        if description:
            entry["description"] = description
        out.append(entry)
    return sorted(out, key=lambda e: e["title"].lower())


def count(doc):
    return sum(len(v) for v in doc.get("consoles", {}).values())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--previous", help="the currently published file; fail rather than publish one far thinner")
    args = ap.parse_args()

    with open(MANIFEST, encoding="utf-8") as f:
        names = json.load(f)["wikipediaConsoles"]
    consoles = find_consoles(names)
    doc = {"generated": time.strftime("%Y-%m-%d", time.gmtime()), "consoles": {}}
    for name in names:
        games = build_console(consoles[name])
        log(f"{name}: {len(games)} games")
        doc["consoles"][name] = games

    if args.previous and os.path.exists(args.previous):
        try:
            with open(args.previous, encoding="utf-8") as f:
                before = json.load(f)
        except ValueError:
            before = {}
        for name, games in before.get("consoles", {}).items():
            if name in doc["consoles"] and len(doc["consoles"][name]) < len(games) / 2:
                log(f"{name}: only {len(doc['consoles'][name])} games against {len(games)} last time; not publishing.")
                sys.exit(1)
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, separators=(",", ":"))


if __name__ == "__main__":
    main()
