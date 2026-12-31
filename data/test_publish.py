"""python3 -m unittest discover data"""
import tempfile
import unittest
import zipfile
from pathlib import Path

import publish


def package(folder, fuel=20, region="testland", extra=()):
    path = Path(folder, f"{region}-places.zip")
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("region.properties", f"format=2\nid={region}\nname=Testland\ndate=2026-01-01\nplaces=2026-02-01\n")
        z.writestr("places.tsv", "SHOP\tx\n" * 15 + "FUEL\tx\n" * fuel + "FOOD\tx\n" * 30 + "SLEEP\tx\n" * 10)
        for name in extra:
            z.writestr(name, "x")
    return path


class PublishTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)

    def test_day_and_counts_of_the_places(self):
        result = publish.check("places", package(self.folder.name), "testland")
        self.assertEqual(("Testland", "2026-02-01", {"FUEL": 20, "FOOD": 30, "SHOP": 15, "SLEEP": 10}), result)

    def test_wrong_files_are_refused(self):
        for path, region in ((package(self.folder.name, extra=["other"]), "testland"), (package(self.folder.name), "elsewhere"),
                             (package(self.folder.name, fuel=0), "testland")):
            with self.assertRaises(publish.Refused):
                publish.check("places", path, region)

    def test_missing_stations_are_noticed_even_if_the_total_is_fine(self):
        old = {"FUEL": 100, "FOOD": 1000, "SLEEP": 500}
        publish.compare("testland", old, {"FUEL": 95, "FOOD": 950, "SHOP": 700, "SLEEP": 510})
        with self.assertRaises(publish.Refused):
            publish.compare("testland", old, {"FUEL": 80, "FOOD": 1100, "SLEEP": 510})

    def test_parts_give_the_file_again(self):
        path = Path(self.folder.name, "big")
        path.write_bytes(bytes(range(250)))
        rows = publish.rows_of("maps", path, "testland", "Testland", "2026-01-01", {"FUEL": 1}, part=100)
        self.assertEqual(["100", "100", "50"], [r[5] for r in rows])
        self.assertEqual([".00", ".01", ".02"], [r[4][-3:] for r in rows])
        import hashlib
        self.assertEqual([hashlib.sha256(bytes(range(a, min(a + 100, 250)))).hexdigest() for a in (0, 100, 200)], [r[6] for r in rows])

    def test_the_index_keeps_other_regions_and_the_order_of_the_parts(self):
        row = lambda kind, region, file: [kind, region, region, "2026-01-01", file, "1", "0", "FUEL=1"]
        old = [row("maps", "a", "a0"), row("maps", "a", "a1"), row("places", "a", "ap"), row("maps", "b", "b0")]
        merged = publish.merge(old, [row("maps", "a", "n0"), row("maps", "a", "n1"), row("maps", "a", "n2")])
        self.assertEqual(["n0", "n1", "n2", "ap", "b0"], [r[4] for r in merged])
        self.assertEqual(merged, publish.parse(publish.render(merged)))


if __name__ == "__main__":
    unittest.main()
