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
    LINES = [
        "de.wikipedia Super_Metroid 1 desktop 999 A999",
        "en.wikipedia Super_Metroid 10 desktop 120 A120",
        "en.wikipedia Super_Metroid 10 mobile-web 30 A30",
        "en.wikipedia Some_Film 11 desktop 5000 A5000",
        "en.wikipedia Mario_Kart_World 12 mobile-app 7 A7",
        "en.wikiquote Super_Metroid 1 desktop 888 A888",
        "en.wikipedia Super_Metroid 10 desktop 777 A777",  # past English Wikipedia: never read
    ]

    def test_a_day_sums_every_access_type_of_the_wanted_articles(self):
        views = bp.day_views(iter(self.LINES), {"Super_Metroid", "Mario_Kart_World", "Absent"})
        self.assertEqual({"Super_Metroid": 150, "Mario_Kart_World": 7}, views)

    def test_a_file_of_several_bzip2_streams_reads_whole(self):
        import bz2
        data = bz2.compress(b"a 1\nb 2\n") + bz2.compress(b"c 3\nd 4")
        chunks = [data[i:i + 7] for i in range(0, len(data), 7)]
        self.assertEqual(["a 1", "b 2", "c 3", "d 4"], list(bp.bz2_lines(chunks)))

    def test_the_last_week_of_published_days(self):
        import datetime
        missing = bp.dump_url(datetime.date(2026, 12, 16))  # today's file isn't out yet
        days = bp.recent_days(datetime.date(2026, 12, 17), exists=lambda url: url != missing, n=3)
        self.assertEqual([datetime.date(2026, 12, 15), datetime.date(2026, 12, 14), datetime.date(2026, 12, 13)], days)

    def test_a_day_that_cant_be_read_is_made_up_from_the_rest(self):
        import datetime
        days = [datetime.date(2026, 12, d) for d in (13, 14, 15, 16)]
        read = lambda day, wanted: None if day.day == 16 else {"Super_Metroid": 30}
        stats = {"Super Metroid": {"article": "Super Metroid"}, "Obscure": {"article": "Obscure"}}
        out, n = bp.add_views(stats, days=days, read=read)
        self.assertEqual(4, n)
        self.assertEqual(120, out["Super Metroid"]["views"])
        self.assertEqual(0, out["Obscure"]["views"])

    def test_mostly_unreadable_days_fail_rather_than_publish(self):
        import datetime
        days = [datetime.date(2026, 12, d) for d in (13, 14, 15, 16)]
        read = lambda day, wanted: {"A": 1} if day.day == 13 else None
        with self.assertRaises(RuntimeError):
            bp.add_views({"A": {"article": "A"}}, days=days, read=read)


class CatalogTest(unittest.TestCase):
    def test_libretro_titles_drop_region_and_revision_tags(self):
        self.assertEqual("Grand Theft Auto - San Andreas", bp.libretro_title("Grand Theft Auto - San Andreas (USA) (Rev 1)"))

    def test_openvgdb_titles_are_english_region(self):
        titles = bp.openvgdb_titles()
        self.assertGreater(len(titles), 5000)
        self.assertIn("Super Metroid", titles)


if __name__ == "__main__":
    unittest.main()
