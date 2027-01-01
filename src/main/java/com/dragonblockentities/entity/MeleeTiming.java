package com.dragonblockentities.entity;

/** Map authored frames (20 ticks/s) to both server contacts and client playback. */
enum MeleeTiming {
    FIGHTER(7), STANDARD(10), SPIN(15), PURPLE_MECHA(15);

    final int interval;
    final int lead, hit;

    MeleeTiming(int interval) {
        this.interval = interval;
        lead = ticks(2);
        hit = ticks(7);
    }

    int ticks(int normal) {
        return (normal * interval + 5) / 10;
    }

    int duration(String move, int normal) {
        // The extra tick on linked pairs lets the next action replace the
        // last one without the controller dropping back to idle.
        return move.startsWith("pair_") && normal == 11 ? interval + 1 : ticks(normal);
    }

    double playback() { return 10.0D / interval; }

    static boolean basic(String move) {
        return move != null && (move.startsWith("pair_") || "lead_jab".equals(move) || "cross_punch".equals(move)
            || "rush_jabs".equals(move) || "rush_kick".equals(move) || "push_kick".equals(move));
    }

    // Only the linked ground kick makes a full turn. The eighth air hit
    // shares the finisher name, and unlinked attacks keep their own clock.
    static MeleeTiming forBeat(String model, String move, int beat) {
        if ("pair_roundhouse".equals(move) && (move.equals(FighterCombo.PRESSURE.move(beat))
                || move.equals(FighterCombo.INSIDE.move(beat)))) return SPIN;
        if ("pair_finish_kick".equals(move) && move.equals(FighterCombo.PRESSURE.move(beat))) return SPIN;
        return forMove(model, move);
    }

    static MeleeTiming forMove(String model, String move) {
        if (!basic(move)) return STANDARD;
        if ("dbc_rrmecha".equals(model)) return PURPLE_MECHA;
        // Finishers and bespoke rigs keep their authored launch and recovery clocks.
        if (!move.startsWith("pair_") && !"lead_jab".equals(move) && !"cross_punch".equals(move))
            return STANDARD;
        SelectedRoster.Look look = SelectedRoster.get(model);
        return look != null && look.meleeBank.basicIndex() >= 0 ? FIGHTER : STANDARD;
    }
}
