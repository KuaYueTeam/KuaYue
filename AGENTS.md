# AGENTS.md

This file is for AI coding agents working in the KuaYue (跨越 2.0) repository. Read this file before making changes, then consult the authoritative documents below as needed.

## Authoritative Documents

| Topic | Location |
| --- | --- |
| Contribution workflow, environment and version baselines, AI policy | `CONTRIBUTING.md` (English: `CONTRIBUTING.en.md`) |
| Building, development runs, testing, and publishing | `docs/distribution.md` |
| Train pack format and authoring | `doc/packs/v1/GUIDE.md`, `doc/packs/v1/AUTHORING.md`, `doc/packs/v1/SCHEMAS.md` |
| Train pack authoring workflow (with validation scripts) | `.agents/skills/kuayue-pack-authoring/SKILL.md` |
| CI and publishing scripts | `.github/workflows/`, `.github/ci/` |

README may lag behind the documents above. If they conflict, trust `gradle.properties`, the build scripts, and the authoritative documents above.

## Version and Dependency Baselines (Do Not Change Casually)

The values below are governed by repository files. **Do not upgrade/downgrade versions or change ranges without an explicit task requirement and version evidence**:

- **Build baselines** (`gradle.properties`): Minecraft `1.21.1`, NeoForge `21.1.268` (`neo_version`), Create `6.0.10-280` (`create_version`), Lattice `1.0.0` (`latticeVersion`), LDLib2 `2.2.52`, Ponder `1.0.82`, Flywheel `1.0.6`, Registrate `MC1.21-1.3.0+67`; JDK 21 is required.
- **Mod metadata declared ranges**: `neo_version_range=[21.1.181,)`, `create_version_range=[6.0.10,)`, lattice `[1.0.0,)`, ldlib2 `[2.2.19,)`. LDLib2 has separate build and minimum runtime versions in `gradle.properties`. Other lower bounds follow the APIs and loader behavior actually used.
- **Train pack host baselines**: `neoforge >=21.1.219`, `create >=6.0.10` (built-in preset pack sources live in `modules/train-parts/resources/packs/`).
- **Lattice dependency setup**: `latticeDependencyMode=auto` prefers sibling `../Lattice` (then `../KasugaLibNext`) sources via a Gradle composite build; for Maven mode use `-PlatticeDependencyMode=off -PlatticeVersion=<version> -PlatticeMavenUrl=<repository-url>`. The CI baseline is pinned in `.github/ci/lattice.lock.json` — **do not edit the lock file to bypass checks**; nightly uses the default-branch HEAD of `LatticeTeam/Lattice`.
- When changing dependency ranges, build baselines, or train pack baselines, include evidence for the earliest API version or behavior change, and update docs and tests accordingly.

## Common Commands

```bash
# Build the installable distribution JAR (output: distribution/build/libs/kuayue-<version>.jar)
./gradlew :distribution:assemble

# Full client / server development runs
./gradlew :distribution:runClient
./gradlew :distribution:runServer

# Module checks and module boundary checks
./gradlew :modules:build:check checkFeatureBoundaries

# Distribution artifact validation and published-JAR startup check
./gradlew :distribution:validatePublishArtifact :distribution:publishedJarCheck

# Client integration test (use xvfb-run -a on headless Linux)
./gradlew :distribution:integrationTest

# Train pack validation and built-in preset pack generation
python3 .agents/skills/kuayue-pack-authoring/scripts/validate_pack.py PACK_ROOT --require-schema --require-durable-source
./gradlew :modules:train-parts:generateKuaYuePresetPacks
./gradlew :modules:train-parts:test :modules:core:test --console=plain
```

- Prefer lightweight tests/checks directly related to your change; do not run the full long-running test matrix by default unless the task requires it.
- In your final report, truthfully state which commands you actually ran, their results, and what you did not run. **Never fabricate or assume verification results.**

## Repository Structure and Boundaries

- `distribution` is the distribution assembly entry point (mod metadata, resource merging, distribution JAR, publishing); `modules/*` are library/feature modules — **do not add standalone mod metadata to library modules**.
- `modules/train-parts/resources/packs/` contains the built-in train pack **sources**; do not edit generated or runtime copies under `build/`, `run/`, etc.
- `checkFeatureBoundaries` enforces forbidden dependencies between modules; `checkDistribution` checks the distribution JAR (duplicate entries, leaked test fixtures, accidentally bundled external classes, etc.). Do not bypass these checks.
- Duplicate resource rules during assembly: identical resources are reused, JSON objects are recursively merged, arrays are deduplicated, and conflicting values fail the build. Resolve conflicts rather than disabling checks.
- Add or update Javadoc when changing public APIs; when changing schemas or train pack formats, update docs, examples, and built-in preset packs together.
- License: code is MIT (`LICENSE`), resources are CC BY-SA 4.0 (`LICENSE-RESOURCES`). Do not introduce unauthorized third-party models, textures, audio, or other assets.

## Git, Branches, and PRs

- `main` is the primary development branch; new feature branches use the `feat/` or `dev/` prefix and are created from `main`; fixes/docs may use `fix/` and `docs/`.
- Stable, alpha, beta, and rc versions are all marked with Git tags; no release branches are created.
- PRs target `main`; commit messages follow Conventional Commits (e.g. `feat(packs): ...`, `fix(build): ...`, `ci: ...`).
- Keep one PR focused on one thing; the PR description includes the reason for the change, affected modules, actual verification evidence, screenshots for visual changes, and compatibility impact.
- Unless the user/maintainer explicitly asks, **do not push, open PRs, change GitHub settings, or post any comments**.

## Content Not to Commit

- `build/`, `.gradle/`, `run/`, `runs/`, `doc/local/`, `manual_test/`;
- draft documents or temporary files of any kind (design drafts, personal notes, temporary `.md`/`.txt` files, debugging scripts, logs, screenshots, etc.);
- large binary files (large model source files, texture atlases, videos, audio, JARs, etc.); discuss storage and licensing with maintainers first if new assets are needed;
- before committing, check `git status` and `git diff --cached`; do not use `git add .`.

## AI Agent Behavior

- Read `CONTRIBUTING.md` and the relevant authoritative documents before making changes; do not rely only on the README or memory.
- For train pack authoring, prefer the workflow and scripts in `.agents/skills/kuayue-pack-authoring/SKILL.md`.
- Do not modify files unrelated to the task; preserve existing user changes in the worktree; explain and ask the user when facing uncertain design decisions.
- When finished, report: changed files, commands actually run and their results, and unfinished/unverified items. If AI assistance was used, note the tool and scope in the PR description where applicable.
