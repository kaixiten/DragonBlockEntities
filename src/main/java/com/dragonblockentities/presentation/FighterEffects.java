package com.dragonblockentities.presentation;

import com.dragonblockentities.skill.Skill;
import java.util.Objects;
import net.minecraft.entity.EntityLivingBase;

/**
 * Presentation requests. A dedicated server never binds a client implementation.
 * Calls are made at the original playback points, with no allocations per tick.
 */
public class FighterEffects {
    private static volatile FighterEffects active = new FighterEffects();

    public static FighterEffects current() { return active; }

    /** Bound once by the physical client, before joining a world. */
    public static void install(FighterEffects effects) {
        active = Objects.requireNonNull(effects, "effects");
    }

    /** Called on the game thread on the first tracked frame of a charge. */
    public void charge(EntityLivingBase caster, Skill skill) {}

    /** May be called from the network thread. Defer world access until the client tick. */
    public void camera(int targetId, int casterId, int dimension, int ticks) {}

    /** Called when the confirmed erasure queue is drained at END of client tick. */
    public void erased(int id, int dimension) {}
}
