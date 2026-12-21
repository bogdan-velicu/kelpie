"""Checks that a pull request title can become the commit on main. The title comes from the PR_TITLE variable."""
import os
import re
import sys

TYPES = ("feat", "fix", "perf", "refactor", "docs", "test", "build", "ci", "chore", "revert")
MAX_LENGTH = 100
PATTERN = re.compile(r"(?P<type>[a-z]+)(\((?P<scope>[a-z0-9-]+)\))?!?: (?P<summary>\S.*)")


def problems(title):
    """What is wrong with the title, one sentence each; empty if it is fine."""
    found = []
    if len(title) > MAX_LENGTH:
        found.append(f"The title has {len(title)} characters; keep it to {MAX_LENGTH}.")
    match = PATTERN.fullmatch(title)
    if not match:
        found.append("The title has to look like 'fix(walk): stop at ledges'.")
        return found
    if match["type"] not in TYPES:
        found.append(f"'{match['type']}' is not a type. Use one of: {', '.join(TYPES)}.")
    if match["summary"].endswith("."):
        found.append("Leave out the full stop at the end.")
    return found


if __name__ == "__main__":
    found = problems(os.environ.get("PR_TITLE", ""))
    for problem in found:
        print(problem)
    if found:
        print("The rules are in CONTRIBUTING.md, under 'Commits and pull request titles'.")
    sys.exit(1 if found else 0)
