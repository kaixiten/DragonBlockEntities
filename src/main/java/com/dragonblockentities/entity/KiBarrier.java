package com.dragonblockentities.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.DamageSource;
import net.minecraft.util.Vec3;

/** A reactive ki guard. The replicated action owns the lifetime, including interruptions. */
public final class KiBarrier {
    public static final String ACTION = "ki_barrier";
    public static final int DURATION = 60;
    static final int PRESSURE_HOLD = 12;
    private static final int COOLDOWN = 120;
    static final double MAX_RADIUS = 2.5;

    private int readyAt;
    private double capacity, left;
    private double advanceSpeed;

    public static float strength(DbeMobEntity mob) {
        if (remaining(mob) <= 0) return 0;
        return (mob.getDataWatcher().getWatchableObjectInt(EntitySync.ACTION_ID) >>> 16 & 255) / 255f;
    }

    // The high bits are clip-specific, as for the linked strikes and ki press.
    // The server never rounds its durability ledger down to display precision.
    private void sync(DbeMobEntity mob) {
        int amount = Math.max(1, (int)Math.round(left * 255 / capacity));
        mob.getDataWatcher().updateObject(EntitySync.ACTION_ID, ActionIds.id(ACTION) | amount << 16);
    }

    public static int remaining(DbeMobEntity mob) {
        return mob.isActionLocked() && ACTION.equals(mob.getCurrentAction())
                ? mob.getDataWatcher().getWatchableObjectInt(EntitySync.ACTION) : 0;
    }

    // The last few ticks can be extended by new contacts. Freeze the brace,
    // then play its exit only after the uninterrupted pressure subsides.
    static double poseTick(int remaining, float partial) {
        double left = remaining - partial;
        if (left >= PRESSURE_HOLD) return DURATION - left;
        return DURATION - Math.min(PRESSURE_HOLD, left * 2);
    }

    public static double radius(float height) {
        return Math.min(MAX_RADIUS, Math.max(1.48, height * .77));
    }

    private static boolean eligible(DbeMobEntity mob, EntityLivingBase body, EntityLivingBase caster) {
        if (mob == null || mob instanceof DbeTestEntity || body == caster || caster == null || !body.isEntityAlive()) return false;
        FighterRules rules = FighterRules.get(mob.currentModelKey());
        return rules != null && "broly".equals(rules.fighterId)
                && !mob.companion.party.downed() && !mob.companion.rescue.active()
                && (!mob.companion.bound() || mob.companion.hostile(caster))
                && !Hakai.isMarked(body) && !Clash.locked(body) && CombatRules.canHit(caster, body);
    }

    // A predicted hit permits a brace. Only an actual intersection spends durability.
    static boolean brace(EntityLivingBase body, EntityLivingBase caster) {
        DbeMobEntity mob = PlayerMelee.driver(body);
        if (body.worldObj.isRemote || !eligible(mob, body, caster)) return false;
        if (remaining(mob) > 0) return true;
        KiBarrier shield = mob.barrier;
        if (body.ticksExisted < shield.readyAt
                || mob.ki.charging() || mob.isCasting() || mob.isActionLocked() || mob.isSkillSuppressed()
                || mob.reaction.occupied() || mob.grab.held() || mob.beingThrown() || mob.strikeCommitted()
                || mob.scriptedMode() != 0 || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()
                || !mob.startAction(ACTION, DURATION)) return false;
        shield.readyAt = body.ticksExisted + DURATION + COOLDOWN;
        shield.left = shield.capacity = Math.max(1, body.getMaxHealth() * .20);
        shield.advanceSpeed = 0;
        shield.sync(mob);
        body.worldObj.playSoundAtEntity(body, "jinryuudragonbc:DBC3.force", .55F, .68F);
        return true;
    }

    // First intersection with the visible sphere, not the corners of an expanded box.
    static Vec3 intersection(EntityLivingBase body, Vec3 from, Vec3 end, double width) {
        DbeMobEntity mob = PlayerMelee.driver(body);
        if (mob == null || remaining(mob) <= 0) return null;
        double r = radius(body.height) + width;
        double x = from.xCoord - body.posX, y = from.yCoord - body.posY - body.height * .5, z = from.zCoord - body.posZ;
        double c = x*x + y*y + z*z - r*r;
        if (c <= 0) return from;
        double u = end.xCoord - from.xCoord, v = end.yCoord - from.yCoord, w = end.zCoord - from.zCoord;
        double b = x*u + y*v + z*w, a = u*u + v*v + w*w;
        double d = b*b - a*c;
        if (b >= 0 || d < 0 || a < 1e-12) return null;
        double t = c / (Math.sqrt(d) - b);
        return t <= 1 ? from.addVector(u*t, v*t, w*t) : null;
    }

    static boolean melee(EntityLivingBase body, DamageSource source, float damage) {
        if (!(damage > 0) || !Float.isFinite(damage) || source == null
                || !(source.getEntity() instanceof EntityLivingBase) || source.getEntity() != source.getSourceOfDamage()
                || source.isProjectile() || source.isExplosion() || source.isMagicDamage() || source.isFireDamage()
                || source.isUnblockable()) return false;
        EntityLivingBase attacker = (EntityLivingBase)source.getEntity();
        if (!brace(body, attacker)) return false;
        // DBC upgrades a vanilla bare-hand hit later in its damage hook. The
        // hook does not run for a blocked punch, so price the released strength here.
        double power = damage;
        if (attacker instanceof EntityPlayerMP && PlayerMelee.bareStrike(source)) {
            double punch = Clash.punchPower((EntityPlayerMP)attacker);
            if (Double.isFinite(punch)) power = Math.max(power, punch);
        }
        Vec3 point = Vec3.createVectorHelper(attacker.posX, attacker.posY + attacker.height * .67, attacker.posZ);
        Vec3 travel = Vec3.createVectorHelper(body.posX - attacker.posX, 0, body.posZ - attacker.posZ);
        receive(body, attacker, point, travel, power, false, false);
        return true;
    }

    static boolean block(Entity shot, EntityLivingBase caster, EntityLivingBase body, Vec3 travel,
                         double power, boolean beam) {
        if (!brace(body, caster)) return false;
        Vec3 point = shot instanceof DbeKiWave ? ((DbeKiWave)shot).head() :
                Vec3.createVectorHelper(shot.posX, shot.posY, shot.posZ);
        receive(body, caster, point, travel, power, beam, shot instanceof DbeKiBlast && ((DbeKiBlast)shot).isRain());
        return true;
    }

    // The first ray spends durability. The rest still meet the same sphere
    // without re-opening it, extending it or playing another hit sound.
    static boolean glint(EntityLivingBase body, Vec3 point, Vec3 travel) {
        DbeMobEntity mob = PlayerMelee.driver(body);
        if (mob == null || remaining(mob) == 0) return false;
        contact(body, point, travel, false, DbeKiImpact.RAIN_GLINT);
        return true;
    }

    private static void contact(EntityLivingBase body, Vec3 point, Vec3 travel, boolean beam, int color) {
        Vec3 center = center(body);
        Vec3 normal = Vec3.createVectorHelper(point.xCoord - center.xCoord, point.yCoord - center.yCoord,
                point.zCoord - center.zCoord);
        if (normal.lengthVector() < .01 || normal.dotProduct(travel) > 0)
            normal = Vec3.createVectorHelper(-travel.xCoord, -travel.yCoord, -travel.zCoord);
        normal = normal.normalize();
        double r = radius(body.height);
        Vec3 rim = center.addVector(normal.xCoord*r, normal.yCoord*r, normal.zCoord*r);
        if (color != 0) DbeKiImpact.rain(body.worldObj, rim, normal, color);
        else DbeKiImpact.spawn(body.worldObj, rim, beam ? 1.1F : .68F, 0x91FFA4, DbeKiImpact.VOLLEY);
    }

    private static void receive(EntityLivingBase body, EntityLivingBase caster, Vec3 point,
                                Vec3 travel, double power, boolean beam, boolean rain) {
        DbeMobEntity mob = PlayerMelee.driver(body);
        KiBarrier shield = mob.barrier;
        shield.left -= power;
        contact(body, point, travel, beam, rain ? DbeKiImpact.RAIN_GUARD : 0);
        if (rain) body.playSound("jinryuudragonbc:DBC3.force", .34F, .84F);
        if (shield.left <= 0) {
            shield.shatter(body);
            mob.cancelAction();
        } else {
            // Hold an existing guard under sustained pressure. Only a real
            // contact buys time. No refill, second opening or new cast.
            if (rain && remaining(mob) < PRESSURE_HOLD) {
                mob.sustainGuard(ACTION, PRESSURE_HOLD);
                shield.readyAt = body.ticksExisted + PRESSURE_HOLD + COOLDOWN;
            }
            shield.sync(mob);
        }
        if (body == mob) mob.brain().retaliate(caster);
    }

    // Move the guarded body, never the collision sphere on its own. Approach
    // the opponent's altitude and stop at arm's length instead of snapping to
    // the target or spending a dash while the guard owns the action channel.
    void advance(DbeMobEntity mob, EntityLivingBase target) {
        double dx = target.posX - mob.posX, dz = target.posZ - mob.posZ;
        double flat = Math.hypot(dx, dz);
        double forward = Math.max(0, flat - 1.52);
        double lift = target.posY - mob.posY;
        double distance = Math.hypot(forward, lift);
        mob.motionX = mob.motionY = mob.motionZ = mob.fallDistance = 0;
        if (distance < .02 || !mob.canEntityBeSeen(target)) {
            advanceSpeed = 0;
            return;
        }
        advanceSpeed = Math.min(.84, Math.min(advanceSpeed + .14, Math.sqrt(.28 * distance)));
        double t = Math.min(1, advanceSpeed / distance);
        double scale = t * forward / Math.max(flat, .001);
        mob.moveInFlight(dx * scale, lift * t, dz * scale);
        if (mob.isCollidedHorizontally || mob.isCollidedVertically) advanceSpeed = 0;
    }

    private static Vec3 center(EntityLivingBase body) {
        return Vec3.createVectorHelper(body.posX, body.posY + body.height * .5, body.posZ);
    }

    // Called on the committed attack transition too, before a possible miss.
    void shatter(EntityLivingBase body) {
        readyAt = body.ticksExisted + COOLDOWN;
        release(body);
        body.worldObj.playSoundAtEntity(body, "dig.glass", .55F, .75F);
    }

    // Exit once, whether the guard expired, was broken, or yielded to a punch.
    // The expanding shell is a visual effect with no collision or damage.
    void release(EntityLivingBase body) {
        if (capacity <= 0) return;
        capacity = left = 0;
        DbeKiImpact.spawn(body.worldObj, center(body), (float)radius(body.height),
                0xA8FF66, DbeKiImpact.BARRIER_BREAK);
    }
}
