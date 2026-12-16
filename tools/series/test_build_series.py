#!/usr/bin/env python3
"""Tests for build_series.py. Standard library only: python -I tools/series/test_build_series.py"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_series as bs  # noqa: E402

E = "http://www.wikidata.org/entity/"
W = "https://en.wikipedia.org/wiki/"


def series_row(q, label="", mul="", article="", parent=""):
    return {"s": E + q, "label": label, "mul": mul, "article": article and W + article,
            "parent": parent and E + parent}


def game_row(q, s, label="", mul="", alias="", article=""):
    return {"g": E + q, "s": E + s, "label": label, "mul": mul, "alias": alias,
            "article": article and W + article}


class BuildSeriesTest(unittest.TestCase):
    def setUp(self):
        self.series_rows = [
            series_row("Q12379", label="Mario", article="Mario_(franchise)"),
            # Only a language-neutral label: the name still comes through.
            series_row("Q188196", mul="Mario Kart", article="Mario_Kart", parent="Q12379"),
            # No label at all: named after its article.
            series_row("Q4802838", article="Super_Mario", parent="Q12379"),
            # No article: a grouping, not a series anyone looks up. Its games roll up to the parent.
            series_row("Q61874270", label="Super Mario Maker", parent="Q4802838"),
            series_row("Q106589018", label="Pokémon Generation III core games", parent="Q24558579"),
            series_row("Q24558579", label="Pokémon video games", article="Pok%C3%A9mon_(video_game_series)"),
            series_row("Q999", label="Imagine", article="List_of_Imagine_video_games"),
            series_row("Q998", label="Harry Potter video games", article="Harry_Potter_video_games"),
            series_row("Q113297324", label="1001 Jigsaw"),
        ]
        self.game_rows = [
            game_row("Q1", "Q188196", label="Mario Kart 8", article="Mario_Kart_8"),
            game_row("Q2", "Q61874270", label="Super Mario Maker 2", alias="SMM2"),
            game_row("Q3", "Q106589018", label="Pokémon Emerald", alias="Pokémon Emerald Version"),
            game_row("Q4", "Q113297324", label="1001 Jigsaw: World Tour"),
            game_row("Q5", "Q188196", article="Mario_Kart_(1992_video_game)"),
        ]

    def test_names_come_from_the_article_title_then_the_label(self):
        series = bs.build_series(self.series_rows)
        self.assertEqual(series["Q188196"]["name"], "Mario Kart")
        self.assertEqual(series["Q4802838"]["name"], "Super Mario")
        # The article's title, not Wikidata's label, so this reads like the franchise.
        self.assertEqual(series["Q24558579"]["name"], "Pokémon")
        # Wikipedia's "List of X video games" / "X video games" article titles name X.
        self.assertEqual(series["Q999"]["name"], "Imagine")
        self.assertEqual(series["Q998"]["name"], "Harry Potter")

    def test_games_count_toward_every_notable_series_above_them(self):
        out = bs.build(self.game_rows, self.series_rows)
        by_name = {tuple(names): ids for names, ids in out["games"]}
        self.assertEqual(by_name[("Mario Kart 8",)], ["Q12379", "Q188196"])
        self.assertEqual(by_name[("SMM2", "Super Mario Maker 2")], ["Q12379", "Q4802838"])
        self.assertEqual(by_name[("Pokémon Emerald", "Pokémon Emerald Version")], ["Q24558579"])
        # The article title, minus its disambiguation, is a name the game goes by.
        self.assertEqual(by_name[("Mario Kart",)], ["Q12379", "Q188196"])

    def test_series_without_an_article_never_become_collections(self):
        out = bs.build(self.game_rows, self.series_rows)
        self.assertNotIn("Q61874270", out["series"])
        self.assertNotIn("Q106589018", out["series"])
        self.assertFalse(any("1001 Jigsaw: World Tour" in names for names, _ in out["games"]))

    def test_parent_loops_end(self):
        rows = [series_row("QA", label="A", article="A", parent="QB"),
                series_row("QB", label="B", article="B", parent="QA")]
        self.assertEqual(bs.notable_ancestors("QA", bs.build_series(rows)), {"QA", "QB"})


if __name__ == "__main__":
    unittest.main()
