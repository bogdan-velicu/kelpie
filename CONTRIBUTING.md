# Contributing

## Report a bug

Use the [bug form](https://github.com/bogdan-velicu/kelpie/issues/new/choose) and attach the report Kelpie saves. How to
save one, and what to remove from it before posting, is in [TESTING.md](TESTING.md#bug-reports).

## Change something

For anything bigger than a fix, open an issue first so the work is not wasted.

1. Fork the repository, or branch from `main`: `feat/<topic>`, `fix/<topic>`, `docs/<topic>` or `chore/<topic>`.
2. Make one change per pull request. [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) says where code goes,
   [docs/AUTHORING.md](docs/AUTHORING.md) how to write a module.
3. A bug fix comes with a test that fails without it: a replay or a unit test where that is possible.
4. Run the build gate, `./gradlew chiseledBuild`, and the game test suites for the area you touched
   ([TESTING.md](TESTING.md)). It needs a Java 25 JDK. If you changed a macro, play it.
5. If behaviour changes, add a line under "Unreleased" in [CHANGELOG.md](CHANGELOG.md).
6. Open the pull request. Its title is a [Conventional Commit](https://www.conventionalcommits.org/):
   `feat(mining): ...`, `fix(walk): ...`, `docs: ...`, `chore: ...`.

`main` always has to be releasable: nothing is pushed to it directly, and a pull request needs green CI, which builds both
Minecraft versions and runs the unit tests. The only required check is "Build and unit tests"; the client game tests
are not required. From 0.1.0 on, pull requests are squash-merged, so the title becomes the commit.

## Your right to submit it

- Only submit code you wrote or have the right to submit. It is published under [GPL-3.0-only](LICENSE).
- Code from other clients or mods with incompatible licences is not accepted, whether taken from their source or from
  their compiled files.
- If you use someone's compatible open-source work, say so in the pull request and credit it in
  [THIRD_PARTY.md](THIRD_PARTY.md).

The same goes for code written with an AI tool: you answer for what you submit. Agents should follow [AGENTS.md](AGENTS.md).

## Versions

Versions are `MAJOR.MINOR.PATCH` ([SemVer](https://semver.org/)). While Kelpie is 0.x, MINOR (0.2.0) is for new features or
modules and PATCH (0.1.1) for fixes, and a breaking change needs no major version. What 1.0.0 takes is in
[ROADMAP.md](ROADMAP.md#100).

The version is set in one place, `mod.version` in `gradle.properties`. Jars are named
`kelpie-<version>+mc<minecraft version>.jar`, one for each supported Minecraft version.

## Releases (maintainer)

1. A release pull request bumps `mod.version` and moves "Unreleased" into a dated `## [x.y.z]` section.
2. After the merge, tag the merge commit `vX.Y.Z` (annotated) and push the tag.
3. The release workflow fails if the tagged commit is not on `main`, if the tag is not `v` plus `mod.version`, or if
   CHANGELOG has no section `## [x.y.z] - YYYY-MM-DD` for that version. Otherwise it builds every version, runs the unit
   tests, and publishes a GitHub Release named `Kelpie <version>` with the two jars and that changelog section. Every 0.x
   release, and any version with a suffix such as `-rc.1`, is marked as a pre-release.
4. If the release failed for a passing reason, such as a network error, re-run the failed jobs. If the tagged code or
   changelog has to change, or the tag already has a release, do not move the tag: fix it in a pull request, bump the
   patch version (0.1.0 to 0.1.1) and release that.
