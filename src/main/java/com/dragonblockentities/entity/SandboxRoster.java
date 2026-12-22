package com.dragonblockentities.entity;

/**
 * Always-on registration of the sandbox mob, independent of the real roster. It is what
 * {@code /dbemodel} spawns, so a new model can be reviewed in game without generating a mob class
 * for it.
 */
public final class SandboxRoster {

    private SandboxRoster() {}

    public static void init() {
        DbeEntities.add(DbeTestEntity.class, DbeTestEntity.FALLBACK);
    }
}
