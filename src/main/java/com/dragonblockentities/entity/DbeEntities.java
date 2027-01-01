package com.dragonblockentities.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.dragonblockentities.lib.ModVars;
import cpw.mods.fml.common.Loader;

import cpw.mods.fml.common.registry.EntityRegistry;

/**
 * Registers every mob of the mod with a stable, positional entity id.
 *
 * <p>The legacy mod numbered its mobs by registration order; we keep the same idea but in one
 * explicit list, so ids never drift between builds (world saves and the sandbox command rely on
 * them). The sandbox mob is appended after the roster so roster ids stay untouched.</p>
 */
public final class DbeEntities {

    public static final class Entry {
        public final Class<? extends DbeMobEntity> entityClass;
        public final MobProfile profile;
        final int id;

        Entry(Class<? extends DbeMobEntity> entityClass, MobProfile profile) {
            this.entityClass = entityClass;
            this.profile = profile;
            this.id = nextId++;
        }
    }

    private static final List<Entry> ENTRIES = new ArrayList<Entry>();
    private static final List<Entry> REGISTERED = Collections.unmodifiableList(ENTRIES);
    private static int nextId;
    private static boolean locked = false;

    private DbeEntities() {}

    /** Called by the generated roster and by the sandbox registrations before {@link #register()}. */
    public static void add(Class<? extends DbeMobEntity> entityClass, MobProfile profile) {
        if (locked) throw new IllegalStateException("roster already registered");
        // IDs 100..102 are reserved for ki entities. A duplicate key breaks saves and /dbesummon.
        if (nextId >= 100) throw new IllegalStateException("roster overlaps ki entity ids");
        for (Entry other : ENTRIES) if (other.entityClass == entityClass || other.profile.registryName.equals(profile.registryName))
            throw new IllegalArgumentException("duplicate DBE fighter: " + profile.registryName);
        // Keep the unused slot from the original public registry. Never renumber saved mobs.
        if ("glorio".equals(profile.registryName)) {
            nextId++;
            return;
        }
        MobProfiles.put(profile);
        ENTRIES.add(new Entry(entityClass, profile));
    }

    public static List<Entry> entries() {
        return REGISTERED;
    }

    /** Number of mobs registered so far. */
    public static int size() {
        return ENTRIES.size();
    }

    /** Retain the original registration entry point for external bootstrap code. */
    public static void register() {
        register(Loader.instance().getIndexedModList().get(ModVars.MOD_ID).getMod());
    }

    public static void register(Object owner) {
        if (locked) return;
        locked = true;
        SelectedRoster.validate();
        for (Entry e : ENTRIES) {
            EntityRegistry.registerModEntity(e.entityClass, e.profile.registryName, e.id, owner, 64, 1, true);
        }
        // 气功弹（自己的实体，id 固定 100，别和生物抢）
        EntityRegistry.registerModEntity(DbeKiBlast.class, "ki_blast", 100, owner, 64, 1, true);
        // 气功波（从手上持续喷射的光柱）
        EntityRegistry.registerModEntity(DbeKiWave.class, "ki_wave", 101, owner, 96, 1, true);
        EntityRegistry.registerModEntity(DbeKiImpact.class, "ki_impact", 102, owner, 96, 20, false);
        EntityRegistry.registerModEntity(SelectedFighter.class, "selected_fighter", 103, owner, 64, 1, true);
        EntityRegistry.registerModEntity(DbeKiIntake.class, "ki_intake", 104, owner, 96, 20, false);
        EntityRegistry.registerModEntity(DbeHammer.class, "returning_hammer", 105, owner, 96, 1, false);
        com.dragonblockentities.lib.DbeLog.info("registered " + ENTRIES.size() + " mobs + ki_blast");
    }
}
