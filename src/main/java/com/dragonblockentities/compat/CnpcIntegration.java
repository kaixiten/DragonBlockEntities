package com.dragonblockentities.compat;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.lib.DbeLog;
import cpw.mods.fml.common.Loader;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.DamageSource;
import net.minecraft.util.Vec3;

/** The only combat-facing entry point. Its signatures never mention optional mod classes. */
public final class CnpcIntegration {
    private CnpcIntegration() {}

    /** Fill the existing collision record directly, including expanding laser geometry. */
    public interface Ray {
        void setRay(Vec3 origin, Vec3 end, Vec3 direction, double reach, double step, double limit);
    }

    @FunctionalInterface
    public interface ProjectileFactory<T extends Ray> {
        T create(Entity shot, EntityLivingBase owner, int kind, float size, float power, int color);
    }

    /** No-op until the optional adapter has been bound in postInit. */
    public static class Hooks {
        public DbeMobEntity combatModel(EntityLivingBase target) { return null; }
        public boolean hasFlight(EntityLivingBase target) { return false; }
        public boolean heavyHit(Entity source) { return false; }
        public Runnable ability(EntityPlayerMP player, DamageSource impact) { return null; }
        public boolean attack(Entity shot) { return false; }
        public Entity owner(Entity shot) { return null; }
        public <T extends Ray> T projectile(Entity shot, ProjectileFactory<T> factory) { return null; }
    }

    private static volatile Hooks active = new Hooks();
    static void install(Hooks hooks) { active = hooks; }
    public static Hooks hooks() { return active; }

    public static boolean isHeavyHitCaster(Entity entity) {
        return entity != null && active.heavyHit(entity);
    }

    public static void init() {
        if (!Loader.isModLoaded("customnpcs")) return;
        try {
            Class.forName("com.dragonblockentities.compat.CnpcEvents")
                .getMethod("register")
                .invoke(null);
        } catch (ReflectiveOperationException | LinkageError | SecurityException t) {
            DbeLog.warn("CustomNPC+ integration unavailable", t);
        }
    }
}
