# Model collection

The files in this directory are covered by [GPLv3](LICENSE). Credits to Hedaox for the Ninjin Entities models. See [project notices](../NOTICE.md) for changes and attribution.

[The roster](resources/assets/dragonblockentities/selected.tsv) lists one appearance per row. The first column is the summon key. The final column identifies the source for each model.

* `legacy/` identifies models adapted from Ninjin Entities. Geometry and bone pivots are editable in [geo](resources/assets/dragonblockentities/geo). The model names match the texture filenames.
* `studio/` identifies the two masked Bardock forms contributed by kaixiten. Their animation bank uses new combat poses. The 2024 clips were visual references.
* `jinryuudragonbc:` points to a skin supplied by the user's installed Dragon Block C. The six corresponding bipeds use a generic articulated rig. Those skins are not bundled here.

Run `node tools/animgen/melee-banks.cjs` followed by `node tools/animgen/generate.mjs` from the repository root to regenerate the animation files. Use `--check` on each command to verify the checked-in files without editing them.

Run `./gradlew verifyPublicRoster` to check the public IDs, base and variant lists, rig mappings and texture sizes. The check also runs with the standard build. DBC supplies six of the skins at runtime.
