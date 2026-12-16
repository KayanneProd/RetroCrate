import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_nxbrew_index as b

b.PAUSE = 0


class EntryTest(unittest.TestCase):
    def test_title_is_unescaped(self):
        e = b.entry({"id": 1, "link": "https://nxbrew.net/x-switch-nsp/", "title": {"rendered": "Deltarune Chapter 1&#038;2 Switch NSP"}})
        self.assertEqual(e["t"], "Deltarune Chapter 1&2 Switch NSP")

    def test_unusable_posts_are_dropped(self):
        self.assertIsNone(b.entry({"id": 1, "link": "https://nxbrew.net/x/", "title": {"rendered": " "}}))
        self.assertIsNone(b.entry({"id": 1, "link": "https://elsewhere.example/x/", "title": {"rendered": "X"}}))
        self.assertIsNone(b.entry({"link": "https://nxbrew.net/x/", "title": {"rendered": "X"}}))


class BuildTest(unittest.TestCase):
    def test_reads_every_page_and_drops_repeats(self):
        pages = {
            1: [{"id": 1, "link": "https://nxbrew.net/a/", "title": {"rendered": "A"}}],
            2: [{"id": 1, "link": "https://nxbrew.net/a/", "title": {"rendered": "A"}},
                {"id": 2, "link": "https://nxbrew.net/b/", "title": {"rendered": "B"}}],
        }
        games = b.build(fetch=lambda p: (pages.get(p, []), 2))
        self.assertEqual([g["id"] for g in games], [1, 2])

    def test_stops_when_a_page_is_empty(self):
        calls = []

        def fetch(p):
            calls.append(p)
            return ([{"id": p, "link": f"https://nxbrew.net/{p}/", "title": {"rendered": str(p)}}] if p < 3 else []), 0

        self.assertEqual(len(b.build(fetch=fetch)), 2)
        self.assertEqual(calls, [1, 2, 3])


if __name__ == "__main__":
    unittest.main()
