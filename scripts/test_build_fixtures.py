"""Tests for build_fixtures.py, on tiny synthetic inputs.

Standard library unittest, so that running them adds no dependency beyond the
pandas and numpy the script itself needs. Run from the repository root:

    PYTHONDONTWRITEBYTECODE=1 python3 -m unittest scripts/test_build_fixtures.py

Nothing here reads the H&M dataset.
"""

import json
import sys
import tempfile
import unittest
from collections import Counter
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_fixtures  # noqa: E402

HEADER = ("article_id,prod_name,product_type_name,product_group_name,"
          "colour_group_name,department_name,index_group_name,detail_desc\n")


def write_articles(directory, rows):
    path = directory / "articles.csv"
    path.write_text(HEADER + "".join(",".join(row) + "\n" for row in rows))
    return path


def read_products(directory):
    lines = (directory / "products.jsonl").read_text().splitlines()
    return [json.loads(line) for line in lines]


class WriteCatalogueTest(unittest.TestCase):

    def setUp(self):
        self.directory = Path(tempfile.mkdtemp())
        self.articles = write_articles(self.directory, [
            ("0000000002", "Trousers", "Trousers", "Garment Lower body",
             "Black", "Trouser", "Menswear", "plain"),
            ("0000000001", "Dress", "Dress", "Garment Full body",
             "Red", "Dresses", "Ladieswear", "red"),
            # In articles.csv but has no embedding: never in the catalogue.
            ("0000000003", "Hat", "Hat", "Accessories",
             "Blue", "Hats", "Divided", "hat"),
        ])
        self.embedding_ids = ["0000000002", "0000000001"]
        self.vectors = np.ones((2, build_fixtures.EMBEDDING_DIMENSIONS), dtype="<f4")

    def write(self):
        build_fixtures.write_catalogue(
            self.articles, set(self.embedding_ids), Counter({"0000000001": 7}),
            self.embedding_ids, self.vectors, self.directory)

    def test_every_product_carries_its_index_group(self):
        self.write()

        groups = {product["id"]: product["index_group"] for product in read_products(self.directory)}
        self.assertEqual({"0000000001": "Ladieswear", "0000000002": "Menswear"}, groups)

    def test_the_selection_is_still_the_embedded_articles_only(self):
        # The images directory matches the embedded articles exactly. Adding a
        # column must not change which articles are selected.
        self.write()

        ids = [product["id"] for product in read_products(self.directory)]
        self.assertEqual(["0000000001", "0000000002"], ids)


class SelectionGuardTest(unittest.TestCase):

    def setUp(self):
        self.directory = Path(tempfile.mkdtemp())

    def previous(self, ids):
        path = self.directory / "products.jsonl"
        path.write_text("".join(json.dumps({"id": product_id}) + "\n" for product_id in ids))
        return path

    def test_the_same_ids_pass(self):
        build_fixtures.check_selection_unchanged(self.previous(["a", "b"]), {"a", "b"})

    def test_a_first_build_has_nothing_to_compare_and_passes(self):
        build_fixtures.check_selection_unchanged(self.directory / "products.jsonl", {"a"})

    def test_a_changed_selection_stops_the_build(self):
        with self.assertRaises(SystemExit):
            build_fixtures.check_selection_unchanged(self.previous(["a", "b"]), {"a", "c"})


class PopularityTest(unittest.TestCase):

    def test_a_catalogue_only_build_reads_popularity_from_the_previous_build(self):
        # So that adding a catalogue column does not re-stream 3.5 GB of
        # transactions, and does not re-run the date rebase on interactions.
        directory = Path(tempfile.mkdtemp())
        (directory / "popularity.csv").write_text(
            "article_id,purchase_count\n0000000001,7\n0000000002,0\n")

        self.assertEqual(Counter({"0000000001": 7, "0000000002": 0}),
                         build_fixtures.read_popularity(directory / "popularity.csv"))


if __name__ == "__main__":
    unittest.main()
