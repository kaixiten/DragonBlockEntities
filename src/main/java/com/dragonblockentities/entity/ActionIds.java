package com.dragonblockentities.entity;

import java.util.HashMap;
import java.util.Map;

/**
 * Stable action IDs used by native entities and NPC+ drivers. Index zero means no action.
 * Append new names only. Retired wire positions must stay empty.
 */
final class ActionIds {
    private ActionIds() {}

    private static final String[] NAMES = {
        "ki_wave", "punch_r", "combo1", "combo2", "combo3", "dodge", "dash", "aura_burst", "hurt", "death",
        "ki_spiritbomb", "absorb", "dash_front", "landing", "evasion_back",
        "ki_kame", "ki_bigbang", "ki_barrage", "ki_kienzan", "ki_special_beam",
        "hit_left", "hit_right", "hit_heavy", "stagger", "recover", "guard",
        "ki_focus", "power_punch", "push_kick", "uppercut", "rush_jabs", "rush_kick", "guard_hit", "air_retreat",
        "hit_back", "hit_flank_l", "hit_flank_r", "hit_wall", "hit_floor",
        "air_slip_up", "air_slip_down", "air_recover",
        "body_hook", "turn_kick", "lift_dash", "air_hammer", "cross_punch",
        "low_sweep", null, "air_knee", "angle_step", "ki_snap", "drive_punch", // retired slot kept for packet IDs
        "burst_hook", "flight_punch", "flank_dash", "flank_punch",
        "ki_galick", "ki_finalflash", "ki_masenko", "ki_focus_cannon", "lead_jab",
        "pair_straights", "pair_hook_cross", "pair_roundhouse", "pair_power", "pair_launch",
        "grab", "grabbed", "ki_ball", "ki_kikoho", "ki_burning", "ki_laser",
        "broly_catch", "broly_carry", "broly_slam", "broly_throw", "broly_windup", "giant_stomp", "giant_toss",
        "kaioken_attack", "kaioken_kame", null, "evade_left", "evade_right", "evade_counter", "evade_advance",
        "exchange_rival", "exchange_finish",
        "ki_press_throw", "ki_press_ball", "ki_press_wave", "ki_press_win", "ki_press_loss",
        "ki_press_single", "ki_press_single_win", "ki_press_single_loss", "ki_press_wave_win", "ki_press_wave_loss", "vanish_kick",
        FighterForms.RELEASE, // lock only, no GeckoLib charge clip
        "ki_absorb",
        // Keep all historical wire IDs in place.
        "pair_knee", "pair_low_kick", "pair_side_kick", "pair_backfist", "pair_body_hook",
        "pair_finish_kick", "pair_finish_drive", DbeHammer.THROW, DbeHammer.CATCH, TimeSkip.ACTION, WolfFang.ACTION, KiBarrier.ACTION, "ki_rain"
    };

    private static final Map<String, Integer> IDS = index();

    private static Map<String, Integer> index() {
        if (NAMES.length > 0xffff) throw new IllegalStateException("Action ID overflow");
        Map<String, Integer> index = new HashMap<>(NAMES.length * 2);
        for (int i = 0; i < NAMES.length; i++) {
            String name = NAMES[i];
            if (name == null) continue;
            if (name.isEmpty() || index.put(name, i + 1) != null)
                throw new IllegalStateException("Empty or duplicate DBE action " + name + " at " + (i + 1));
        }
        return index;
    }

    static int id(String name) {
        Integer value = IDS.get(name);
        return value == null ? 0 : value;
    }

    static String name(int id) {
        return id > 0 && id <= NAMES.length ? NAMES[id - 1] : null;
    }
}
