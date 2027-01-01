package com.dragonblockentities.entity;

import JinRyuu.JRMCore.JRMCoreH;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

/** Server-side eligibility and the energy of one cast. No donor is drained or retained. */
final class SpiritBomb {
    private static final int RADIUS = 32, SAMPLE_TICKS = 10;
    private static final double PER_LIFE = 160, LIFE_LIMIT = 40;
    private double donated, rate;
    private int ticks;

    // Check the current costume, not the original entity, translated name, mesh or aura.
    // In particular, Kaioken, Blue Kaioken and SSJ5 also use BASE aura materials.
    static boolean natural(String key) {
        switch (key) {
            case "goku":
            case "legacy_gokukid1":
            case "legacy_gokukid2":
            case "legacy_goku1":
            case "legacy_gokunoweight":
            case "legacy_gokuarmor":
            case "legacy_gokuyardrat":
            case "legacy_gtgoku":
            case "legacy_gtgokuchild":
            case "legacy_gokusuper":
            case "legacy_daimagoku":
            case "legacy_xenogoku":
            case "legacy_xenogoku2":
            case "dmz_saga_kid_goku_2":
            case "dmz_saga_goku_t23":
            case "dmz_saga_goku_t23_1":
            case "dmz_saga_goku_early_2":
            case "dmz_saga_goku_end_base":
                return true;
            default:
                return false;
        }
    }

    static boolean allows(EntityLivingBase target) {
        if (target == null || !target.isEntityAlive()) return false;
        if (!(target instanceof EntityPlayer)) return true; // NPCs retain the normal team policy.
        int alignment = CombatRules.stat((EntityPlayer)target, "jrmcAlign");
        // JRMCore treats a negative argument as evil. Missing data must never qualify.
        return alignment >= 0 && alignment <= 100 && JRMCoreH.Algnmnt_Evil(alignment);
    }

    static boolean canCast(DbeMobEntity caster, EntityLivingBase target) {
        return natural(caster.forms.key()) && caster.forms.remaining() == 0
                && !caster.kaiokenActive() && !caster.kaiokenWave() && allows(target);
    }

    void gather(DbeMobEntity caster, EntityLivingBase target) {
        // Integrate over time. Arriving on the final tick cannot supply a whole cast.
        if (ticks % SAMPLE_TICKS == 0) {
            double lives = 0;
            for (Object o : caster.worldObj.getEntitiesWithinAABB(EntityLivingBase.class,
                    caster.boundingBox.expand(RADIUS, RADIUS, RADIUS))) {
                EntityLivingBase donor = (EntityLivingBase)o;
                if (donor == caster || donor == caster.combatHost || donor == target
                        || !donor.isEntityAlive() || donor instanceof DbeTestEntity
                        || donor instanceof DbeMobEntity && ((DbeMobEntity)donor).companion.party.downed()) continue;
                double d2 = caster.getDistanceSqToEntity(donor);
                if (!(d2 < RADIUS * RADIUS)) continue;
                lives += 1 - d2 / (RADIUS * RADIUS);
                if (lives >= LIFE_LIMIT) break;
            }
            rate = PER_LIFE * Math.min(LIFE_LIMIT, lives) / SkillRegistry.SPIRIT_BOMB.castTicks;
        }
        donated += rate;
        ticks++;
    }

    // Snapshot the base once at launch. A subsequent transformation changes
    // the pressure in a clash, never the damage already carried by this shot.
    float damage(DbeMobEntity caster) {
        double fraction = Math.min(1.0D, (double)ticks / SkillRegistry.SPIRIT_BOMB.castTicks);
        double base = caster.forms.spiritAttack() * SkillRegistry.SPIRIT_BOMB.damageScale;
        return (float)Math.min(Float.MAX_VALUE, base * fraction + donated);
    }
}
