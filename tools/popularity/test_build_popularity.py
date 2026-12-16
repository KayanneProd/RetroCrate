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


if __name__ == "__main__":
    unittest.main()
