<div style="text-align: center; padding-top:30px;padding-bottom: 0;">
<img alt="logo.png" src="assets/mod_logo.png" style="width: 300px"/>
</div>

<div style="text-align: center;">

[![MIT License](https://img.shields.io/badge/License-MIT-blue)](./LICENSE)
[![Resources License](https://img.shields.io/badge/Resources%20License-CC%20BY--SA%204.0-lightgrey)](./LICENSE-RESOURCES)
![Minecraft Version](https://img.shields.io/badge/Minecraft-1.21.1-success)
![Mod Loader NeoForge](https://img.shields.io/badge/Loader-NeoForge-red)
![Create](https://img.shields.io/badge/Create-6.0.x-orange)

[![GitHub Issues](https://img.shields.io/github/issues/KuaYueTeam/KuaYue?label=Issues)](https://github.com/KuaYueTeam/KuaYue/issues)
[![KuaYue CI](https://img.shields.io/github/actions/workflow/status/KuaYueTeam/KuaYue/ci.yml?label=KuaYue%20CI&logo=githubactions)](https://github.com/KuaYueTeam/KuaYue/actions)
[![Website](https://img.shields.io/badge/Website-www.kycraft.cn-blue)](https://www.kycraft.cn/)
[![Maven](https://img.shields.io/badge/Artifacts-maven.kycraft.cn-blue)](https://maven.kycraft.cn/)

<hr/>

</div>

[English](README.en.md) | [简体中文](README.md)

## Introduction

KuaYue 2.0 is a Chinese railway-styled mod for Minecraft 1.21.1, NeoForge, and Create 6.0, and the successor to KuaYue 1.0 (NeoKuaYue).

As an expansion for Create's train system, KuaYue adds locomotives, passenger coaches, freight wagons, bogies, overhead line infrastructure, and station facilities from Chinese railway history, both in service and retired, and provides expanded systems for signalling, interlocking, driving, scheduling, tech tree, signage, train coupling, provisions, and UI on top of a data-driven train pack system.

KuaYue 2.0 uses a brand-new train pack system: train packs and vehicle parts are organized and loaded in a data-driven way, with both built-in preset packs and externally installed packs supported.

## Links

- [KuaYue Website](https://www.kycraft.cn/)
- [Lattice Documentation](https://lib.kycraft.cn/) (the rendering, modelling, data-driven and Create integration library used by 2.0)
- [Artifact and Nightly Repository](https://maven.kycraft.cn/)
- [Build and Distribution Guide](docs/distribution.md)
- [Train Pack Guide](doc/packs/v1/GUIDE.md) · [Train Pack Authoring](doc/packs/v1/AUTHORING.md)
- [Contributing Guide](CONTRIBUTING.en.md)

## Requirements

| Component | Version |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.181+ (build baseline 21.1.268) |
| Create | 6.0.10+ (build baseline 6.0.10-280) |
| Lattice | 1.0.0+ |
| LDLib2 | 2.2.19+ |
| Ponder / Flywheel / Registrate | 1.0.82 / 1.0.6 / MC1.21-1.3.0+67 |
| Java | 21 |

Versions above are subject to `gradle.properties` and the published mod metadata. Installing 2.0 also requires the corresponding Lattice, Create, LDLib2 and other dependency mods.

## Downloads and Building

- **Nightly builds**: built on a schedule by GitHub Actions and published to [maven.kycraft.cn/maven/nightly/](https://maven.kycraft.cn/maven/nightly/), together with the matching Lattice artifacts.
- **Versioned releases**: stable, alpha, beta, and rc versions are marked with Git tags and published to the [artifact repository](https://maven.kycraft.cn/) according to their release channel (`releases` / `snapshots`). KuaYue 2.0 is still under active development; for available versions, check the artifact repository and GitHub Actions.
- **Building from source**:

```bash
# Build the installable distribution JAR (output: distribution/build/libs/kuayue-<version>.jar)
./gradlew :distribution:assemble

# Start the development client
./gradlew :distribution:runClient
```

See the [Build and Distribution Guide](docs/distribution.md) for the complete build, test, and release instructions.

## Progress

KuaYue 2.0 is under active development. The repository currently contains the `core`, `train-parts`, `signal`, `interlocking`, `driving`, `scheduling`, `tech-tree`, `signage`, `coupling`, `provisions`, `ui`, and `update` modules, along with the data-driven train pack system. For current progress, refer to the repository code and GitHub Issues.

## Development Team

KuaYueTeam and all contributors.

## Special Thanks

Thanks to everyone who has contributed to KuaYue, and to the upstream projects and communities including Lattice, Create, LDLib2, Ponder, and Flywheel.

![Contributors](https://contrib.rocks/image?repo=KuaYueTeam/KuaYue)

## License

Code in this project is licensed under the MIT License. See [LICENSE](./LICENSE).

Art assets and recipe files in this project are licensed under CC BY-SA 4.0. See [LICENSE-RESOURCES](./LICENSE-RESOURCES). When using this mod to create videos or other content, please credit the mod in a prominent place (such as the video itself, description, or comments; for standalone games or software, place it in the open-source/license section and at the bottom of the README). Linking to the GitHub repository is recommended.

[Creative Commons Attribution-ShareAlike 4.0 International License][cc-by-sa].

[![CC BY-SA 4.0](https://licensebuttons.net/l/by-sa/4.0/88x31.png)](./LICENSE-RESOURCES)

[cc-by-sa]: https://creativecommons.org/licenses/by-sa/4.0/
