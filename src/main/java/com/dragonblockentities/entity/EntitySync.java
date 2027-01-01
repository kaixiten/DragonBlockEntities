package com.dragonblockentities.entity;

import net.minecraft.entity.DataWatcher;

/**
 * Wire layout of the eight DBE metadata fields, also used by the NPC+ host frame.
 * A bit may have more than one meaning only in mutually exclusive action types.
 * The game's entity classes own the timing and the choice of action.
 */
final class EntitySync {
    private EntitySync() {}

    static final int CASTING = 1, FLYING = 2, ACTION_LOCK = 4, EMPOWERED = 8, CHASE_FLIGHT = 0x80;
    static int aura(int flags) { return (flags >>> 4) & 7; }
    static int withAura(int flags, int id) { return (flags & ~0x70) | (id & 7) << 4; }

    static final int STATE = 24, SKILL = 25, ACTION = 26, ACTION_ID = 27;
    static final int BURST = 28, CAST = 29, VISUALS = 30, GRIP = 31;
    static final int FRAME_LENGTH = GRIP - STATE + 1;

    static void register(DataWatcher watcher) {
        watcher.addObject(STATE, (byte)0);
        watcher.addObject(SKILL, -1);
        watcher.addObject(ACTION, 0);
        watcher.addObject(ACTION_ID, 0);
        watcher.addObject(BURST, 0);
        watcher.addObject(CAST, 0);
        watcher.addObject(VISUALS, 0);
        watcher.addObject(GRIP, -1);
    }

    static int[] capture(DataWatcher watcher) {
        int[] frame = new int[FRAME_LENGTH];
        frame[0] = watcher.getWatchableObjectByte(STATE);
        for (int i = 1; i < FRAME_LENGTH; i++) frame[i] = watcher.getWatchableObjectInt(STATE + i);
        return frame;
    }

    static void apply(DataWatcher watcher, int[] frame) {
        if (frame == null || frame.length != FRAME_LENGTH) return;
        watcher.updateObject(STATE, (byte)frame[0]);
        for (int i = 1; i < FRAME_LENGTH; i++) watcher.updateObject(STATE + i, frame[i]);
    }

    // CAST bits 0..15: cast timer. 16..19: old form slot. 20..24: windup.
    // 25..30: scale in twentieths. 31: story partner. The high nibble of BURST
    // stores the story slot page. Slots 0..15 retain their original wire values.
    // The remaining 28 bits allow more than 155 days of aura at 20 ticks/s.
    static final int STORY_CAPACITY = 256;
    private static final int STORY = 1 << 15, PAGE = 15 << 16, SLOT = PAGE | 15;
    private static final int WIND = 31 << 4, SCALE = 63 << 9;
    private static final int BURST_TIME = 0x0fffffff, CAST_TIME = 0xffff;

    static int castTime(int frame) { return frame & CAST_TIME; }
    static int burstTime(int frame) { return frame & BURST_TIME; }
    static int castFrame(int form, int ticks) {
        return form << 16 | Math.max(0, Math.min(CAST_TIME, ticks));
    }
    static int burstFrame(int form, int ticks) {
        return (form & PAGE) << 12 | Math.max(0, Math.min(BURST_TIME, ticks));
    }
    // Logical state is the old 16-bit form word with the extra four bits above it.
    static int formFrame(int cast, int burst) {
        return cast >>> 16 | (cast < 0 ? (burst & ~BURST_TIME) >>> 12 : 0);
    }
    static int form(DataWatcher watcher) {
        int cast = watcher.getWatchableObjectInt(CAST);
        return cast < 0 ? formFrame(cast, watcher.getWatchableObjectInt(BURST)) : cast >>> 16;
    }
    static void writeForm(DataWatcher watcher, int form) {
        int burst = watcher.getWatchableObjectInt(BURST);
        int next = burstFrame(form, burstTime(burst));
        if (next != burst) watcher.updateObject(BURST, next);
        watcher.updateObject(CAST, castFrame(form, castTime(watcher.getWatchableObjectInt(CAST))));
    }
    static void writeCast(DataWatcher watcher, int ticks) {
        watcher.updateObject(CAST, castFrame(watcher.getWatchableObjectInt(CAST) >>> 16, ticks));
    }
    static void writeBurst(DataWatcher watcher, int ticks) {
        int current = watcher.getWatchableObjectInt(BURST);
        watcher.updateObject(BURST, burstFrame(current >>> 12, ticks));
    }
    static boolean story(int form) { return (form & STORY) != 0; }
    static int slot(int form) { return (form & 15) | (form & PAGE) >>> 12; }
    static int withSlot(int form, int slot, boolean story) {
        if (slot < 0 || slot >= (story ? STORY_CAPACITY : 16))
            throw new IllegalArgumentException("Invalid DBE form slot " + slot);
        return (form & ~(STORY | SLOT)) | (story ? STORY : 0) | (slot & 15) | ((slot & 0xf0) << 12);
    }
    static int windup(int form) { return (form & WIND) >>> 4; }
    static int withWindup(int form, int ticks) {
        return (form & ~WIND) | Math.max(0, Math.min(31, ticks)) << 4;
    }
    static int shape(int form) { return form & ~WIND; }
    static float scale(int form) {
        int code = (form & SCALE) >>> 9;
        return code == 0 ? 1 : code / 20F;
    }
    static int withScale(int form, int code) {
        return (form & ~SCALE) | ((code == 20 ? 0 : code) << 9 & SCALE);
    }

    // Only a transformation may use bits 22..30 for the target. Frieza's
    // sequential-stage flag stays at bit 25, so his slot bits skip that bit.
    private static final int TARGET_SHIFT = 22, NEXT_STAGE = 1 << 25;
    static int formHint(int slot, boolean frieza, boolean chain) {
        int hint = frieza ? (slot & 7) | (slot & 0xf8) << 1 : slot;
        return hint << TARGET_SHIFT | (frieza && chain ? NEXT_STAGE : 0);
    }
    static int target(int action, boolean frieza) {
        int hint = action >>> TARGET_SHIFT;
        return frieza ? (hint & 7) | ((hint >>> 1) & 0xf8) : hint & 255;
    }
    static boolean following(int action) { return (action & NEXT_STAGE) != 0; }

    // Action-local payloads: pressure, link beat, throw follow and blink reply.
    static final int THROW_FOLLOW = 1 << 20, BLINK_REPLY = 1 << 21;
    static int clip(int action) { return action & 0xffff; }
    static int meleeSet(int action) { return action >>> 16 & 15; }
    static int withMeleeSet(int action, int set) { return (action & ~(15 << 16)) | (set & 15) << 16; }
    static int linkedBeat(int action) { return action >>> 26 & 15; }
    static int withLinkedBeat(int action, int beat) { return (action & ~(15 << 26)) | (beat & 15) << 26; }
    static int press(int action, int aim, int load) {
        return (action & 0xfffff) | ((aim & 127) << 20) | (load << 27);
    }
    static float pitch(int action) { return (action << 5 >> 25) * 2f; }
    static float pressure(int action) { return (action >> 27) / 15f; }

    static int release(int ticks, int skill) { return ~((ticks << 8) | skill); }
    static int releaseAge(int frame, int remaining) { return ~frame > 0 ? (~frame >>> 8) - remaining : -1; }
    static int releaseSkill(int frame) { return ~frame > 0 ? ~frame & 255 : -1; }

    // Relocation count is independent of hammer, outfit, alert, and charge effects.
    static final int CHARGE = 1, WINDUP = 2, REAR = 4, BEAM = 8;
    static final int HAMMER_AWAY = 1 << 27, ALERT = 1 << 31;
    private static final int BLINK = 0x07fffff0, WEAR = 7 << 28;
    static int wear(int bits) { return (bits & WEAR) >>> 28; }
    static int withWear(int bits, int wear) { return (bits & ~WEAR) | (wear & 7) << 28; }
    static int blink(int bits) { return (bits & BLINK) >>> 4; }
    static int nextBlink(int bits) { return (bits & ~(BLINK | REAR)) | ((bits + 16) & BLINK); }
    static int[] reset(int bits) {
        return new int[]{0, -1, 0, 0, 0, 0, bits & WEAR, -1};
    }
}
