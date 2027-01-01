package com.dragonblockentities.entity;

import java.util.WeakHashMap;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;

/** Server-side history of confirmed melee contacts. Ki locks do not consult this gate. */
final class RushGate {
    static final int WINDOW = 8 * 20;
    static final int COOLDOWN = 20 * 20;
    private static final String UNTIL = "DBE_RushUntil";
    // Values must not retain the player, NPC, or world after logout.
    private static final WeakHashMap<EntityPlayerMP, RushGate> recent = new WeakHashMap<>();
    private int opponent;
    private long first = -1, second = -1, third = -1, dealt = -1, taken = -1;

    private static long now() {
        // Monotonic game time shared by all dimensions. /time set changes only daytime.
        return MinecraftServer.getServer().worldServerForDimension(0).getTotalWorldTime();
    }

    private static long until(EntityPlayerMP p) {
        return p.getEntityData().getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG).getLong(UNTIL);
    }

    static void hit(EntityPlayerMP p, DbeMobEntity mob, boolean outgoing) {
        long tick = now();
        if (tick < until(p)) return;
        EntityLivingBase body = mob.combatHost == null ? mob : mob.combatHost;
        RushGate history = recent.get(p);
        if (history == null || history.opponent != body.getEntityId()) {
            history = new RushGate();
            history.opponent = body.getEntityId();
            recent.put(p, history);
        }
        history.first = history.second;
        history.second = history.third;
        history.third = tick;
        if (outgoing) history.dealt = tick;
        else history.taken = tick;
    }

    static boolean ready(EntityPlayerMP p, EntityLivingBase target) {
        RushGate history = recent.get(p);
        if (history == null || history.opponent != target.getEntityId()) return false;
        long tick = now();
        long earliest = Math.max(0, tick - WINDOW);
        return tick >= until(p) && history.first >= earliest
                && history.dealt >= earliest && history.taken >= earliest;
    }

    static void lock(EntityPlayerMP p) {
        recent.remove(p);
        NBTTagCompound data = p.getEntityData();
        NBTTagCompound saved = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        saved.setLong(UNTIL, now() + COOLDOWN);
        data.setTag(EntityPlayer.PERSISTED_NBT_TAG, saved);
    }
}
