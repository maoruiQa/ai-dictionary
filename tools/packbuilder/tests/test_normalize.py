import json, pathlib, unittest
from packbuilder.normalize import norm, fold

VECTORS = json.loads((pathlib.Path(__file__).parent.parent / "testdata" / "normalize_vectors.json").read_text("utf-8"))


class NormalizeTest(unittest.TestCase):
    def test_vectors(self):
        for v in VECTORS:
            with self.subTest(v["in"]):
                self.assertEqual(norm(v["in"]), v["norm"])
                self.assertEqual(fold(v["in"]), v["fold"])


if __name__ == "__main__":
    unittest.main()
