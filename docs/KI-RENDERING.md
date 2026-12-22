# How the ki effects work

I draw the effects in Java with LWJGL and OpenGL inside Minecraft's Forge 1.7.10 renderer. GeckoLib animates the fighters. The mod uses those poses to attach the charge to a hand, then draws the beam, blast, trail and impact with shared rendering code. There's no extra VFX engine to install.

## Follow a beam from the palm to the wall

1. **Choose the attack.** [SkillRegistry](../src/main/java/com/dragonblockentities/skill/SkillRegistry.java) holds the skill definitions. [SkillExecutor](../src/main/java/com/dragonblockentities/entity/SkillExecutor.java) runs the cast and release on the server. The client can change the beam's appearance without changing the damage calculation.
2. **Find the hand.** [DbeGeoRenderer](../src/main/java/com/dragonblockentities/client/DbeGeoRenderer.java) visits each animated bone. GeckoLib uses a software matrix stack for those transforms. [DbeChargeRenderer](../src/main/java/com/dragonblockentities/client/DbeChargeRenderer.java) samples the hand while its transform is still on that stack. Reading the matrix after the bone has been popped would give the parent's position. A two-handed effect can use the midpoint between both palms.
3. **Build the light.** [KiOrbCard](../src/main/java/com/dragonblockentities/client/KiOrbCard.java) draws radial bands of color. [KiLight](../src/main/java/com/dragonblockentities/client/KiLight.java) adds a soft, camera-facing glow. An intense center and a broader, lower-opacity halo give the effect a bright edge without requiring a full-screen bloom pass.
4. **Draw the beam.** [DbeKiWave](../src/main/java/com/dragonblockentities/entity/DbeKiWave.java) provides the beam's path and contact distance. [DbeKiWaveRenderer](../src/main/java/com/dragonblockentities/client/DbeKiWaveRenderer.java) interpolates the origin and length between game ticks. [KiStream](../src/main/java/com/dragonblockentities/client/KiStream.java) samples the path and builds camera-facing strips. Color and opacity vary from the center to the edge. [KiWaveFx](../src/main/java/com/dragonblockentities/client/KiWaveFx.java) shapes the leading end. [KiWaveExit](../src/main/java/com/dragonblockentities/client/KiWaveExit.java) controls how the beam collapses.
5. **Show the hit.** [DbeKiImpact](../src/main/java/com/dragonblockentities/entity/DbeKiImpact.java) represents a short-lived impact. [The impact renderer](../src/main/java/com/dragonblockentities/client/DbeKiImpactRenderer.java) draws the burst separately so it can finish after the projectile has disappeared.

## Why a trail stays the same length at different frame rates

[The blast renderer](../src/main/java/com/dragonblockentities/client/DbeKiBlastRenderer.java) keeps a [16-point history](../src/main/java/com/dragonblockentities/client/KiOrbTrail.java) in world space for each projectile. Repeated draws during one tick update the tip. Recording a point on every rendered frame would give faster machines shorter trails.

## Sharing the renderer with Minecraft

[KiRenderState](../src/main/java/com/dragonblockentities/client/KiRenderState.java) sets up a full-bright pass. Depth testing stays on so terrain can hide a beam. Transparent layers start with depth writes off. Closing the scope restores the previous OpenGL attributes, model matrix and lightmap coordinates.

To experiment, start with the radii and weights in `KiLight` and test with a wall behind the target. For a new shape, inspect the `Kind` branches in `KiStream`. For timing, compare the skill's cast ticks with the release pose.
