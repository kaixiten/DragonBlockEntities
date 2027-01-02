# Dragon Block Entities 0.1.1

[简体中文](README.zh-CN.md) · [Fighter roster](models/resources/assets/dragonblockentities/selected.tsv) · [Ki rendering](docs/KI-RENDERING.md)

Dragon Block Entities (DBE) adds fighters, recruitable companions and ki attacks to Dragon Block C on **Minecraft Forge 1.7.10**. The public roster covers 100 characters and 291 appearances. You can recruit 30 characters as the story progresses.

## Play

Open the Dragon Block C character screen and click **DB** to browse the fighter atlas. Use the arrow keys to change eras and outfits. **Recruit** shows the requirements for the selected fighter. Shift-click **DB** to manage up to four companions. You can also bind **Fighter atlas** in Controls.

NPCs can fight on the ground and in the air, guard, counter, throw, pursue and charge ki. Some fighters can link eleven hits and launch their opponent. The original public animation banks supply the poses for each hit. The counter gauge follows the DBC status bars.

With command permission, use `/dbesummon broly` for a single opponent or `/dbesquad raid goku_ssj piccolo` for a team. Use `/dbesquad status raid` to check the team and `/dbesquad dismiss raid` to remove it. Server console summons appear near world spawn.

## Requirements

| Mod | Client | Dedicated server |
| --- | --- | --- |
| Dragon Block Entities 0.1.1 | Required | Required |
| JRMCore 1.3.51 | Required | Required |
| Dragon Block C 1.4.85 | Required | Required |
| JBRA Client 1.6.52 | Required | Omit |
| CustomNPC+ 1.11.1 | Optional | Optional |
| UniMixins 0.3.1 | Optional | Optional |

CustomNPC+ enables DBE models, animations and combat AI on custom NPCs. UniMixins improves ki sensing and small hits on high-health targets, and supports NPC+ guard calculations. DBE includes its own GeckoLib runtime. Keep standalone GeckoLib if another mod requires it.

Install matching DBE builds on both sides. Back up your world before changing editions. This source tree uses the public models, textures, animation banks and Minecraft sound references. Saves made with a larger roster may reference unavailable fighters. The separate player combat mod and voice packs are excluded.

## Build

Use JDK 25 for Gradle and a Java 8 toolchain for Minecraft. The first build needs network access. Supply all five dependency files in the ignored `lib/` directory, including the two optional integrations.

```text
lib/JRMCore-v1.3.51.jar
lib/DragonBlockC-v1.4.85.jar
lib/JBRA-Client-v1.6.52.jar
lib/CustomNPC-Plus-1.11.1.jar
lib/+unimixins-all-1.7.10-0.3.1.jar
```

In the repository root, run `.\gradlew.bat build` in PowerShell or `./gradlew build` on Linux or macOS. Install `build/libs/dragonblockentities-0.1.1.jar`. The `-dev` and `-sources` files are for development.

Gradle checks the public roster, geometry, textures and embedded animation runtime. To verify the checked-in animation banks with Node.js 22 or newer, run both commands.

```sh
node tools/animgen/melee-banks.cjs --check
node tools/animgen/generate.mjs --check
```

## Licensing

Original code is [MIT](LICENSE). The [model collection](models/README.md), including the adapted Ninjin Entities models by Hedaox, is [GPLv3](models/LICENSE). See [NOTICE.md](NOTICE.md) for credits, third-party notices and scope.
