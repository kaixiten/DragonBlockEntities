package com.dragonblockentities.entity.roster;

import com.dragonblockentities.entity.DbeEntities;

/**
 * The mob roster: one entry per mob. Registration order defines the entity ids, so only append
 * new entries.
 */
public final class EntityRoster {

    private EntityRoster() {}

    public static void init() {
        DbeEntities.add(DbeGoku.class, DbeGoku.PROFILE);
        DbeEntities.add(DbeVegeta.class, DbeVegeta.PROFILE);
        DbeEntities.add(DbePiccolo.class, DbePiccolo.PROFILE);
        SagaRoster.init();
    }
}
