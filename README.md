# Dragon Block Entities

A Minecraft Forge 1.7.10 mod for animated Dragon Ball fighters, melee combat, companions and ki attacks. The client uses GeckoLib for skeletal animation and LWJGL for the effects.

**[How the ki renderer works](docs/KI-RENDERING.md)** follows a beam from an animated palm to its impact. To go straight to the implementation, start with [DbeChargeRenderer](src/main/java/com/dragonblockentities/client/DbeChargeRenderer.java), [DbeKiWaveRenderer](src/main/java/com/dragonblockentities/client/DbeKiWaveRenderer.java) and [KiStream](src/main/java/com/dragonblockentities/client/KiStream.java).

## What's in this edition

The [roster](models/resources/assets/dragonblockentities/selected.tsv) contains 291 appearances across 54 base registrations and 237 variants, including both masked Bardock forms. Nine shared melee animation banks cover different fighting styles and body shapes. Try these commands in a test world with cheats enabled.

```text
/dbesummon broly
/dbesummon vegeta_ssj
/dbesummon bardock_xv
/dbesummon bardock_xv_ssj
```

This public source edition is smaller than the local preview. It uses an exchange-based combat policy, procedural aura and strike effects, alternative animation templates and Minecraft sound references. It excludes third-party packs, voice recordings, demonstration worlds and private build files. Use a fresh test world and matching client and server builds. A save from a larger roster may contain unavailable fighters.

## Build

Use the Gradle wrapper with JDK 25. The Minecraft toolchain also needs Java 8. The first build needs network access for Gradle, Forge and toolchain dependencies. Provide these development dependencies in the ignored `lib/` directory. The repository does not distribute them.

| File | Purpose |
| --- | --- |
| `JRMCore-v1.3.51.jar` | Dragon Block C core |
| `DragonBlockC-v1.4.85.jar` | Minecraft 1.7.10 combat integration |
| `JBRA-Client-v1.6.52.jar` | Client rendering integration |
| `CustomNPC-Plus-1.11.1.jar` | Development classpath for the optional NPC integration |
| `geckolib-fork-dev.jar` | Deobfuscated development build of [GeckoLib 3 for 1.7.10](https://github.com/Goodbird-git/Geckolib3-1.7.10) |

Build the GeckoLib port separately with its own wrapper and rename the development JAR for the classpath above. Install the corresponding runtime GeckoLib JAR when playing. The build here was checked with the maintainer's local development fork. Compatibility with a fresh upstream build has not been independently tested.

On Windows, open PowerShell in the repository root and run the Gradle wrapper.

```powershell
.\gradlew.bat build
```

On Linux or macOS use `./gradlew build`. The output is in `build/libs/`. Animation data is checked in. To validate it with Node.js 22 or newer, run both commands.

```sh
node tools/animgen/melee-banks.cjs --check
node tools/animgen/generate.mjs --check
```

## Licensing

Original code is [MIT](LICENSE). The [model collection](models/README.md), including the adapted Ninjin Entities models by Hedaox, is [GPLv3](models/LICENSE). See [NOTICE.md](NOTICE.md) for credits, third-party notices and scope.
