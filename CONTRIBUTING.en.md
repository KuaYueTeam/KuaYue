# Contributing to KuaYue

[English](CONTRIBUTING.en.md) | [简体中文](CONTRIBUTING.md)

Thank you for your interest in contributing to KuaYue! Contributions of all kinds are welcome: train pack content, Java code, documentation, and issue reports.

This document is the contribution entry point. For more detailed technical documentation, follow the links below; this avoids duplicating content and letting it go stale.

## Project Overview

KuaYue is a Chinese railway-styled mod for Minecraft 1.21.1 and NeoForge, built on Create's train system. It recreates classic locomotives, passenger coaches, freight wagons, bogies, overhead-line gantries, and station facilities from Chinese railway history. The codebase provides modules for signalling, interlocking, driving, scheduling, tech tree, signage, train coupling, provisions, and UI, as well as a data-driven train pack system.

- **Main dependencies**: Minecraft 1.21.1, NeoForge, Create 6.0.x, LDLib2, and Lattice (the rendering, modelling, data-driven, and Create integration library).
- **Repository layout**: `distribution` handles distribution assembly (mod metadata, resource merging, and publishing); `modules/*` contains the feature and library modules; `modules/train-parts/resources/packs/` contains the built-in train pack sources; `doc/packs/v1/` holds the train pack specification; `docs/distribution.md` explains building and publishing.
- **Links**: [Website](https://www.kycraft.cn/) · [Lattice Documentation](https://lib.kycraft.cn/) · [Artifact and Nightly Repository](https://maven.kycraft.cn/)

## Community & Code of Conduct

This project adopts [Contributor Covenant 2.1](https://www.contributor-covenant.org/version/2/1/code_of_conduct/) as its Code of Conduct. The KuaYue community welcomes everyone interested in railways, Minecraft mod development, and train pack authoring. Regardless of experience level, background, identity, or manner of participation, we are committed to providing a harassment-free experience for all participants.

### Our Standards

**Examples of behavior that contributes to a positive environment include:**

- Respecting differing viewpoints, designs, and implementations, and discussing issues on their merits.
- Giving concrete, actionable feedback (reproduction steps, logs, version information, suggestions) and accepting feedback patiently.
- Being friendly to newcomers, players, pack authors, and contributors, and helping others understand project conventions.
- Respecting others' privacy and work: confirm licenses and credit sources before reusing or redistributing models, textures, sounds, or other assets.
- Using the project's provided channels for issues, PRs, comments, and reviews, and keeping discussions focused.

**Examples of unacceptable behavior include:**

- Personal attacks, insults, derogatory remarks, discriminatory language, or harassment targeting individuals or groups.
- Unwelcome sexual attention or advances, or unwanted private attention.
- Deliberate spamming, trolling, repeatedly submitting irrelevant content, or intentionally disrupting issue/PR discussions.
- Disclosing others' private information (real names, addresses, contact details, account credentials, etc.).
- Other conduct that would reasonably be considered unprofessional or unwelcome.

### Scope

This Code of Conduct applies within all project spaces (GitHub Issues, Pull Requests, code reviews, Discussions, etc.), as well as public community channels related to the project and public events representing the project. It also applies when an individual is officially representing the project in public.

### Reporting and Enforcement

- If you experience or witness behavior that violates this Code of Conduct, please contact the maintainers privately on GitHub ([@LingshijunRenzy](https://github.com/LingshijunRenzy), [@MegumiKasuga](https://github.com/MegumiKasuga), [@TimeBather](https://github.com/TimeBather)), or explain the situation to any maintainer through a private channel. Please do not continue arguing in public. All reports will be reviewed and investigated promptly and fairly, and maintainers are obligated to respect the privacy and safety of reporters.
- Maintainers have the right to remove, edit, or reject comments, commits, code, issues, and other contributions that do not comply with this Code of Conduct, and may take corrective action depending on the severity of the violation (including reminders, warnings, temporary or permanent bans from participation).
- Maintainers have the right to interpret and enforce this Code of Conduct; serious or repeated violations may result in immediate restrictions on participation.

### Attribution

This Code of Conduct is based on [Contributor Covenant 2.1](https://www.contributor-covenant.org/version/2/1/code_of_conduct/), retaining and adapting its pledge, standards, enforcement responsibilities, scope, and enforcement guidelines. The full standard text is available at the link above.

## Types of Contributions

### 1. Train Packs / Model Content

Creating or modifying train packs usually does not require writing Java:

- Read the [Train Pack Guide](doc/packs/v1/GUIDE.md) and [Train Pack Authoring](doc/packs/v1/AUTHORING.md) first; the data format is described in [Train Pack Schema Reference](doc/packs/v1/SCHEMAS.md).
- You can also use the repository's built-in AI workflow skill `.agents/skills/kuayue-pack-authoring/SKILL.md`, which guides you through model analysis, pack/parcel selection, resource generation, client verification, and opening a PR.
- The **sources** of built-in preset packs live in `modules/train-parts/resources/packs/`. Do not edit generated or runtime copies under `build/`, `run/`, etc.
- The host dependency baseline in a pack's `pack.json` is `neoforge >=21.1.219` and `create >=6.0.10` (`create 6.0.10` itself requires NeoForge 21.1.219). Do not raise or lower these without a clear reason.

### 2. Java / Module Code

- The official build and development entry point is the `distribution` project; see [Build and Distribution](docs/distribution.md) for details.
- `core`, `signal`, `interlocking`, `driving`, `train-parts`, `scheduling`, `ui`, `tech-tree`, `signage`, `coupling`, `update`, and `provisions` are library modules sharing a single mod identity. Do not declare standalone mod metadata in library modules.
- Distribution composition, module boundary checks (`checkFeatureBoundaries`), and distribution JAR checks (`checkDistribution`, `validatePublishArtifact`) are enforced automatically by Gradle tasks.

### 3. Documentation, Translation, and Issues

- For documentation improvements, open a PR and briefly explain why.
- For issue reports, use the repository's issue templates and include complete environment information, reproduction steps, and logs where possible.

## Development Environment and Version Baseline

### Requirements

- **JDK 21** (the Gradle toolchain checks the version automatically).
- Use the repository's Gradle Wrapper (`./gradlew`, or `gradlew.bat` on Windows) instead of a local Gradle installation.

### Current Baseline

The values below are governed by files in the repository; when updating them, check this document as well:

| Item | Current value | Source |
| --- | --- | --- |
| Minecraft | `1.21.1` | `minecraft_version` / `minecraft_version_range` in `gradle.properties` |
| NeoForge build baseline | `21.1.268` | `neo_version` in `gradle.properties` |
| NeoForge minimum compatible range | `[21.1.181,)` | `neo_version_range` in `gradle.properties` |
| Create build baseline | `6.0.10-280` | `create_version` in `gradle.properties` |
| Create minimum compatible range | `[6.0.10,)` | `create_version_range` in `gradle.properties` |
| Lattice | `1.0.0` | `latticeVersion` in `gradle.properties` |
| LDLib2 build / minimum runtime version | `2.2.52` / `2.2.19` | `ldlib2_version` / `ldlib2_min_version` in `gradle.properties` |
| Ponder / Flywheel / Registrate | `1.0.82` / `1.0.6` / `MC1.21-1.3.0+67` | `gradle.properties` |

Notes:

- **Build baselines** (`neo_version`, `create_version`, `ldlib2_version`) are the versions used for local compilation and testing; **minimum compatible ranges** (`neo_version_range`, `create_version_range`, `ldlib2_min_version`) are the ranges declared in the published mod metadata. LDLib2 keeps separate build and minimum versions, and the minimum must retain every API the mod uses.
- These version ranges are derived from the APIs KuaYue actually uses and loader behavior. **Do not change version ranges or build baselines just to make your local environment work or to upgrade casually.** If a change is genuinely needed, include evidence for the earliest version where the API appeared or for the behavior change in your PR.
- Train pack dependency baselines are independent of mod metadata ranges; see the previous section.

### Lattice Dependency Baseline

KuaYue depends on Lattice APIs and its Gradle plugin:

- `latticeDependencyMode=auto` in `gradle.properties`: the build automatically looks for sibling `Lattice` (preferred) or `KasugaLibNext` sources and includes them directly in compilation via a Gradle composite build.
- **Recommended for local development**: clone `LatticeTeam/Lattice` into a sibling `../Lattice` directory next to KuaYue (or create a symlink pointing to it), then you can build directly with `./gradlew ...`.
- To use Maven artifacts, pass `-PlatticeDependencyMode=off -PlatticeVersion=<version> -PlatticeMavenUrl=<repository-url>`. Currently `maven.kycraft.cn/maven/releases/` does not yet contain Lattice 1.0.0; rely on whatever repository is actually available for remote mode.
- **CI baseline**: `.github/ci/lattice.lock.json` pins the Lattice source commit used by `KuaYue CI`; nightly builds resolve the default-branch HEAD of `LatticeTeam/Lattice`. Do not edit the lock file to bypass checks unless a task explicitly requires it.

### Files and Content Not to Commit

Keep your working tree clean. Do not commit the following local directories/files:

```text
build/
.gradle/
run/
runs/
doc/local/
manual_test/
```

In addition:

- **Do not commit draft documents or temporary files** (e.g. design drafts, personal notes, temporary `.md`/`.txt` files, debugging scripts, logs, screenshots). Put design notes that should be kept in the appropriate official docs or PR description, and clean up temporary content before committing.
- **Do not commit large binary files** (e.g. large model source files, texture atlases, videos, audio, JARs, log archives). If you need to add assets, discuss the storage location and licensing with maintainers first.

Before committing, check `git status` and `git diff --cached`, and avoid using `git add .` to stage unrelated files.

## Building and Verification

Common commands (see [Build and Distribution](docs/distribution.md) for complete instructions):

```bash
# Build the installable distribution JAR (output: distribution/build/libs/kuayue-<version>.jar)
./gradlew :distribution:assemble

# Start the full client / server
./gradlew :distribution:runClient
./gradlew :distribution:runServer

# Module checks and boundary checks
./gradlew :modules:build:check checkFeatureBoundaries

# Distribution artifact validation and published-JAR startup check
./gradlew :distribution:validatePublishArtifact :distribution:publishedJarCheck

# Client integration test (use xvfb-run -a on headless Linux)
./gradlew :distribution:integrationTest

# In-world device acceptance (when needed)
KUAYUE_DEVICE_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
```

When modifying train packs, also run:

```bash
# Validate a train pack (see the pack skill docs for --require-durable-source)
python3 .agents/skills/kuayue-pack-authoring/scripts/validate_pack.py PACK_ROOT --require-schema --require-durable-source

# Regenerate built-in preset packs and run related tests
./gradlew :modules:train-parts:generateKuaYuePresetPacks
./gradlew :modules:train-parts:test :modules:core:test --console=plain
```

On Windows, replace `./gradlew` with `gradlew.bat` and `python3` with `py -3`.

### CI

- Pushes and PRs trigger `KuaYue CI`; before merging, the required check **`KuaYue CI Required`** must pass.
- CI verifies against the Lattice source commit pinned in `.github/ci/lattice.lock.json`. Do not edit the lock file or bypass checks to make a PR green.
- If you cannot run the full test matrix locally, state in the PR description which commands you actually ran, their results, and what you did not run.

## Code and Resource Conventions

- **Module boundaries**: follow `checkFeatureBoundaries`; tests, `contentTesting`, and GameTest fixtures must not leak into the distribution JAR.
- **Code style**: follow the existing style; add Javadoc when adding or changing public APIs (document contract, parameters, return values, units, and lifecycle/thread restrictions).
- **Resource merging**: duplicate resources are handled during assembly: identical resources are reused, JSON objects are recursively merged, arrays are deduplicated, and conflicting values fail the build. Resolve conflicts instead of bypassing checks.
- **Data and train pack formats**: schemas are versioned. When changing a format, update docs, examples, and built-in preset packs together, and preserve compatibility with old data or clearly document the migration path.
- **License**: code is licensed under MIT and resources under CC BY-SA 4.0 (see `LICENSE` and `LICENSE-RESOURCES`). By contributing, you agree to release your contribution under the corresponding license. Third-party models, textures, sounds, etc. must include source and license attribution; do not submit unauthorized assets.

## Branches, Commits, and Pull Requests

### Branch and Version Rules

- **`main` is the primary development branch**; all day-to-day development and final merges target `main`.
- **New feature branches** use the `feat/` or `dev/` prefix (e.g. `feat/xxx`, `dev/xxx`) and are created from `main`. Fixes and documentation changes may use `fix/xxx` and `docs/xxx`.
- **All stable, alpha, beta, and rc versions are marked with Git tags**; no release branches are created. Maintainers create the specific tags at release time.

### Submission Workflow

1. Fork the repository and create a branch from `main`: use `feat/` or `dev/` for new features, `fix/` for fixes, and `docs/` for documentation.
2. Keep one PR focused on one thing; avoid mixing unrelated changes.
3. Use Conventional Commits for commit messages, for example:
   - `feat(packs): add ...`
   - `fix(build): ...`
   - `ci: ...`
4. If you use a fork, push to your fork and open a PR against the `main` branch of `KuaYueTeam/KuaYue`.
5. Include in the PR description:
   - what changed and why;
   - affected modules/content;
   - verification evidence (commands actually run and their results);
   - screenshots or videos for visual changes;
   - whether train packs, saves, or version dependency ranges are affected.
6. Wait for `KuaYue CI Required` to pass and for maintainer review.

## AI-Assisted Development

AI tools (such as Copilot, Claude, Codex, and OpenCode) are welcome, but contributors are responsible for the final submitted content:

- Before starting, have the AI read this document and the relevant authoritative docs (`docs/distribution.md`, `doc/packs/v1/`, `.agents/skills/kuayue-pack-authoring/`). Do not rely only on the README or model memory.
- **Follow the baseline**: use the Lattice dependency setup declared by the repository (sibling `Lattice` sources or the commit pinned in `.github/ci/lattice.lock.json`); do not upgrade/downgrade Lattice, NeoForge, or Create, and do not modify `neo_version_range`, `create_version_range`, or train pack dependency baselines unless a task explicitly requires it and includes API version evidence.
- **Verify everything**: AI-generated code and resources must be reviewed by a human and actually pass the corresponding build/test/validation commands. Do not submit unverified changes or fabricated results.
- We recommend noting in the PR description that AI assistance was used (tool and scope) to make review easier.
- For train pack authoring, prefer the workflow and validation scripts in `.agents/skills/kuayue-pack-authoring/`.

## Reporting Issues

- For bug reports, use the repository's **Bug Report** issue template and include the KuaYue version (with nightly SHA if applicable), Lattice version, Minecraft / NeoForge / Create / LDLib2 / Ponder versions, other mods or shaders, reproduction steps, and logs.
- For train pack issues, state whether you are using a built-in preset pack or an external pack; attach `kuayue/reports/packs/startup.json` or diagnostic codes if needed.
- For new features or large changes, consider opening an issue to discuss the approach before implementing it.
- Do not paste access tokens, secrets, or other private information in issues.

## License

- Code: MIT, see [LICENSE](LICENSE).
- Resources: CC BY-SA 4.0, see [LICENSE-RESOURCES](LICENSE-RESOURCES).
