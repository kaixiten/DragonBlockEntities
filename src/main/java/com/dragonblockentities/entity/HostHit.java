package com.dragonblockentities.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;

/**
 * The optional NPC host owns the real health and velocity. Its display driver
 * handles the reaction after JRMCore and NPC+ have chosen the final damage.
 * One object per active host, reused across hits. Native fighters need none.
 */
final class HostHit {
    private final DbeMobEntity driver;
    private final EntityLivingBase host;
    private EntityLivingBase attacker;
    private DamageSource guardSource;
    private float before, incoming;
    private double x, y, z;
    private boolean direct, blocked, combo, light;

    HostHit(DbeMobEntity driver, EntityLivingBase host) {
        this.driver = driver;
        this.host = host;
    }

    boolean belongsTo(EntityLivingBase target) {
        return target == host && driver.combatHost == host;
    }

    private static boolean defending(DbeMobEntity driver, EntityLivingBase host, Entity attacker) {
        return host != null && host == driver.combatHost && attacker == driver.combatHost.getAttackTarget()
                && attacker == driver.getAttackTarget() && attacker instanceof EntityPlayer
                && host.isEntityAlive()
                && !host.isOnSameTeam((EntityPlayer)attacker) && CombatRules.canHit(driver, (EntityPlayer)attacker);
    }

    static boolean avoids(DbeMobEntity driver, EntityLivingBase host, DamageSource source) {
        if (!defending(driver, host, source.getEntity())) return false;
        driver.setPosition(host.posX, host.posY, host.posZ);
        if (!driver.reaction.slipsLight(source) && !driver.evasion.avoids(source)) return false;
        PlayerMelee contact = driver.comboContact;
        if (contact != null && contact.player == source.getEntity()) contact.slipped = true;
        return true;
    }

    float begin(DamageSource source, float amount) {
        Entity entity = source.getEntity();
        if (!(entity instanceof EntityLivingBase) || entity == host || host.isOnSameTeam((EntityLivingBase)entity))
            return amount;
        before = host.getHealth();
        attacker = (EntityLivingBase)entity;
        combo = driver.comboContact != null && driver.comboContact.player == entity;
        direct = source.getSourceOfDamage() == entity && !source.isProjectile() && !source.isMagicDamage()
                && !source.isExplosion() && !PlayerEvasion.isKi(source) && !"thorns".equals(source.damageType);
        light = direct && PlayerMelee.bareStrike(source);
        x = host.motionX;
        y = host.motionY;
        z = host.motionZ;
        incoming = amount * driver.getMaxHealth() / Math.max(1F, host.getMaxHealth());
        blocked = direct && defending(driver, host, entity) && !(combo && driver.comboContact.crush)
                && driver.reaction.canBlock(source, incoming);
        // DBC may replace a player hit with released strength in LivingHurt.
        guardSource = blocked && entity instanceof EntityPlayer ? source : null;
        return blocked && guardSource == null ? amount * HitResponse.BLOCKED_FRACTION : amount;
    }

    float guard(DamageSource source, float amount) {
        if (!blocked || source == null || source != guardSource || attacker != source.getEntity() || !(amount > 0))
            return amount;
        if (HitResponse.breaksGuard(amount, host.getMaxHealth())) {
            blocked = false;
            guardSource = null;
            return amount;
        }
        return amount * HitResponse.BLOCKED_FRACTION;
    }

    // Confirm once, either at the end of a melee transaction or on the next AI tick.
    void finish() {
        if (attacker == null) return;
        EntityLivingBase from = attacker;
        attacker = null;
        guardSource = null;
        float loss = before - host.getHealth();
        if (!host.isEntityAlive()) return;
        if (loss <= 0) {
            // Very large HP values can round a successful light tap to zero.
            if (loss < 0 || !light || combo || incoming <= 0 || Math.ulp(before) <= 1
                    || host.hurtTime <= 0 && host.motionX == x && host.motionZ == z) return;
        } else {
            driver.powers.hit();
            if (!blocked) {
                driver.ki.tookDamage();
                driver.counterEnergy.hurt();
            }
            driver.ki.onDamage(from, light && !blocked, loss, host.getMaxHealth());
        }
        if (!defending(driver, host, from)) return;
        float damage = loss * driver.getMaxHealth() / Math.max(1F, host.getMaxHealth());
        if (loss > 0 && !blocked) driver.mind.tookHit((EntityPlayer)from, damage);
        // The combo callback owns its stagger. tickHost copies our velocity back to the host.
        if (direct && (!combo || blocked) && driver.reaction.hit(from, damage, true, blocked, incoming, light)) {
            driver.motionX = host.motionX = x;
            driver.motionY = host.motionY = y;
            driver.motionZ = host.motionZ = z;
            host.velocityChanged = true;
        }
    }
}
