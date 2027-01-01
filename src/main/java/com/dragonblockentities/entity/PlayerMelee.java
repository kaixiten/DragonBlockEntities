package com.dragonblockentities.entity;

import com.dragonblockentities.compat.CnpcIntegration;
import JinRyuu.JRMCore.JRMCoreH;
import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import JinRyuu.JRMCore.i.ExtendedPlayer;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.BiPredicate;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.DamageSource;

/** Server-side melee decisions and optional DBC Player Combat callbacks. */
public final class PlayerMelee {
    static BiConsumer<EntityPlayerMP, String> signal;
    static BiPredicate<EntityPlayerMP, EntityLivingBase> ready;
    static ObjIntConsumer<EntityPlayerMP> meter;
    private static Predicate<EntityPlayerMP> combatMode;
    private static BiConsumer<EntityPlayerMP, EntityLivingBase> impact;
    private static Predicate<EntityPlayerMP> skill;
    private static BiConsumer<EntityPlayerMP, Double> lightHit;

    public static void listenSkill(Predicate<EntityPlayerMP> handler) {
        skill = handler;
    }

    public static void listenLight(BiConsumer<EntityPlayerMP, Double> handler) {
        lightHit = handler;
    }

    static boolean executingSkill(EntityPlayerMP player) {
        if (skill != null) return skill.test(player);
        ExtendedPlayer props = ExtendedPlayer.get(player);
        boolean firing = JRMCoreH.getByte(player, "jrmcFrng") == 1;
        if (props != null && props.getAnimKiShoot() != 0
                && (props.getAnimKiShootOn() != 0 || firing)) return true;
        // A client can clear its pose before it releases a sustained DBC wave.
        // Check ownership only on contact in that narrow window. A stale firing
        // flag, another fighter's wave or a detached projectile grants no cover.
        if (firing) {
            for (Object entity : player.worldObj.loadedEntityList) {
                if (!(entity instanceof EntityEnergyAtt)) continue;
                EntityEnergyAtt wave = (EntityEnergyAtt)entity;
                if (wave.shootingEntity == player && !wave.isDead && wave.shooterHolds
                        && wave.isWave() && wave.isContinuesWave() && wave.getShrink() == 0) return true;
            }
        }
        return CnpcIntegration.hooks().ability(player, null) != null;
    }

    // In standalone DBE, NPC+ can interrupt its own WINDUP inside attackEntityFrom.
    // Keep its original guard, immunity and damage checks, and restore the specific
    // ability in finally. A registered Player Combat bridge already handles this.
    static Runnable protectWindup(EntityPlayerMP player, DamageSource impact) {
        return skill == null ? CnpcIntegration.hooks().ability(player, impact) : null;
    }

    static boolean bareStrike(DamageSource source) {
        if (source == null || !"player".equals(source.damageType) || !(source.getEntity() instanceof EntityPlayer)
                || source.getSourceOfDamage() != source.getEntity() || source.isProjectile() || source.isMagicDamage()
                || source.isExplosion() || source.isFireDamage() || source.isUnblockable()) return false;
        EntityPlayer p = (EntityPlayer)source.getEntity();
        if (p.getHeldItem() != null) return false;
        // A DBC Ki Fist enhances an ordinary punch. Ki Blade/Scythe has its own
        // weapon switch and requires both skills, even with an empty item slot.
        if (JRMCoreH.PlyrSettingsB(p, 13)) {
            String[] learned = JRMCoreH.getString(p, "jrmcSSlts").split(",");
            if (JRMCoreH.SklLvl(12, learned) > 0 && JRMCoreH.SklLvl(15, learned) > 0) return false;
        }
        return true;
    }

    public static boolean isLight(DamageSource source) {
        return source instanceof HitResponse.Strike && ((HitResponse.Strike)source).light;
    }

    // Physical response only. Use the health actually taken after all defences.
    public static double impactScale(double lost, double max) {
        return LightImpact.damageScale(lost, max);
    }

    static double lightImpact(EntityPlayer player, DbeMobEntity mob, boolean playerAttacks, double lost, double max) {
        double power = 0;
        if (player instanceof EntityPlayerMP) {
            try {
                power = Clash.punchPower((EntityPlayerMP)player, !playerAttacks);
            } catch (RuntimeException | LinkageError unavailable) {
                // A freshly connected player may not have complete DBC attributes yet.
            }
        }
        double npc = CombatMind.attack(mob);
        return playerAttacks ? LightImpact.scale(power, npc, lost, max)
                : LightImpact.scale(npc, power, lost, max);
    }

    static double maxVitality(EntityPlayerMP player, double before) {
        NBTTagCompound root = player.getEntityData();
        NBTTagCompound data = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        if (!data.hasKey("jrmcBdy", 99)) data = root;
        if (data.hasKey("jrmcBdy", 99)) {
            int cap = CombatMind.bodyLimit(player, data);
            if (cap > 0) return cap;
        }
        return Math.max(player.getMaxHealth(), before);
    }

    // Optional companion API. Only the server knows who actually took Body.
    public static void listenImpact(BiConsumer<EntityPlayerMP, EntityLivingBase> handler) {
        impact = handler;
    }

    static boolean countersEnabled(EntityPlayerMP player) {
        return impact != null && inCombat(player);
    }

    public static boolean spendCounter(EntityPlayerMP player) {
        return !player.worldObj.isRemote && player.isEntityAlive() && countersEnabled(player)
                && CounterMeter.spend(player);
    }

    public static void listenMode(Predicate<EntityPlayerMP> enabled) {
        combatMode = enabled;
    }

    static boolean inCombat(EntityPlayerMP player) {
        return combatMode != null && combatMode.test(player);
    }
    final EntityPlayerMP player;
    final boolean crush;
    boolean blocked, slipped;
    final boolean light;

    private PlayerMelee(EntityPlayerMP player, String effect) {
        this.player = player;
        this.crush = "CRUSH".equals(effect);
        this.light = "TAP".equals(effect);
    }

    public static void listen(BiConsumer<EntityPlayerMP, String> handler,
            BiPredicate<EntityPlayerMP, EntityLivingBase> eligible, ObjIntConsumer<EntityPlayerMP> progress) {
        signal = handler;
        ready = eligible;
        meter = progress;
    }

    public static void tap(EntityPlayerMP player) {
        Clash.tap(player);
    }

    // Called only after the player's directional guard paid its stamina cost.
    // An unrelated cancellation (invulnerability, claims, etc.) is not a parry.
    public static boolean parried(EntityPlayerMP player, net.minecraft.util.DamageSource damage) {
        if (!(damage instanceof HitResponse.Strike) || player.worldObj.isRemote
                || !(damage.getEntity() instanceof EntityLivingBase)) return false;
        HitResponse.Strike strike = (HitResponse.Strike)damage;
        if (!strike.blocked) {
            strike.blocked = true;
            DbeKiImpact.contact((EntityLivingBase)damage.getEntity(), player, DbeKiImpact.GUARD, .79F, true);
        }
        return true;
    }

    static DbeMobEntity driver(EntityLivingBase target) {
        return target instanceof DbeMobEntity ? (DbeMobEntity)target
                : CnpcIntegration.hooks().combatModel(target);
    }

    static void landed(EntityPlayerMP victim, DbeMobEntity source, boolean light, double scale) {
        if (signal == null) return;
        if (scale > 0) RushGate.hit(victim, source, false);
        String action = source.getCurrentAction();
        boolean heavy = "evade_counter".equals(action) || "vanish_kick".equals(action) || "push_kick".equals(action) || "air_hammer".equals(action)
                || FighterCombo.finisher(action)
                || "power_punch".equals(action) || "flank_punch".equals(action)
                || "uppercut".equals(action) || "giant_stomp".equals(action);
        if (light && lightHit != null) lightHit.accept(victim, scale);
        else if (scale > 0) signal.accept(victim, heavy ? "HEAVY" : "HURT");
        if (countersEnabled(victim)) CounterMeter.hurt(victim);
        if (impact != null) impact.accept(victim, source.combatHost == null ? source : source.combatHost);
    }

    // The callback still runs the ordinary player attack, including faction checks, dodge,
    // damage modifiers and DBC Body. Only a confirmed loss may commit a reaction.
    public static String attack(EntityPlayerMP player, EntityLivingBase target, String effect,
                                int ticks, BooleanSupplier damage) {
        DbeMobEntity mob = driver(target);
        if (mob == null || target.worldObj.isRemote || mob.comboContact != null)
            return damage.getAsBoolean() ? "NORMAL" : "MISS";
        if (mob.contest != null) return "MISS";
        if (mob.meetsPunch(player) && Clash.meet(player, mob, true)) return "CLASH";
        PlayerMelee contact = new PlayerMelee(player, effect);
        float before = target.getHealth();
        double vx = target.motionX, vy = target.motionY, vz = target.motionZ;
        mob.comboContact = contact;
        try {
            if (!damage.getAsBoolean()) return contact.slipped ? "SLIP" : "MISS";
            if (mob != target) mob.finishHostHit(target);
        } finally {
            mob.comboContact = null;
        }
        if (contact.slipped) return "SLIP";
        if (contact.blocked) return "BLOCK";
        if (!target.isEntityAlive() || !player.isEntityAlive()) return "NORMAL";
        double scale = 1;
        if (contact.light) {
            // NPC+ mirrors health onto its model at a different scale. Measure
            // against the actual target and preserve its pre-hit velocity.
            scale = impactScale((double)before - target.getHealth(), target.getMaxHealth());
            if (mob.isCasting() || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()
                    || Math.round(ticks * scale) == 0) {
                target.motionX = vx;
                target.motionY = vy;
                target.motionZ = vz;
                return "RESIST";
            }
        }
        RushGate.hit(player, mob, true);
        if (mob != target) {
            mob.setPositionAndRotation(target.posX, target.posY, target.posZ, target.rotationYaw, target.rotationPitch);
            mob.ticksExisted = target.ticksExisted;
            mob.onGround = target.onGround;
        }
        if (!mob.reaction.combo(player, effect, ticks, scale)) return "RESIST";
        if (mob != target) {
            target.motionX = target.motionZ = 0;
            target.motionY = mob.motionY;
            target.velocityChanged = true;
        }
        return "COMBO";
    }
}
