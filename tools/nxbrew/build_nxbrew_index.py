#!/usr/bin/env python3
"""
Builds nxbrew.json: every game page NXBrew lists (its title, post id and address). Runs every few
hours in GitHub Actions (.github/workflows/nxbrew.yml). NXBrew's own search can take a minute to
answer, so the app looks a game up in this file instantly and only asks NXBrew for that one page.

The list comes from NXBrew's WordPress API, a page of 100 posts at a time. Standard library only.
Usage:
  build_nxbrew_index.py --out nxbrew.json [--previous old.json] [--pages N]
"""
import argparse
import datetime
import html
import json
import sys
import time
import urllib.error
import urllib.request

API = "https://nxbrew.net/wp-json/wp/v2/posts"
PER_PAGE = 100
USER_AGENT = "RetroCrate-index/1.0 (game list for a personal catalog app)"
TRIES = 6
PAUSE = 1.0          # between pages: one request at a time, unhurried
MIN_SHARE = 0.8      # a list much shorter than the last one is an outage, not a real change


def log(*args):
    print(*args, file=sys.stderr, flush=True)


def fetch_page(page, opener=urllib.request.urlopen):
    """One page of posts and the total page count. Retries anything but a clear "no such page"."""
    url = f"{API}?per_page={PER_PAGE}&page={page}&orderby=id&order=asc&_fields=id,link,title"
    for attempt in range(TRIES):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
            with opener(req, timeout=120) as resp:
                total = int(resp.headers.get("X-WP-TotalPages") or 0)
                return json.loads(resp.read().decode("utf-8")), total
        except urllib.error.HTTPError as e:
            if e.code == 400:  # past the last page
                return [], 0
            log(f"page {page}: HTTP {e.code}, try {attempt + 1}")
        except Exception as e:  # timeouts, resets, bad JSON
            log(f"page {page}: {e!r}, try {attempt + 1}")
        time.sleep(min(60, 5 * 2 ** attempt))
    raise RuntimeError(f"page {page} failed {TRIES} times")


def entry(post):
    """A post as the app reads it, or None when it has no usable title or address."""
    title = html.unescape((post.get("title") or {}).get("rendered") or "").strip()
    link = (post.get("link") or "").strip()
    pid = post.get("id")
    if not title or not link.startswith("https://nxbrew.net/") or not isinstance(pid, int):
        return None
    return {"id": pid, "t": title, "u": link}


def build(fetch=fetch_page, max_pages=None):
    games, page, total = [], 1, None
    while True:
        posts, pages = fetch(page)
        total = total or pages
        games += [e for e in map(entry, posts) if e]
        log(f"page {page}/{total}: {len(games)} games")
        if not posts or (total and page >= total) or (max_pages and page >= max_pages):
            break
        page += 1
        time.sleep(PAUSE)
    seen, unique = set(), []
    for g in games:
        if g["id"] not in seen:
            seen.add(g["id"])
            unique.append(g)
    return unique


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--previous")
    ap.add_argument("--pages", type=int)
    args = ap.parse_args()

    games = build(max_pages=args.pages)
    if args.previous:
        try:
            with open(args.previous, encoding="utf-8") as f:
                before = len(json.load(f).get("games", []))
        except (OSError, ValueError):
            before = 0
        if before and len(games) < before * MIN_SHARE:
            log(f"Only {len(games)} games against {before} last time; keeping the published list")
            return 1
    out = {
        "generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "games": games,
    }
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    log(f"Wrote {len(games)} games to {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
