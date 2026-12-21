"""Tests for release_info.py. Run: python3 -m unittest discover -s scripts -p "test_*.py" """
import tempfile
import unittest
from pathlib import Path

import release_info as ri

CHANGELOG = """# Changelog

## [Unreleased]

## [0.2.0] - 2026-01-02

Wrapped paragraph that goes on
over two lines, see [the README](README.md#install) and [docs](https://example.org/x).

### Added

- A list item that is wrapped
  onto a second line, with [a guide](docs/A.md).
- Another one.

```
code stays
as it is
```

## [0.1.0] - Unreleased

Not dated.

[Unreleased]: https://example.org/compare
[0.2.0]: https://example.org/0.2.0
"""


def project(version="0.2.0", changelog=CHANGELOG):
    root = Path(tempfile.mkdtemp())
    (root / "gradle.properties").write_text(f"org.gradle.jvmargs=-Xmx3G\nmod.version={version}\n", encoding="utf-8")
    (root / "settings.gradle").write_text("    versions '26.2', '26.4'\n", encoding="utf-8")
    (root / "CHANGELOG.md").write_text(changelog, encoding="utf-8")
    return root


class ReleaseInfoTest(unittest.TestCase):
    def test_notes_join_wrapped_lines_and_make_links_absolute(self):
        notes = ri.release_notes(project(), "0.2.0", "o/r", "v0.2.0")
        self.assertIn("goes on over two lines, see", notes)
        self.assertIn("(https://github.com/o/r/blob/v0.2.0/README.md#install)", notes)
        self.assertIn("(https://example.org/x)", notes)
        self.assertIn("- A list item that is wrapped onto a second line, with", notes)
        self.assertIn("(https://github.com/o/r/blob/v0.2.0/docs/A.md)", notes)
        self.assertIn("- Another one.\n", notes)
        self.assertIn("code stays\nas it is", notes)
        self.assertNotIn("0.1.0", notes)
        self.assertNotIn("compare", notes)

    def test_undated_section_fails(self):
        with self.assertRaises(SystemExit):
            ri.changelog_section(project("0.1.0"), "0.1.0")

    def test_missing_section_fails(self):
        with self.assertRaises(SystemExit):
            ri.changelog_section(project("0.3.0"), "0.3.0")

    def test_empty_section_fails(self):
        root = project(changelog="## [0.2.0] - 2026-01-02\n\n## [0.1.0] - 2026-01-01\n\nx\n")
        with self.assertRaises(SystemExit):
            ri.changelog_section(root, "0.2.0")

    def test_prerelease(self):
        self.assertTrue(ri.is_prerelease("0.4.1"))
        self.assertTrue(ri.is_prerelease("1.0.0-rc.1"))
        self.assertFalse(ri.is_prerelease("1.0.0"))
        self.assertFalse(ri.is_prerelease("1.2.3"))

    def test_mod_version_and_minecraft_versions(self):
        root = project("1.0.0-rc.1")
        self.assertEqual(ri.mod_version(root), "1.0.0-rc.1")
        self.assertEqual(ri.minecraft_versions(root), ["26.2", "26.4"])

    def test_jars_are_exactly_the_mod_jars(self):
        root = project()
        for mc in ("26.2", "26.4"):
            libs = root / "versions" / mc / "build" / "libs"
            libs.mkdir(parents=True)
            for suffix in ("", "-sources", "-dev", "-devbridge"):
                (libs / f"kelpie-0.2.0+mc{mc}{suffix}.jar").touch()
        out = root / "jars.txt"

        class Args:
            pass

        args = Args()
        args.root, args.version, args.out = str(root), "0.2.0", str(out)
        ri.jars(args)
        listed = out.read_text(encoding="utf-8").splitlines()
        self.assertEqual([Path(p).name for p in listed], ["kelpie-0.2.0+mc26.2.jar", "kelpie-0.2.0+mc26.4.jar"])
        (root / "versions" / "26.4" / "build" / "libs" / "kelpie-0.2.0+mc26.4.jar").unlink()
        with self.assertRaises(SystemExit):
            ri.jars(args)

    def test_wrong_tag_fails(self):
        class Args:
            pass

        args = Args()
        args.root, args.tag, args.repo, args.notes = str(project()), "v0.2.1", "o/r", str(Path(tempfile.mkdtemp()) / "n")
        with self.assertRaises(SystemExit):
            ri.check(args)


if __name__ == "__main__":
    unittest.main()
