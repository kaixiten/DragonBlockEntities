package com.dragonblockentities.client;

import com.dragonblockentities.entity.MeleeBank;

/** Visual aliases only. Damage windows and wire identifiers stay with the server. */
final class AppearanceClips {
    private AppearanceClips() {}

    static String bank(MeleeBank set) {
        switch (set) {
            case MODEL: return null;
            case BOXING: return "burst";
            case FOOTWORK: return "kicks";
            case REVERSAL: return "counter";
            case RRMECHA: return "machine";
            default: return set.name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    static boolean isMelee(String name) {
        if (name.startsWith("pair_")) return true;
        switch (name) {
            case "lead_jab": case "cross_punch": case "rush_jabs": case "rush_kick":
            case "push_kick": case "flank_punch": case "combo1": case "combo2":
            case "body_hook": case "burst_hook": case "drive_punch": case "turn_kick":
            case "uppercut": case "power_punch": case "air_hammer": case "low_sweep":
            case "flight_punch": return true;
            default: return false;
        }
    }

    static String resolve(String move, boolean flying) {
        switch (move) {
            case "battle_stance": return flying ? "fly_ready" : "guard";
            case "time_skip": return "dash";
            case "exchange_rival": return "rush_jabs";
            case "exchange_finish": return "power_punch";
            case "blink_reply": case "evade_counter": return "flank_punch";
            case "vanish_kick": return flying ? "rush_kick" : "turn_kick";
            case "evade_left": return flying ? "air_slip_up" : "dodge";
            case "evade_right": return flying ? "air_slip_down" : "angle_step";
            case "evade_advance": return flying ? "air_dash" : "dash_front";
            case "giant_stomp": return "landing";
            case "giant_toss": return "broly_throw";
            case "kaioken_attack": return flying ? "flight_punch" : "drive_punch";
            case "kaioken_kame": return "ki_kame";
            case "ki_absorb": return "absorb";
            case "ki_press_ball": return "ki_ball";
            case "ki_press_throw": return "ki_spiritbomb";
            case "ki_press_loss": case "ki_press_single_loss": case "ki_press_wave_loss":
                return flying ? "fly_brace" : "guard_hit";
            case "ki_press_win": case "ki_press_wave": case "ki_press_wave_win": return "ki_wave";
            case "ki_press_single": case "ki_press_single_win": return "ki_blast";
            case "pair_knee": return "air_knee";
            case "pair_backfist": return "cross_punch";
            case "pair_body_hook": return "body_hook";
            case "pair_low_kick": return "low_sweep";
            case "pair_side_kick": return "push_kick";
            case "pair_finish_kick": return "turn_kick";
            case "pair_finish_drive": return "drive_punch";
            default: return move;
        }
    }
}
