#!/usr/bin/env python3
"""Checks and collects what the release workflow publishes (.github/workflows/release.yml).

  release_info.py check --tag vX.Y.Z --repo owner/name --notes <file>
                                                      tag equals "v" + mod.version, and CHANGELOG has a dated section
                                                      "## [x.y.z] - YYYY-MM-DD" for it; writes that section to <file> as
                                                      release notes (wrapped lines joined, relative links made absolute
                                                      at the tag); prints version= and prerelease=
  release_info.py jars  --version X.Y.Z --out <list>  finds the mod jars of the build, one per Minecraft version, writes
                                                      their paths to <list>

Errors go to stderr as GitHub annotations and the exit code is 1. Run it from the repository root, or pass --root.
"""
import argparse
import re
import sys
from pathlib import Path

VERSION = re.compile(r"\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?")


def fail(message):
    print(f"::error::{message}", file=sys.stderr)
    sys.exit(1)


def mod_version(root):
    for line in (root / "gradle.properties").read_text(encoding="utf-8").splitlines():
        key, sep, value = line.partition("=")
        if sep and key.strip() == "mod.version":
            version = value.strip()
            if not VERSION.fullmatch(version):
                fail(f"mod.version in gradle.properties is not a version: {version!r}")
            return version
    fail("gradle.properties has no mod.version")


def minecraft_versions(root):
    text = (root / "settings.gradle").read_text(encoding="utf-8")
    match = re.search(r"^\s*versions\s+(.+)$", text, re.MULTILINE)
    found = re.findall(r"'([^']+)'", match.group(1)) if match else []
    if not found:
        fail("settings.gradle declares no Minecraft versions")
    return found


def changelog_section(root, version):
    lines = (root / "CHANGELOG.md").read_text(encoding="utf-8").splitlines()
    start = None
    for i, line in enumerate(lines):
        if re.match(rf"##\s+\[{re.escape(version)}\]", line):
            if not re.fullmatch(rf"##\s+\[{re.escape(version)}\]\s+-\s+\d{{4}}-\d{{2}}-\d{{2}}\s*", line):
                fail(f"The CHANGELOG.md heading must be '## [{version}] - YYYY-MM-DD', not {line!r}")
            start = i + 1
            break
    if start is None:
        fail(f"CHANGELOG.md has no section '## [{version}] - YYYY-MM-DD'")
    body = []
    for line in lines[start:]:
        if line.startswith("## ") or re.match(r"\[[^\]]+\]:\s", line):
            break  # next version, or the link definitions at the end of the file
        body.append(line)
    text = "\n".join(body).strip()
    if not text:
        fail(f"The CHANGELOG.md section for {version} is empty")
    return text + "\n"


BLOCK_START = re.compile(r"(\s*([-*+]|\d+\.)\s|#|\||>|```)")


def join_wrapped(text):
    """Joins the lines of a paragraph or list item into one: GitHub shows a release's line breaks."""
    out = []
    fenced = False
    open_block = False  # the last line of out can take a continuation
    for line in text.splitlines():
        if line.lstrip().startswith("```"):
            fenced = not fenced
            out.append(line)
            open_block = False
        elif fenced or not line.strip():
            out.append(line)
            open_block = False
        elif open_block and not BLOCK_START.match(line):
            out[-1] += " " + line.strip()
        else:
            out.append(line.rstrip())
            open_block = not line.lstrip().startswith(("#", "|", ">"))
    return "\n".join(out) + "\n"


LINK = re.compile(r"(\]\()([^)\s]+)(\))")


def absolute_links(text, repo, tag):
    """Relative links of the changelog would be dead on the release page: point them at the tagged files."""
    base = f"https://github.com/{repo}/blob/{tag}/"

    def fix(match):
        target = match.group(2)
        if re.match(r"[A-Za-z][A-Za-z0-9+.-]*:|//", target):
            return match.group(0)  # already absolute (https:, mailto:, ...)
        if target.startswith("#"):
            target = "CHANGELOG.md" + target
        return match.group(1) + base + target.lstrip("/") + match.group(3)

    return LINK.sub(fix, text)


def release_notes(root, version, repo, tag):
    return absolute_links(join_wrapped(changelog_section(root, version)), repo, tag)


def is_prerelease(version):
    """Every 0.x release, and anything with a suffix such as 1.0.0-rc.1."""
    return version.startswith("0.") or "-" in version


def check(args):
    root = Path(args.root)
    version = mod_version(root)
    if args.tag != "v" + version:
        fail(f"Tag {args.tag!r} does not match mod.version {version!r}: expected 'v{version}'")
    Path(args.notes).write_text(release_notes(root, version, args.repo, args.tag), encoding="utf-8")
    print(f"version={version}")
    print(f"prerelease={'true' if is_prerelease(version) else 'false'}")


def jars(args):
    root = Path(args.root)
    wanted = [f"kelpie-{args.version}+mc{mc}.jar" for mc in minecraft_versions(root)]
    paths = []
    for mc, name in zip(minecraft_versions(root), wanted):
        path = root / "versions" / mc / "build" / "libs" / name
        if not path.is_file():
            fail(f"Expected jar is missing: {path.as_posix()}")
        paths.append(path)
    Path(args.out).write_text("".join(p.as_posix() + "\n" for p in paths), encoding="utf-8")
    for p in paths:
        print(p.as_posix())


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", default=".")
    sub = parser.add_subparsers(dest="command", required=True)
    c = sub.add_parser("check")
    c.add_argument("--tag", required=True)
    c.add_argument("--repo", required=True, help="owner/name, for the links in the notes")
    c.add_argument("--notes", required=True)
    c.set_defaults(run=check)
    j = sub.add_parser("jars")
    j.add_argument("--version", required=True)
    j.add_argument("--out", required=True)
    j.set_defaults(run=jars)
    args = parser.parse_args()
    args.run(args)


if __name__ == "__main__":
    main()
