#!/usr/bin/env python3
"""Tests for build_consoles.py. Standard library only: python -I tools/consoles/test_build_consoles.py"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_consoles as bc  # noqa: E402


class BuildConsolesTest(unittest.TestCase):
    def test_genre_names_read_like_store_genres(self):
        self.assertEqual(bc.genre_name("role-playing video game"), "Role-playing")
        self.assertEqual(bc.genre_name("action game"), "Action")
        self.assertEqual(bc.genre_name("platform game"), "Platform")
        self.assertEqual(bc.genre_name("racing"), "Racing")

    def test_titles_lose_their_disambiguation(self):
        self.assertEqual(bc.without_disambiguation("The Legend of Zelda: Ocarina of Time (2026 video game)"),
                         "The Legend of Zelda: Ocarina of Time")
        self.assertEqual(bc.without_disambiguation("Halo 3"), "Halo 3")

    def test_dates_keep_the_day_only_when_wikidata_knows_it(self):
        self.assertEqual(bc.date_of("2026-03-05T00:00:00Z", "11"), (2026, 20260305))
        self.assertEqual(bc.date_of("2007-01-01T00:00:00Z", "9"), (2007, None))

    def test_the_manifest_names_the_consoles(self):
        import json
        with open(bc.MANIFEST, encoding="utf-8") as f:
            self.assertTrue(json.load(f)["wikipediaConsoles"])


if __name__ == "__main__":
    unittest.main()
