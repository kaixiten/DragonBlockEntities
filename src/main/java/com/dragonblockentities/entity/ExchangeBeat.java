package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;

/** Contact sheet for tools/animgen/exchange.cjs. These are presentation beats
 * only. The lock, inputs, damage and release stay on Clash's server clock. */
final class ExchangeBeat {
    private static final ExchangeBeat[] BAR = new ExchangeBeat[24];
    static {
        // tick, player attacking, attacker's left, height, sound, accent
        new ExchangeBeat( 2, true,  false, .78, "jab",        false);
        new ExchangeBeat( 4, true,  true,  .59, "rear",       false);
        new ExchangeBeat( 6, false, false, .76, "hook",       false);
        new ExchangeBeat( 9, true,  false, .80, "roundhouse", true);
        new ExchangeBeat(11, false, true,  .78, "jab",        false);
        new ExchangeBeat(13, false, false, .60, "tap_hook",   false);
        new ExchangeBeat(16, false, true,  .59, "heavy",      true);
        new ExchangeBeat(18, true,  true,  .75, "hook",       false);
        new ExchangeBeat(20, true,  false, .78, "rear",       false);
        new ExchangeBeat(23, false, false, .79, "roundhouse", true);
    }

    final boolean outgoing, left, accent;
    final double height;
    final String sound;

    private ExchangeBeat(int tick, boolean outgoing, boolean left, double height, String sound, boolean accent) {
        this.outgoing = outgoing;
        this.left = left;
        this.accent = accent;
        this.height = height;
        this.sound = sound;
        BAR[tick] = this;
    }

    static void play(EntityLivingBase body, EntityLivingBase player, int age) {
        int t = age % BAR.length;
        ExchangeBeat next = BAR[(t + 1) % BAR.length];
        if (next != null) CombatSounds.exchangeSwing(body, player, next.accent);
        ExchangeBeat hit = BAR[t];
        if (hit != null) DbeKiImpact.exchange(body, player, hit, hit.left ^ (age >= BAR.length));
    }
}
