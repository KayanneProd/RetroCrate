"""Offline tests for build_popularity.py, on a real captured Wikipedia response."""
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(__file__))
import build_popularity as bp  # noqa: E402

FIXTURE = os.path.join(bp.REPO_ROOT, "app", "src", "test", "resources", "wiki", "pageviews_sample.json")
REQUESTED = [
    "Cool World", "Cool World (video game)", "Lode Runner", "Mario Kart 8 Deluxe", "Hollow Knight: Silksong",
    "Super Mario Bros. Wonder", "The Legend of Zelda: Ocarina of Time", "Chrono Trigger", "Pokémon Legends: Z-A",
    "Donkey Kong Country", "Superman", "Superman (video game)", "Superman 64",
]


class ParseTest(unittest.TestCase):
    def setUp(self):
        with open(FIXTURE, encoding="utf-8") as f:
            self.stats, self.not_a_game = bp.parse(json.load(f), REQUESTED)

    def test_a_film_with_the_same_name_is_not_the_game(self):
        self.assertIsNone(self.stats["Cool World"])
        self.assertIn("Cool World", self.not_a_game)
        self.assertEqual("Cool World (SNES video game)", self.stats["Cool World (video game)"]["article"])

    def test_follows_redirects_and_reads_the_year(self):
        mk = self.stats["Mario Kart 8 Deluxe"]
        self.assertEqual("Mario Kart 8", mk["article"])
        self.assertEqual(2014, mk["year"])

    def test_superheroes_and_lists_are_not_games(self):
        self.assertIsNone(self.stats["Superman"])
        self.assertIsNone(self.stats["Superman (video game)"])
        self.assertIsNotNone(self.stats["Superman 64"])


class NamesTest(unittest.TestCase):
    def test_catalog_names_become_wikipedias(self):
        self.assertEqual("The Legend of Zelda: Ocarina of Time", bp.wiki_title("Legend of Zelda, The - Ocarina of Time"))
        self.assertEqual("The Legend of Zelda: Breath of the Wild", bp.wiki_title("The Legend of Zelda\u2122: Breath of the Wild"))
        self.assertEqual("Grand Theft Auto: San Andreas", bp.wiki_title("Grand Theft Auto - San Andreas"))
        self.assertEqual("Halo 3", bp.wiki_title("Halo 3"))

    def test_described_by_genre_is_still_a_game(self):
        self.assertTrue(bp.is_single_game("2017 action-adventure game"))
        self.assertTrue(bp.is_single_game("1998 video game"))
        self.assertFalse(bp.is_single_game("1985 board game"))
        self.assertFalse(bp.is_single_game("Video game series"))
        self.assertFalse(bp.is_single_game("1992 film by Ralph Bakshi"))


class QueryTest(unittest.TestCase):
    def test_a_rate_limited_answer_is_retried_not_read_as_no_games(self):
        answers = [
            {"error": {"code": "ratelimited"}},
            {"batchcomplete": True, "query": {"pages": [{"title": "Halo 3", "description": "2007 video game"}]}},
        ]
        calls = []
        real_get, real_sleep = bp.http_get, bp.time.sleep
        bp.http_get = lambda url, **kw: (calls.append(url), json.dumps(answers[len(calls) - 1]).encode())[1]
        bp.time.sleep = lambda s: None
        try:
            stats, _ = bp.query(["Halo 3"])
        finally:
            bp.http_get, bp.time.sleep = real_get, real_sleep
        self.assertEqual(2, len(calls))
        self.assertEqual("Halo 3", stats["Halo 3"]["article"])


    def test_a_title_wikipedia_cant_take_is_set_aside_alone(self):
        def fake_get(url, **kw):
            import urllib.parse as up
            titles = up.parse_qs(up.urlparse(url).query)["titles"][0].split("|")
            if any(t == "Bad" for t in titles):
                return json.dumps({"error": {"code": "invalidtitle"}}).encode()
            return json.dumps({"query": {"pages": [{"title": t, "description": "2007 video game"} for t in titles]}}).encode()
        real_get, real_sleep = bp.http_get, bp.time.sleep
        bp.http_get, bp.time.sleep = fake_get, (lambda s: None)
        try:
            stats, _ = bp.query(["Halo 3", "Bad", "Portal", "Fable"])
        finally:
            bp.http_get, bp.time.sleep = real_get, real_sleep
        self.assertIsNone(stats["Bad"])
        self.assertEqual({"Halo 3", "Portal", "Fable"}, {t for t, s in stats.items() if s})

    def test_a_pipe_in_a_name_never_splits_the_request(self):
        self.assertNotIn("|", bp.wiki_title("Ys I | II Chronicles"))


class RemakeTest(unittest.TestCase):
    def test_a_remake_gets_its_own_article(self):
        stats = {"The Legend of Zelda: Ocarina of Time": {"article": "The Legend of Zelda: Ocarina of Time", "year": 1998}}
        dated = [("The Legend of Zelda: Ocarina of Time", 2026, "The Legend of Zelda: Ocarina of Time (2026 video game)"),
                 ("Halo 3", 2007, "Halo 3")]
        asked = []

        def fake_query(names):
            asked.extend(names)
            return {n: {"article": n, "year": 2026} for n in names}, []
        real = bp.query
        bp.query = fake_query
        try:
            out = bp.remake_stats(dated, dict(stats))
        finally:
            bp.query = real
        self.assertEqual(["The Legend of Zelda: Ocarina of Time (2026 video game)", "Halo 3"], asked)
        self.assertEqual("The Legend of Zelda: Ocarina of Time (2026 video game)",
                         out["The Legend of Zelda: Ocarina of Time (2026)"]["article"])
        self.assertEqual(1998, out["The Legend of Zelda: Ocarina of Time"]["year"])


class ViewsTest(unittest.TestCase):
    def test_sums_the_daily_counts(self):
        body = {"items": [{"views": 120}, {"views": 30}, {"views": None}]}
        self.assertEqual(150, bp.sum_views(body))
        self.assertEqual(0, bp.sum_views({}))

    def test_window_is_the_last_thirty_full_days(self):
        import datetime
        self.assertEqual(("20261116", "20261215"), bp.views_window(datetime.date(2026, 12, 16)))


class CatalogTest(unittest.TestCase):
    def test_libretro_titles_drop_region_and_revision_tags(self):
        self.assertEqual("Grand Theft Auto - San Andreas", bp.libretro_title("Grand Theft Auto - San Andreas (USA) (Rev 1)"))

    def test_openvgdb_titles_are_english_region(self):
        titles = bp.openvgdb_titles()
        self.assertGreater(len(titles), 5000)
        self.assertIn("Super Metroid", titles)


class ThrottleTest(unittest.TestCase):
    def test_a_too_many_requests_pauses_every_worker(self):
        now = [0.0]
        slept = []

        def sleep(s):
            slept.append(s)
            now[0] += s

        t = bp.Throttle(clock=lambda: now[0], sleep=sleep)
        t.back_off(30)
        t.wait()
        t.wait()  # the pause is over: no second wait
        self.assertEqual(slept, [30])

    def test_articles_past_the_budget_keep_last_runs_count(self):
        now = [0.0]

        def fetch(article):
            now[0] += 10  # every lookup takes 10 "seconds"
            return 100

        stats = {f"G{i}": {"article": f"A{i}", "year": 2020} for i in range(6)}
        bp.VIEW_WORKERS_SAVED = bp.VIEW_WORKERS
        bp.VIEW_WORKERS = 1
        try:
            out = bp.add_views(stats, previous_views={"A5": 7}, budget=25, fetch=fetch, clock=lambda: now[0])
        finally:
            bp.VIEW_WORKERS = bp.VIEW_WORKERS_SAVED
        self.assertEqual(out["G0"]["views"], 100)
        self.assertEqual(out["G5"]["views"], 7)   # past the budget: last run's count
        self.assertEqual(out["G4"]["views"], 0)   # past the budget, never counted before


if __name__ == "__main__":
    unittest.main()
