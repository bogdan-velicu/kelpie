# Contributing

## Report a bug

Use the [bug form](https://github.com/bogdan-velicu/kelpie/issues/new/choose) and attach the report Kelpie saves. How to
save one, and what to remove from it before posting, is in [TESTING.md](TESTING.md#bug-reports).

## Change something

For anything bigger than a fix, open an issue first so the work is not wasted. A small fix can go straight to a pull request.

1. Fork the repository and make a branch from the newest `main` ([names](#branches)).
2. Make one change per pull request. [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) says where code goes,
   [docs/AUTHORING.md](docs/AUTHORING.md) how to write a module, and [docs/RECORDING.md](docs/RECORDING.md) how to record real
   play to build it from.
3. A bug fix comes with a test that fails without it: a replay or a unit test where that is possible.
4. Run the build gate, `./gradlew chiseledBuild`, and the game test suites for the area you touched
   ([TESTING.md](TESTING.md)). It needs a Java 25 JDK. If you changed a macro, play it.
5. If behaviour changes, add a line under "Unreleased" in [CHANGELOG.md](CHANGELOG.md).
6. Open the pull request, as a draft if it is not finished, and fill in the template. Link the issue it settles
   (`Fixes #12`).

A pull request that leaves the template empty, mixes unrelated changes, or whose author cannot explain the code may be
closed without a full review.

## Branches

- `main` always has to be releasable. Nothing is pushed to it directly, by the maintainer either.
- One branch per change, named `<type>/<topic>` in lower case with dashes: `feat/fishing-macro`, `fix/ledge-landing`. The
  types are the ones below.
- Keep it short-lived. If `main` has moved on and there are conflicts, rebase your branch or merge `main` into it; both are
  fine, since the branch is squashed at the end.
- It is deleted after the merge.

## Commits and pull request titles

A pull request is squash-merged: it becomes one commit on `main`, with the pull request's title. So the title follows
[Conventional Commits](https://www.conventionalcommits.org/), and a check enforces it:

```
fix(walk): stop at ledges
feat(mining): open the chests you uncover
```

| Type | For |
|---|---|
| `feat` | something new a player can use |
| `fix` | a bug |
| `perf` | the same behaviour, faster |
| `refactor` | the same behaviour, clearer code |
| `test` | tests only |
| `docs` | documentation only |
| `build`, `ci` | the build, the workflows |
| `chore` | anything else, such as a release or an update of a dependency |
| `revert` | takes back an earlier commit |

- The part in brackets is the area and can be left out: `mining`, `walk`, `experiments`, `gui`, `config`.
- Say what the change does, as an instruction ("stop at ledges", not "stopped at ledges"), in at most 100 characters and
  without a full stop.
- A `!` before the colon marks a breaking change, such as a config key that needs a migration: `feat(config)!: ...`.
- The description says why. What the code does can be read in the code.

The commits inside your branch are yours to write as you like, but small ones with a clear message are easier to review.

## Review and merge

A pull request needs two green checks: "Build and unit tests", which builds both Minecraft versions, and "Pull request
title". The client game tests run too but are not required; if they fail, say why. Answer review comments with a new commit
rather than a force-push, so the reviewer sees what changed. The maintainer merges.

## Your right to submit it

- Only submit code you wrote or have the right to submit. It is published under [GPL-3.0-only](LICENSE).
- Code from other clients or mods with incompatible licences is not accepted, whether taken from their source or from
  their compiled files.
- If you use someone's compatible open-source work, say so in the pull request and credit it in
  [THIRD_PARTY.md](THIRD_PARTY.md).

The same goes for code written with an AI tool: you answer for what you submit, so read it, test it and be able to explain it.
Agents should follow [AGENTS.md](AGENTS.md).

## Versions

Versions are `MAJOR.MINOR.PATCH` ([SemVer](https://semver.org/)). While Kelpie is 0.x, MINOR (0.2.0) is for new features or
modules and PATCH (0.1.1) for fixes, and a breaking change needs no major version. What 1.0.0 takes is in
[ROADMAP.md](ROADMAP.md#100).

The version is set in one place, `mod.version` in `gradle.properties`. Jars are named
`kelpie-<version>+mc<minecraft version>.jar`, one for each supported Minecraft version.

## Releases (maintainer)

1. A release pull request, `chore: release x.y.z`, bumps `mod.version` and moves "Unreleased" into a dated `## [x.y.z]` section.
2. After the merge, tag the merge commit `vX.Y.Z` (annotated) and push the tag.
3. The release workflow fails if the tagged commit is not on `main`, if the tag is not `v` plus `mod.version`, or if
   CHANGELOG has no section `## [x.y.z] - YYYY-MM-DD` for that version. Otherwise it builds every version, runs the unit
   tests, and publishes a GitHub Release named `Kelpie <version>` with the two jars and that changelog section. Every 0.x
   release, and any version with a suffix such as `-rc.1`, is marked as a pre-release.
4. If the release failed for a passing reason, such as a network error, re-run the failed jobs. If the tagged code or
   changelog has to change, or the tag already has a release, do not move the tag: fix it in a pull request, bump the
   patch version (0.1.0 to 0.1.1) and release that.
