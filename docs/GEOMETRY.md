# Coordinate maths: legacy ModelBase -> GeckoLib Bedrock geometry

This is the reference for `tools/modelconv/convert.cjs`. Everything here was derived from the
GeckoLib source and then verified numerically and in game.

## 1. Two model spaces

**Minecraft 1.7.10 (`ModelBase` / `ModelRenderer`)**

* +Y points *down*; a biped's feet are at `y = 24`, the head top at `y = -8`.
* `ModelRenderer.render()` does `T(pivot) * Rz * Ry * Rx` and then draws its `cubeList`; the cube
  coordinates are therefore **local to the bone pivot**.
* The living entity renderer applies `rotate(180 - yaw)`, then `scale(-1,-1,1)`, then
  `translate(0, -1.5, 0)`.

**GeckoLib (Bedrock geometry, `format_version 1.12.0`)**

* +Y points *up*, feet at `y = 0`.
* `GeoBuilder.constructBone()` maps the JSON into its internal frame:
  `pivot = (-x, y, z)`, `rotation = (-rx, -ry, rz)` (degrees -> radians).
* `GeoCube.createFromPojoCube()` maps a cube as `origin = (-(x + w)/16, y/16, z/16)`,
  `size = (w, h, d)/16` - i.e. cube origins are **in model space**, and the bone transform is
  `T(pivot) * R * S * T(-pivot)`.
* The renderer applies only `rotate(180 - yaw)`.

## 2. The mapping

Composing the two pipelines gives, for every bone and cube of the legacy model:

```
pivot_bedrock  = ( px,            24 - py,               pz )
rotation_bedrock = ( rx_degrees,  ry_degrees,           rz_degrees )      // unchanged!
origin_bedrock = ( px + bx,       24 - (py + by + h),   pz + bz )
size_bedrock   = ( w, h, d )
uv_bedrock     = [ u, v ]              inflate_bedrock = delta (px)
mirror_bedrock = renderer.mirror (or the 11th ModelBox argument)
```

Notes

* `texture_width/height` come from the model's `textureWidth/textureHeight` **fields**, never from the
  PNG size. The legacy HD skins are exact x16/x20 supersamples of that UV grid; using the PNG size
  would multiply every UV coordinate by 16.
* Rotation values must **not** be negated: the X mirror lives in GeckoLib's loader. Negating X/Y
  (the intuitive "because Y is flipped" choice) breaks every rotated bone - proven by
  `tools/modelconv/synthtest.cjs`.
* Cube coordinates are converted through the *absolute* model position (`pivot + local`), because
  Bedrock cube origins are absolute while Minecraft's are pivot relative.

## 3. Verification

| Check | Result |
|---|---|
| Hand computed single-bone case (`synthtest.cjs`: pivot (0,10,0), rotation X = +90 deg) | vanilla and GeckoLib both place the cube centre at `(-2,15,1)`; delta **0.0000** |
| Point-cloud comparison (`simulate.cjs`) on Android 13 / Misokatsun | hausdorff **0.0000 px** |
| Blockbench ground truth (`validate.cjs`, the user's own `.bbmodel` + its Java export) | ModelAndroid13 bounding box delta **0.005 px** |
| In game | 34 mobs rendered with correct proportions, ground contact, textures, animations and transformations |

## 4. Legacy placement hack

The legacy models scale themselves at render time and then apply
`glTranslatef(0, -1.04 + 5.5 / (1 + (scale/0.45)^1.88), 0)`, a Blockbench "shrink to ground" fudge that
keeps the feet on the floor for any scale. We reproduce the *effect* instead: the converter stores
each model's lowest geometry (`rigmap.json: minY`) and `DbeGeoRenderer.renderEarly` offsets by
`-minY/16 * scaleY`, which is equivalent for the legacy models and also fixes the ones that floated.

## 5. Known exceptions

| Model | Why | Handling |
|---|---|---|
| `ModelKeflaNinjin` | builds several forms from an `if` block; unused by any mob | first branch parsed, mob excluded |
| `ModelNPCNormalScale`, `ModelNPCNormalArmor` | proxy classes over DBC's own model, zero cubes | mobs using them need a dedicated model (see ROADMAP) |
| `ModelPiccolo2/3` | Techne style (`addBox` + `setRotateAngle`) | supported by the parser; `piccolo` uses `piccolo2` |
| `ModelGeneral1/2/3`, `ModelGeneralSsj4` | 250-400 bones (all hair variants in one model, 100-150 kB geo) | converted as-is; candidates for splitting |
