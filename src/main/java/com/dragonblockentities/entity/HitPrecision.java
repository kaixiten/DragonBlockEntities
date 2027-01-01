package com.dragonblockentities.entity;

/** Carry the rounding error of a DBC health write across hits on the same life bar.
 * A float at ten billion can only move in steps of 1,024. Never round every jab to zero. */
final class HitPrecision {
    private int bodyId;
    private float last;
    private double remainder;

    float debit(int id, float hp, float hit) {
        // A respawn, edit or heal owns its new health. Don't transfer fractional damage.
        if (id != bodyId || hp != last) {
            bodyId = id;
            remainder = 0;
        }
        double due = hit + remainder;
        // Carry in either direction, including the first hit after rounding down.
        last = Math.max(0F, Math.min(hp, (float)(hp - due)));
        remainder = last > 0 ? due - ((double)hp - last) : 0;
        return last;
    }
}
