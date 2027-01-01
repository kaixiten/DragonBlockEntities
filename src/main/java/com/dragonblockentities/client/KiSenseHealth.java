package com.dragonblockentities.client;

import JinRyuu.JRMCore.JRMCoreH;
import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.entity.Entity;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;

/** Only the actual DBE creature or the NPC+ host currently being drawn owns this overlay. */
public final class KiSenseHealth {
    private static RenderLivingEvent.Post host;
    private KiSenseHealth() {}

    public static void postHost(RenderLivingEvent.Post event) {
        RenderLivingEvent.Post previous = host;
        host = event;
        try {
            MinecraftForge.EVENT_BUS.post(event);
        } finally {
            host = previous;
        }
    }

    private static boolean owns(RenderLivingEvent.Post event) {
        return event == host || event.entity instanceof DbeMobEntity;
    }

    public static boolean wide(RenderLivingEvent.Post event) {
        return owns(event) && event.entity.getMaxHealth() >= 0x1.0p31f;
    }

    public static long sensedPower(Entity subject, RenderLivingEvent.Post event) {
        if (subject != event.entity || !owns(event)) return JRMCoreH.bpc(subject);
        // JRMCore 1.3.51 computes 10+4+6+10+5 units as int, then widens.
        // A negative result is clipped to 2 and DBC suppresses the entire bar.
        // Keep JRMCore in charge whenever the original arithmetic is safe.
        float health = event.entity.getMaxHealth();
        // statInc is rounded to one decimal, so the minimum positive divisor is 0.1.
        if (health < (Integer.MAX_VALUE / 35L) * .1F) return JRMCoreH.bpc(subject);
        float per = JRMCoreH.statInc(1, 2, 1, 0, 0, 0F);
        if (!(per > 0)) return JRMCoreH.bpc(subject);
        long units = (long)(health / per);
        if (units <= Integer.MAX_VALUE / 35L) return JRMCoreH.bpc(subject);
        if (units > Long.MAX_VALUE / 35L) return Long.MAX_VALUE;
        long raw = units * 35L;
        if (JRMCoreH.BPMode != 1) return raw;
        return raw > 0xffffffffL ? Long.MAX_VALUE : raw * (raw / 2L);
    }
}
