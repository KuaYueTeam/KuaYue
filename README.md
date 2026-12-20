# KuaYue

正式构建与开发运行入口为 `distribution`，使用方法见 [构建与分发](docs/distribution.md)。

Installation information
=======

This template repository can be directly cloned to get you started with a new
mod. Simply create a new repository cloned from this one, by following the
instructions provided by [GitHub](https://docs.github.com/en/repositories/creating-and-managing-repositories/creating-a-repository-from-a-template).

Once you have your clone, simply open the repository in the IDE of your choice. The usual recommendation for an IDE is either IntelliJ IDEA or Eclipse.

If at any point you are missing libraries in your IDE, or you've run into problems you can
run `gradlew --refresh-dependencies` to refresh the local cache. `gradlew clean` to reset everything 
{this does not affect your code} and then start the process again.

Mapping Names:
============
By default, the MDK is configured to use the official mapping names from Mojang for methods and fields 
in the Minecraft codebase. These names are covered by a specific license. All modders should be aware of this
license. For the latest license text, refer to the mapping file itself, or the reference copy here:
https://github.com/NeoForged/NeoForm/blob/main/Mojang.md

Additional Resources: 
==========
Community Documentation: https://docs.neoforged.net/  
NeoForged Discord: https://discord.neoforged.net/

Build, Preview, Test & Publish (`:modules:build`)
=================================================
`:modules:build` is the single aggregate project for full-mod development, verification, and Maven publication.

- **Full-mod preview client**: `./gradlew :modules:build:runClient`
- **Build & verify installable JAR** (runs all integrated module checks and JAR validation): `./gradlew :modules:build:build`
- **Combined headless integration test**: `./gradlew :modules:build:integrationTest`
- **Inspect publication policy**: `./gradlew :distribution:printPublicationPolicy -PkuayueChannel=alpha -PkuayueSerial=1`
- **Write nightly publication plan**: `./gradlew :distribution:writeNightlyPlan -PkuayueChannel=nightly -PkuayueSourceSha=<40-char KuaYue SHA> -PkuayueLatticeSourceSha=<40-char Lattice SHA> -PkuayueBuildId=<KuaYue SHA> -PkuayueNightlyPlanFile=build/nightly-plan.json`
- **Publish to local Maven** (for verification): `./gradlew :modules:build:publishToMavenLocal -PkuayueChannel=alpha -PkuayueSerial=1`
- **Publish to channel Maven repository** (`nightly`, `alpha`, `beta`, `rc`, `internal`, `release`):
  - Local staging: `./gradlew :modules:build:publish -PkuayueChannel=alpha -PkuayueSerial=1 -PkuayueStagingDir=modules/build/build/staging-repo`
  - Remote Reposilite (requires `KUAYUE_MAVEN_USERNAME` and `KUAYUE_MAVEN_PASSWORD`): `./gradlew :modules:build:publish -PkuayueChannel=release`
  - Repository slugs follow Lattice: `nightly -> https://maven.kycraft.cn/maven/nightly/`, `alpha/beta/rc -> .../maven/snapshots/`, `internal -> .../maven/internal/`, `release -> .../maven/releases/`.
