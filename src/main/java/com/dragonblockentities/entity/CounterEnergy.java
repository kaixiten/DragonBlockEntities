package com.dragonblockentities.entity;

/** One unit per living server tick. A stream of damage cannot grant a bar every tick. */
public final class CounterEnergy {
    public static final int BARS = 3, BAR = 200, FULL = BAR * BARS;
    private static final int HIT_BONUS = BAR / 5, HIT_INTERVAL = 6, COOLDOWN = 20;
    private int energy = FULL, hitDelay, cooldown;

    int amount() { return energy; }
    boolean ready() { return cooldown == 0 && energy >= BAR; }

    void tick() {
        if (energy < FULL) energy++;
        if (hitDelay > 0) hitDelay--;
        if (cooldown > 0) cooldown--;
    }

    void hurt() {
        if (hitDelay > 0) return;
        hitDelay = HIT_INTERVAL;
        energy = Math.min(FULL, energy + HIT_BONUS);
    }

    boolean spend() {
        if (!ready()) return false;
        energy -= BAR;
        cooldown = COOLDOWN;
        return true;
    }

    void restore(int saved) {
        energy = Math.max(0, Math.min(FULL, saved));
    }
}
