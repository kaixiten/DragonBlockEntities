package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

/** Server-side one-shots. Sound selection never draws from the combat RNG. */
final class CombatSounds {
    private static final String ROOT = "dragonblockentities:combat.";
    static final String LAND = ROOT + "land";
    private CombatSounds() {}

    static void fire(DbeMobEntity mob, Skill skill) {
        // No cooldown here: the volley pays for one cast but has one sound per spawned shot.
        float gain = skill.shots > 1 ? .32F : skill == SkillRegistry.QUICK_SHOT ? .38F : .78F;
        mob.playSound(skill.kiCue(mob.getProfile().modelKey, false), gain, 1F);
    }

    static void swing(DbeMobEntity mob, boolean lead) {
        String move = mob.getCurrentAction();
        boolean wide = !lead && (move != null && move.endsWith("_kick") || "pair_launch".equals(move)
                || "pair_roundhouse".equals(move) || "low_sweep".equals(move) || "air_hammer".equals(move));
        mob.playSound(ROOT + "swing", lead ? .20F : wide ? .40F : .29F,
                lead ? 1.22F : wide ? .78F : 1F);
    }

    // Use the same guard decision as the contact flash, including DBC's block stance.
    static void contact(EntityLivingBase attacker, EntityLivingBase target, byte kind, boolean lead) {
        if (kind == DbeKiImpact.GUARD) {
            // DBC plays its own block when a player's defence is actually resolved.
            if (target instanceof DbeMobEntity || lead)
                target.worldObj.playSoundAtEntity(target, ROOT + "guard", lead ? .34F : .69F, lead ? 1.15F : 1F);
            return;
        }
        if (attacker instanceof EntityPlayer) {
            // JRMCore supplies ordinary player punches. Only accent an NPC's poise break.
            if (kind == DbeKiImpact.HEAVY) target.playSound(ROOT + "break", .64F, 1F);
            return;
        }
        if (!(attacker instanceof DbeMobEntity)) return;
        DbeMobEntity mob = (DbeMobEntity)attacker;
        String move = mob.getCurrentAction();
        if (lead) {
            // With the second hits, the first three pairs play DMZ's 1,3 / 5,2 / 4,6.
            String cue = "pair_roundhouse".equals(move) ? "tap_turn"
                    : "pair_hook_cross".equals(move) || "pair_launch".equals(move) ? "tap_hook" : "tap";
            mob.playSound(ROOT + cue, .52F, "pair_launch".equals(move) ? .90F : 1F);
            return;
        }
        switch (move == null ? "" : move) {
            case "grab": case "pair_launch": case "push_kick": case "rush_kick":
                mob.playSound(ROOT + "launch", .96F, 1F);
                break;
            case "flank_punch":
                mob.playSound(ROOT + "rear", .98F, 1F);
                break;
            case "turn_kick": case "pair_roundhouse": case "low_sweep":
                mob.playSound(ROOT + "roundhouse", .76F, "low_sweep".equals(move) ? 1.12F : 1F);
                break;
            case "air_knee": case "body_hook": case "burst_hook": case "pair_hook_cross":
                mob.playSound(ROOT + "hook", .69F, "air_knee".equals(move) ? .92F : 1F);
                break;
            case "pair_power": case "power_punch": case "air_hammer": case "flight_punch": case "uppercut":
                mob.playSound(ROOT + "heavy", .82F, "air_hammer".equals(move) ? .88F : 1F);
                break;
            default:
                mob.playSound(ROOT + "jab", .64F, "cross_punch".equals(move) ? .94F : 1.06F);
        }
    }

    static void blink(DbeMobEntity mob) {
        mob.playSound(ROOT + "blink", .66F, 1F);
    }

    static void dash(DbeMobEntity mob, boolean flight) {
        mob.playSound(ROOT + (flight ? "flight" : "dash"), flight ? .83F : .53F, 1F);
    }

    static void crash(EntityLivingBase mob, boolean floor) {
        if (!floor) mob.worldObj.playSoundAtEntity(mob,ROOT + "crash", .86F, .91F);
        else if (!(mob instanceof DbeMobEntity) || !((DbeMobEntity)mob).playedFallSound()) mob.playSound(LAND, 1F, 1F);
    }
}
