package com.dragonblockentities.entity;

import java.util.UUID;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.nbt.NBTTagCompound;

/** Roster identity, not display names or aura colours, determines inborn abilities. */
final class FighterPowers {
    private static final int GOD_HEAL_TICKS = 10 * 20;
    private static final int HIT_PENALTY_TICKS = 3 * 20;

    enum Trait {
        NONE(0), GOD(.0001), BLUE(.0001), NAMEK(.10), CELL(.15), BUU(.0025), ZAMASU(.004),
        PALM(0), DRAIN(0);
        final double fraction;
        Trait(double fraction) { this.fraction=fraction; }
        boolean instant() { return this==NAMEK || this==CELL; }
        boolean absorbs() { return this==PALM || this==DRAIN; }
    }
    static Trait of(String key) {
        FighterRules rules = FighterRules.get(key);
        return rules == null ? Trait.NONE : rules.trait;
    }

    private static final UUID POWER = UUID.fromString("afcaba40-90df-433d-889c-34d212119e2b");
    private static final String BANK="DbeAbsorbedAttack", COUNTER="DbeHostCounterEnergy";
    private final DbeMobEntity mob;
    private Trait healingTrait = Trait.NONE;
    private int clock, penalty, idle, lastBody=-1;
    private float lastHealth=-1;
    private double bonus;
    private boolean partyBonus;

    FighterPowers(DbeMobEntity mob) { this.mob=mob; }
    Trait trait() { return of(mob.forms.key()); }

    void clearBonus() {
        if (bonus!=0) setBonus(0);
    }

    void save(NBTTagCompound n) {
        if (!mob.companion.bound() && !partyBonus && bonus>0 && mob.isEntityAlive()) n.setDouble(BANK,bonus);
        else n.removeTag(BANK);
    }

    void load(NBTTagCompound n) {
        double amount=mob.companion.bound()?0:n.getDouble(BANK);
        setBonus(Double.isFinite(amount) && amount>0 && trait().absorbs()?amount:0);
    }

    private void setBonus(double value) {
        IAttributeInstance attack=mob.getEntityAttribute(SharedMonsterAttributes.attackDamage);
        AttributeModifier old=attack.getModifier(POWER);
        if (old!=null) attack.removeModifier(old);
        // Saved once under BANK. Never bake it into base attack, partner training or a form.
        bonus=value;
        partyBonus=mob.companion.bound();
        if (value>0) attack.applyModifier(new AttributeModifier(POWER,"DBE absorbed ki",value,0).setSaved(false));
    }

    private void bindHost(EntityLivingBase body) {
        if (body==mob || lastBody==body.getEntityId()) return;
        lastBody=body.getEntityId();
        NBTTagCompound data=body.getEntityData();
        load(data);
        if (data.hasKey(COUNTER,99)) mob.counterEnergy.restore(data.getInteger(COUNTER));
        lastHealth=body.getHealth();
    }

    void resetHost(EntityLivingBase body) {
        body.getEntityData().removeTag(BANK);
        body.getEntityData().removeTag(COUNTER);
        clearBonus();
        mob.counterEnergy.restore(CounterEnergy.FULL);
        lastBody=-1;
        penalty=clock=idle=0;
    }

    void hit() {
        penalty=HIT_PENALTY_TICKS;
        if (healingTrait==Trait.GOD || healingTrait==Trait.BUU) clock=0;
    }

    void tick(EntityLivingBase body) {
        bindHost(body);
        Trait trait=trait();
        if (trait!=healingTrait) {
            healingTrait=trait;
            clock=0;
        }
        boolean partner=mob.companion.bound();
        if (bonus>0 && (!trait.absorbs() || partyBonus!=partner
                || partner && !CombatRules.canHit(mob,mob.getAttackTarget()))) setBonus(0);
        if (body!=mob && trait.instant()) {
            // Keep the one real NPC's meter across AI task or display-model rebuilds.
            NBTTagCompound data=body.getEntityData();
            if (mob.counterEnergy.amount()!=CounterEnergy.FULL) data.setInteger(COUNTER,mob.counterEnergy.amount());
            else if (data.hasKey(COUNTER)) data.removeTag(COUNTER);
        }
        if (trait.fraction<=0 || mob instanceof DbeTestEntity || !body.isEntityAlive()
                || mob.companion.party.downed() || Hakai.isMarked(body)) return;
        if (body!=mob && lastHealth>body.getHealth() && body.hurtTime>0) hit();
        lastHealth=body.getHealth();
        boolean hurt=penalty>0;
        if (hurt) penalty--;
        // Integer clock, 80% speed as well as 80% amount while under pressure.
        int step=hurt?4:5;
        if (idle>0) idle=Math.max(0,idle-step);
        if (body.getHealth()>=body.getMaxHealth() || hurt && trait==Trait.BUU) { clock=0;return; }
        double fraction=trait.fraction*(hurt?.8:1);
        if (trait.instant()) {
            if (idle>0 || !mob.counterEnergy.ready() || threatened(body) || !mob.counterEnergy.spend()) return;
            idle=100*5;
            if (body!=mob) body.getEntityData().setInteger(COUNTER,mob.counterEnergy.amount());
        } else {
            // God restarts on damage and pays one original pulse, never ten seconds of back pay.
            if (trait==Trait.GOD) {
                if (++clock<GOD_HEAL_TICKS) return;
                clock=0;
            } else {
                clock+=step;
                if (clock<20) return;
                clock-=20;
            }
            fraction/=5;
        }
        body.heal((float)(body.getMaxHealth()*fraction));
        lastHealth=body.getHealth();
    }

    private boolean near(EntityLivingBase body,EntityLivingBase foe) {
        return foe!=null && foe!=body && foe.isEntityAlive() && !body.isOnSameTeam(foe)
                && foe.worldObj==body.worldObj && body.getDistanceSqToEntity(foe)<64;
    }

    private boolean threatened(EntityLivingBase body) {
        if (body instanceof EntityLiving && near(body,((EntityLiving)body).getAttackTarget())
                || near(body,body.getAITarget())) return true;
        // Check other combatants too, but never count pets or bystanders as enemies.
        for(Object entity:body.worldObj.getEntitiesWithinAABB(EntityLiving.class,body.boundingBox.expand(8,8,8))) {
            EntityLiving other=(EntityLiving)entity;
            if (other.getAttackTarget()==body && near(body,other)) return true;
        }
        return false;
    }

    void capture(EntityLivingBase body,double power) {
        if (!(power>0) || !Double.isFinite(power) || !body.isEntityAlive()) return;
        bindHost(body);
        double next=bonus+power*.02;
        if (Double.isFinite(next)) setBonus(next);
        if (body!=mob) body.getEntityData().setDouble(BANK,bonus);
        if (trait()==Trait.DRAIN) {
            double ratio=power/Math.max(1,mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getBaseValue());
            mob.ki.absorb((int)Math.min(CombatKi.BAR,Math.ceil(CombatKi.BAR*.5*ratio)));
            body.heal((float)Math.min(body.getMaxHealth()-body.getHealth(),power*.10));
        }
    }
}
