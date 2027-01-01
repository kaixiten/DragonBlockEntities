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

    static void exchangeSwing(EntityLivingBase body, EntityLivingBase player, boolean kick) {
        body.worldObj.playSoundEffect((body.posX + player.posX) * .5, body.posY + body.height * .7,
                (body.posZ + player.posZ) * .5, ROOT + "swing", kick ? .30F : .15F, kick ? .9F : 1.26F);
    }

    // No damage is dealt on these frames, so neither side gets a JRMCore punch.
    // Send one sound from the same point as each flash, also for NPC+ hosts.
    static void exchangeContact(DbeKiImpact flash, ExchangeBeat hit, boolean left) {
        float pitch = (hit.accent ? .89F : hit.height < .7 ? 1.02F : 1.13F) + (left ? .047F : -.047F);
        flash.worldObj.playSoundEffect(flash.posX, flash.posY, flash.posZ, ROOT + hit.sound,
                hit.accent ? .89F : .60F, pitch);
    }

    static void dodge(DbeMobEntity mob) {
        // Choose once on the server, independently of the NPC's combat rolls.
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        int variant = random.nextInt(1, 4);
        float pitch = .9F / (.9F + .6F * random.nextFloat());
        mob.playSound("jinryuudragonbc:DBC4.dodge" + variant, .5F, pitch);
    }

    static void fire(DbeMobEntity mob, Skill skill) {
        // A conventional volley sounds per shot. Rain has a single release cue.
        float gain = skill.shots > 1 && skill != SkillRegistry.KI_RAIN ? .32F : skill == SkillRegistry.QUICK_SHOT ? .38F : .78F;
        mob.playSound(skill.kiCue(mob.getProfile().registryName, false), gain, 1F);
    }

    static void swing(DbeMobEntity mob, boolean lead) {
        String move = mob.getCurrentAction();
        boolean wide = !lead && (move != null && move.endsWith("_kick") || FighterCombo.finisher(move)
                || FighterCombo.kick(move) || "low_sweep".equals(move) || "air_hammer".equals(move));
        mob.playSound(ROOT + "swing", "kaioken_attack".equals(move) ? .16F : lead ? .20F : wide ? .40F : .29F,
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
            String cue = FighterCombo.kick(move) ? "tap_turn"
                    : "pair_hook_cross".equals(move) || FighterCombo.finisher(move) ? "tap_hook" : "tap";
            mob.playSound(ROOT + cue, "kaioken_attack".equals(move) ? .27F : .52F, FighterCombo.finisher(move) ? .90F : 1F);
            return;
        }
        switch (move == null ? "" : move) {
            case "kaioken_attack":
                int age = SkillRegistry.KAIOKEN_ATTACK.castTicks - mob.castTimerTicks();
                String cue = kind == DbeKiImpact.HEAVY ? "roundhouse"
                        : age < 10 ? "heavy" : age < 19 ? "jab" : "hook";
                // Keep the four syllables audible above the repeated impacts.
                mob.playSound(ROOT+cue,.43F,age<10 ? 1.09F : .94F);
                break;
            case "evade_counter": case "grab": case "pair_launch": case "pair_finish_drive": case "pair_finish_kick": case "push_kick": case "rush_kick":
                mob.playSound(ROOT + "launch", .96F, 1F);
                break;
            case "flank_punch":
                mob.playSound(ROOT + "rear", .98F, 1F);
                break;
            case "pair_low_kick": case "pair_side_kick": case "turn_kick": case "pair_roundhouse": case "low_sweep":
                mob.playSound(ROOT + "roundhouse", .76F, "low_sweep".equals(move) ? 1.12F : 1F);
                break;
            case "pair_knee": case "pair_body_hook": case "pair_backfist":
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
        float gain = flight ? .83F : .53F;
        if ("kaioken_attack".equals(mob.getCurrentAction())) {
            // The second dash overlaps the call that started on the opening punch.
            gain = mob.castTimerTicks() < SkillRegistry.KAIOKEN_ATTACK.castTicks - 8 ? .32F : .60F;
        }
        mob.playSound(ROOT + (flight ? "flight" : "dash"), gain, 1F);
    }

    static void crash(EntityLivingBase mob, boolean floor) {
        if (!floor) mob.worldObj.playSoundAtEntity(mob,ROOT + "crash", .86F, .91F);
        else if (!(mob instanceof DbeMobEntity) || !((DbeMobEntity)mob).playedFallSound()) mob.playSound(LAND, 1F, 1F);
    }
}
