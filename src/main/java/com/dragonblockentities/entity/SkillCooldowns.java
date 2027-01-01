package com.dragonblockentities.entity;

/** Same 64 skill IDs and tick clock. Idle fighters allocate no array and visit no slots. */
final class SkillCooldowns {
    private int[] remaining;
    private long active;

    boolean ready(int id) {
        return remaining == null || remaining[id] == 0;
    }

    void set(int id, int ticks) {
        if (remaining == null) {
            if (ticks == 0) return;
            remaining = new int[Long.SIZE];
        }
        remaining[id] = ticks;
        if (ticks > 0) active |= 1L << id;
        else active &= ~(1L << id);
    }

    void tick() {
        for (long bits = active; bits != 0; bits &= bits - 1) {
            int id = Long.numberOfTrailingZeros(bits);
            if (--remaining[id] == 0) active &= ~(1L << id);
        }
    }
}
