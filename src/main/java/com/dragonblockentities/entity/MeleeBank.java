package com.dragonblockentities.entity;

/** One melee bank per roster look. Special rigs and fighting styles take priority. */
public enum MeleeBank {
    MODEL,
    BOXING, FOOTWORK, REVERSAL,
    HEAVY, BURST, KICKS, COUNTER, MACHINE, RRMECHA, PRESS, TITAN, APE, REACH;

    private static final MeleeBank[] BASIC = { MODEL, BOXING, FOOTWORK, REVERSAL };
    // The wire index is independent of enum order. Dedicated rigs have no basic set.
    int basicIndex() {
        for (int i = 0; i < BASIC.length; i++) if (BASIC[i] == this) return i;
        return -1;
    }

    // Specialized machines and giant rigs keep their own short, grounded rhythm.
    boolean fighterCombo() {
        return basicIndex() >= 0 || this == HEAVY || this == BURST || this == KICKS || this == COUNTER;
    }

    public MeleeBank forSet(int set) {
        // A rescue uses the original model clips (set 0), even for a styled fighter.
        return basicIndex() >= 0 && set >= 0 && set < BASIC.length ? BASIC[set] : this;
    }
}
