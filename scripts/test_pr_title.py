import unittest

from pr_title import MAX_LENGTH, problems


class PrTitleTest(unittest.TestCase):
    def test_accepts_the_documented_forms(self):
        for title in ("feat: add a fishing macro", "fix(walk): stop at ledges", "feat(config)!: rename the travel setting",
                      "chore(deps): bump actions/checkout from 7.0.1 to 7.0.2"):
            self.assertEqual([], problems(title), title)

    def test_rejects_a_title_without_a_type(self):
        for title in ("", "Fix ledges", "fix ledges", "fix:ledges", "fix(walk) ledges", "Fix: ledges", "fix: "):
            self.assertEqual(1, len(problems(title)), title)

    def test_rejects_an_unknown_type(self):
        self.assertIn("'feature' is not a type", problems("feature: add a macro")[0])

    def test_rejects_a_full_stop_at_the_end(self):
        self.assertEqual(1, len(problems("fix(walk): stop at ledges.")))

    def test_rejects_a_second_line(self):
        self.assertEqual(1, len(problems("fix: ledges\nmore")))

    def test_length_limit(self):
        self.assertEqual([], problems("fix: " + "a" * (MAX_LENGTH - 5)))
        self.assertEqual(1, len(problems("fix: " + "a" * (MAX_LENGTH - 4))))


if __name__ == "__main__":
    unittest.main()
