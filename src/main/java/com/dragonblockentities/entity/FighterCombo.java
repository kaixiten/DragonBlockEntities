package com.dragonblockentities.entity;

import net.minecraft.entity.player.EntityPlayer;

/**
 * An exchange has one opener, two reply gaps and exactly one finisher.
 * Choose on confirmed contact, not while probing whether a move can start.
 * All clips share a guard pose and the same authored contact frame.
 */
enum FighterCombo {
    INSIDE("pair_straights", "pair_hook_cross", "pair_knee",
           "pair_body_hook", "pair_roundhouse", "pair_backfist", "pair_power", "pair_low_kick",
           "pair_hook_cross", "pair_body_hook", "pair_launch"),
    FLANK("pair_straights", "pair_hook_cross", "pair_low_kick",
          "pair_backfist", "pair_side_kick", "pair_body_hook", "pair_power", "pair_knee",
          "pair_roundhouse", "pair_straights", "pair_finish_drive"),
    PRESSURE("pair_straights", "pair_hook_cross", "pair_roundhouse",
             "pair_power", "pair_low_kick", "pair_backfist", "pair_knee", "pair_body_hook",
             "pair_straights", "pair_power", "pair_finish_kick"),
    COUNTER("pair_straights", "pair_hook_cross", "pair_body_hook",
            "pair_low_kick", "pair_power", "pair_knee", "pair_straights", "pair_side_kick",
            "pair_backfist", "pair_hook_cross", "pair_launch"),
    AIR("pair_straights", "pair_hook_cross", "pair_side_kick",
        "pair_knee", "pair_power", "pair_roundhouse", "pair_body_hook", "pair_backfist",
        "pair_hook_cross", "pair_knee", "pair_finish_drive"),
    AIR_TURN("pair_straights", "pair_hook_cross", "pair_knee",
             "pair_side_kick", "pair_backfist", "pair_body_hook", "pair_power", "pair_roundhouse",
             "pair_straights", "pair_hook_cross", "pair_finish_kick");

    static final int LENGTH = 11;
    private final String[] strikes;

    FighterCombo(String... strikes) { this.strikes = strikes; }

    String move(int index) { return index < strikes.length ? strikes[index] : null; }

    static boolean finisher(String move) {
        return "pair_launch".equals(move) || "pair_finish_kick".equals(move) || "pair_finish_drive".equals(move);
    }

    static boolean kick(String move) {
        return "pair_roundhouse".equals(move) || "pair_low_kick".equals(move) || "pair_knee".equals(move)
                || "pair_side_kick".equals(move) || "pair_finish_kick".equals(move) || "pair_finish_drive".equals(move);
    }

    static float contactHeight(String move) {
        if ("pair_low_kick".equals(move)) return .32F;
        if ("pair_knee".equals(move) || "pair_body_hook".equals(move)) return .55F;
        if ("pair_side_kick".equals(move) || "pair_finish_drive".equals(move)) return .61F;
        if ("pair_finish_kick".equals(move) || "pair_backfist".equals(move)) return .82F;
        return .75F;
    }

    static FighterCombo choose(DbeMobEntity mob, EntityPlayer p, FighterCombo previous) {
        if (mob.air.active() || AerialCombat.playerFlying(p)) return previous == AIR ? AIR_TURN : AIR;
        SelectedRoster.Look look = SelectedRoster.get(mob.currentModelKey());
        MeleeBank bank = look == null ? MeleeBank.MODEL : look.meleeBank;
        if (mob.mind.underPressure() || mob.getHealth() < mob.getMaxHealth() * .35F
                || bank == MeleeBank.COUNTER || bank == MeleeBank.REVERSAL)
            return previous == COUNTER ? INSIDE : COUNTER;
        if (mob.ki.amount() >= 3 * CombatKi.BAR || bank == MeleeBank.BURST || bank == MeleeBank.HEAVY)
            return previous == PRESSURE ? FLANK : PRESSURE;
        if (bank == MeleeBank.KICKS || bank == MeleeBank.FOOTWORK || mob.getDistanceToEntity(p) > 1.36)
            return previous == FLANK ? COUNTER : FLANK;
        return previous == INSIDE ? FLANK : INSIDE;
    }
}
