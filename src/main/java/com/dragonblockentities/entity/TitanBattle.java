package com.dragonblockentities.entity;

import com.dragonblockentities.roster.LookCatalog;
import com.dragonblockentities.presentation.FighterEffects;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.DamageSource;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.world.WorldEvent;

/** An isolated DBE vs Titan matchup. No permanent change to either side's attributes. */
public final class TitanBattle {
    private static final String PACKAGE = "net.minecraft.entity.titan.";
    private static final String MINIONS = "net.minecraft.entity.titanminion.";
    private static final String BOLT_ORIGIN = "dbeTitanBolt";
    private static final byte DIRECT = 1, GUARD = 2, ARROW = 3, AFTER_HIT = 4;
    private static Class<?> titan;
    private static Method writeHealth;
    private static final Map<EntityLivingBase, Pressure> fights = new WeakHashMap<>();

    static void install() {
        try {
            Class<?> owner = Class.forName(PACKAGE + "EntityTitan", false, TitanBattle.class.getClassLoader());
            writeHealth = owner.getMethod("setTitanHealth", float.class);
            titan = owner;
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            org.apache.logging.log4j.LogManager.getLogger("DBE").warn("Unsupported Titan health API", incompatible);
            return;
        }
        TitanBattle events = new TitanBattle();
        MinecraftForge.EVENT_BUS.register(events);
        FMLCommonHandler.instance().bus().register(events);
    }

    public static boolean isTitan(Entity candidate) {
        return titan != null && titan.isInstance(candidate);
    }

    static boolean match(Entity dealer, Entity target) {
        return isTitan(target) && ExecutionGuard.protects(dealer);
    }

    static boolean qualifies(DbeMobEntity actor) {
        String key = actor.currentModelKey();
        if (PlayerEvasion.angel(key) || CombatRole.forLook(key) == CombatRole.DESTROYER) return true;
        LookCatalog.Look current = LookCatalog.get(key);
        double original = current == null ? actor.getProfile().attackDamage : current.baseAttack;
        return original >= LookCatalog.get("goku_ssj").baseAttack;
    }

    static boolean dueling(DbeMobEntity actor) {
        EntityLivingBase opponent = actor.getAttackTarget();
        return match(actor, opponent) && opponent.isEntityAlive() && actor.worldObj == opponent.worldObj
                && qualifies(actor) && CombatRules.canHit(actor, opponent);
    }

    // A magma titan can leap ~100 blocks. EntityTitan itself relocates from
    // Y>300 to Y=60. A vertical reset doesn't mean it left the battlefield.
    // Keep the horizontal limit; contact is still checked in 3D at impact.
    static boolean inPursuitRange(DbeMobEntity actor, EntityLivingBase target) {
        double dx = target.posX - actor.posX;
        double dz = target.posZ - actor.posZ;
        return dx*dx + dz*dz <= 128*128 && Math.abs(target.posY - actor.posY) <= 320;
    }

    // An engaged giant can climb hundreds of blocks right above the party.
    // Only relax the height component, never the owner's horizontal leash.
    static boolean escortDuel(DbeMobEntity actor, Entity leader) {
        EntityLivingBase target = actor.getAttackTarget();
        return isTitan(target) && dueling(actor) && inPursuitRange(actor, target)
            && withinColumn(leader, actor, 24) && withinColumn(leader, target, 28);
    }

    private static boolean withinColumn(Entity a, Entity b, double radius) {
        double x = a.posX - b.posX, z = a.posZ - b.posZ;
        return x*x + z*z <= radius*radius;
    }

    private static boolean minion(Entity attacker) {
        return attacker != null && attacker.getClass().getName().startsWith(MINIONS);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void onMinionSpawn(EntityJoinWorldEvent event) {
        // 0.45's spider can call spawn twice with the very same zealot.
        // Intercept only the second insertion, never a new entity of the same
        // class, name, position, or a reloaded entity whose old id is gone.
        if (!event.world.isRemote && minion(event.entity)
                && event.world.getEntityByID(event.entity.getEntityId()) == event.entity) {
            event.setCanceled(true);
        }
    }

    private static boolean origin(Entity source) {
        return source != null && (isTitan(source) || source.getClass().getName().startsWith(PACKAGE));
    }

    static boolean fromTitan(DamageSource source) {
        return titan != null && source != null && (origin(source.getEntity()) || origin(source.getSourceOfDamage()));
    }

    static boolean titanFrame(String className) { return titan != null && className.startsWith(PACKAGE); }

    // DamageSource.starve and an explosion created with a null owner lose
    // the caster. Inspect the synchronous call only when attribution is absent.
    private static byte callerOrigin() {
        byte delivery = 0;
        if (titan != null) {
            for (StackTraceElement frame : new Throwable().getStackTrace()) {
                String type = frame.getClassName();
                if (type.startsWith(PACKAGE)) return DIRECT;
                if (type.startsWith(MINIONS)) return GUARD;
                if (type.equals("net.minecraft.entity.projectile.EntityArrow")) delivery = ARROW;
                else if (type.equals("net.minecraft.entity.projectile.EntitySmallFireball")
                        || type.equals("net.minecraft.entity.projectile.EntityWitherSkull")
                        || type.equals("net.minecraft.entity.monster.EntitySkeleton")
                        || type.equals("net.minecraft.entity.monster.EntityMob")) delivery = AFTER_HIT;
            }
        }
        return delivery;
    }

    static boolean inTitanCall() { return callerOrigin() == DIRECT; }

    private static boolean resists(DbeMobEntity body, byte origin) {
        if (origin == DIRECT) return qualifies(body);
        if (origin != GUARD) return false;
        // Guards keep swinging after their summoner reaches zero true HP.
        // Cover that encounter until four seconds without further guard hits.
        if (!(body.ticksExisted <= body.titanGuardUntil && qualifies(body)) && !dueling(body)) return false;
        body.titanGuardUntil = body.ticksExisted + 80;
        return true;
    }

    // A skull is the exploder, but getExplosivePlacedBy drops its shooter.
    // Large fireballs pass null instead. In that case only use a projectile
    // reported by Forge at the exact epicentre before its impact returns.
    @SubscribeEvent
    public void onExplosion(net.minecraftforge.event.world.ExplosionEvent.Detonate event) {
        net.minecraft.world.Explosion blast = event.explosion;
        if (event.world.isRemote) return;
        byte origin = 0;
        if (blast.exploder instanceof net.minecraft.entity.projectile.EntityFireball) {
            Entity shooter = ((net.minecraft.entity.projectile.EntityFireball)blast.exploder).shootingEntity;
            if (isTitan(shooter)) origin = DIRECT;
            else if (minion(shooter)) origin = GUARD;
        } else if (blast.exploder == null) {
            for (Entity e : event.getAffectedEntities()) {
                if (!(e instanceof net.minecraft.entity.projectile.EntityLargeFireball) || e.isDead
                        || e.posX != blast.explosionX || e.posY != blast.explosionY || e.posZ != blast.explosionZ) continue;
                Entity shooter = ((net.minecraft.entity.projectile.EntityLargeFireball)e).shootingEntity;
                if (isTitan(shooter)) origin = DIRECT;
                else if (minion(shooter)) origin = GUARD;
                else return;
            }
        }
        if (origin == 0) return;
        for (Iterator<Entity> it = event.getAffectedEntities().iterator(); it.hasNext();) {
            Entity e = it.next();
            if (ExecutionGuard.protects(e) && resists((DbeMobEntity)e, origin)) it.remove();
        }
    }

    // Lightning runs on the world's next weather tick. Preserve provenance
    // on the individual bolt, never by area or a global grace period.
    @SubscribeEvent
    public void onBolt(net.minecraftforge.event.entity.EntityEvent.EntityConstructing event) {
        if (!(event.entity instanceof net.minecraft.entity.effect.EntityLightningBolt)
                || event.entity.worldObj == null || event.entity.worldObj.isRemote) return;
        byte origin = callerOrigin();
        if (origin == DIRECT || origin == GUARD) event.entity.getEntityData().setByte(BOLT_ORIGIN, origin);
    }

    @SubscribeEvent
    public void onStrike(net.minecraftforge.event.entity.EntityStruckByLightningEvent event) {
        if (!ExecutionGuard.protects(event.entity) || event.entity.worldObj.isRemote) return;
        if (resists((DbeMobEntity)event.entity, event.lightning.getEntityData().getByte(BOLT_ORIGIN)))
            event.setCanceled(true);
    }

    // Vanilla's delayed fire and wither ticks carry no caster. Only reject
    // an effect applied by this matchup, not a pre-existing or external DOT.
    // A flaming vanilla arrow sets fire immediately BEFORE it supplies the
    // shooter via attackEntityFrom. Fireballs, skulls and skeletons apply
    // their effect immediately AFTER that call, even on a shared vanilla class.
    // Pair those calls on this victim only. Never extinguish an existing fire.
    static boolean interceptFire(DbeMobEntity body, int seconds) {
        if (titan == null || body.worldObj == null || body.worldObj.isRemote || !ExecutionGuard.protects(body))
            return false;
        byte origin = callerOrigin();
        if (origin == ARROW && qualifies(body)) {
            body.pendingArrowFire = seconds;
            return true;
        }
        return resistsAfterHit(body, origin);
    }

    private static boolean resistsAfterHit(DbeMobEntity body, byte origin) {
        return origin == AFTER_HIT ? body.titanEffectTick == body.ticksExisted : resists(body, origin);
    }

    static boolean resistEffect(DbeMobEntity body) {
        return titan != null && body.worldObj != null && !body.worldObj.isRemote
                && ExecutionGuard.protects(body) && resistsAfterHit(body, callerOrigin());
    }

    static double reach(DbeMobEntity body, Entity target) {
        if (!match(body, target)) return body.getDistanceToEntity(target);
        // Aim for the nearest part of the giant's body. Never enlarge normal PvE reach.
        AxisAlignedBB box = target.boundingBox;
        double x = Math.max(0, Math.max(box.minX - body.posX, body.posX - box.maxX));
        double z = Math.max(0, Math.max(box.minZ - body.posZ, body.posZ - box.maxZ));
        double y = Math.max(0, Math.max(box.minY - body.boundingBox.maxY, body.boundingBox.minY - box.maxY));
        return Math.sqrt(x*x + y*y + z*z);
    }

    static boolean incoming(DbeMobEntity victim, DamageSource source) {
        if (titan == null || !ExecutionGuard.protects(victim) || victim.worldObj.isRemote) return false;
        // Some slams also issue an anonymous lightning or explosion hit.
        if (!fromTitan(source)) {
            if (minion(source.getEntity()) || minion(source.getSourceOfDamage())) {
                if (!resists(victim, GUARD)) return false;
            } else if (source.getEntity() != null || !resists(victim, callerOrigin())) return false;
        }
        if (isTitan(source.getEntity())) {
            EntityLivingBase hostile = (EntityLivingBase)source.getEntity();
            victim.brain().retaliate(hostile);
        }
        if (!qualifies(victim)) return false;
        victim.titanImpact = victim.ticksExisted;
        return true;
    }

    // Keep pace with the moving surface even during a punch's windup.
    // Flight uses normal block collisions, never a position snap to the centre.
    static void follow(DbeMobEntity body, EntityLivingBase target) {
        AxisAlignedBB box = target.boundingBox;
        double dx = Math.max(box.minX, Math.min(body.posX, box.maxX)) - body.posX;
        double dz = Math.max(box.minZ, Math.min(body.posZ, box.maxZ)) - body.posZ;
        double flat = Math.hypot(dx, dz);
        double scale = Math.max(0, flat - 1.05) / Math.max(.01, flat);
        // Stay level when a giant descends past us instead of diving after its feet.
        double pad = Math.min(3, Math.max(0, (box.maxY - box.minY - body.height) * .4));
        double aim = Math.max(box.minY + pad, Math.min(body.boundingBox.minY, box.maxY - body.height - pad));
        double dy = aim - body.boundingBox.minY;
        dx *= scale;
        dz *= scale;
        double length = Math.sqrt(dx*dx + dy*dy + dz*dz);
        body.motionX = body.motionY = body.motionZ = body.fallDistance = 0;
        if (length < .025) return;
        // Witherzilla climbs 1.5 blocks per tick. A fixed 1.08 close-in cap
        // leaves the fighter just below its feet at each contact check.
        double rise = target.posY - target.prevPosY;
        double limit = length > 24 ? 2.35 : length > 7 ? 1.55 : 1.08;
        if (rise * dy > 0) limit = Math.max(limit, Math.min(2.35, Math.abs(rise) + .35));
        double step = Math.min(.52, limit / length);
        body.moveInFlight(dx*step, dy*step, dz*step);
    }

    // A wounded fighter may be left hovering above burning terrain at the end of
    // a fight. Steer to a clear descent instead of granting immunity to fire.
    static boolean avoidHotLanding(DbeMobEntity body) {
        if (titan == null || body.titanGuardUntil < body.ticksExisted || body.motionY > 0
                || !ExecutionGuard.protects(body) || !qualifies(body) || body.companion.waiting()) return false;
        World world = body.worldObj;
        AxisAlignedBB box = body.boundingBox;
        AxisAlignedBB descent = box.addCoord(0, Math.min(-4, body.motionY - 1), 0);
        if (!world.func_147470_e(descent)) return false;
        body.motionX = body.motionY = body.motionZ = body.fallDistance = 0;
        for (int r = 1; r <= 5; r++) {
            for (int side = 0; side < 8; side++) {
                int dx = r * LAND_X[side], dz = r * LAND_Z[side];
                if (!world.blockExists((int)Math.floor(body.posX) + dx, (int)box.minY,
                        (int)Math.floor(body.posZ) + dz)
                        || world.func_147470_e(descent.getOffsetBoundingBox(dx, 0, dz))) continue;
                AxisAlignedBB path = box.addCoord(dx, 0, dz);
                if (world.func_147470_e(path) || !world.getCollidingBoundingBoxes(body, path).isEmpty()) continue;
                double speed = (side < 4 ? .45 : .32) / r;
                body.moveInFlight(dx * speed, 0, dz * speed);
                return true;
            }
        }
        return true;
    }

    private static final int[] LAND_X = {1, -1, 0, 0, 1, -1, 1, -1};
    private static final int[] LAND_Z = {0, 0, 1, -1, 1, 1, -1, -1};

    // Watcher 5 is the health authority for this version. Vanilla 6 is only a mirror.
    // During construction the attribute starts at Double.MAX_VALUE, before difficulty applies.
    static float health(EntityLivingBase victim) {
        float actual = victim.getDataWatcher().getWatchableObjectFloat(5);
        return Math.min(actual, victim.getMaxHealth());
    }

    private static void set(EntityLivingBase target, float amount) {
        try {
            writeHealth.invoke(target, Math.max(0F, amount));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot update Titan health", e);
        }
    }

    private static final class Pressure {
        final Map<DbeMobEntity,Integer> attackers = new WeakHashMap<>();
        double pending;
        float ceiling = Float.POSITIVE_INFINITY;
        boolean active(EntityLivingBase victim) {
            for (Iterator<Map.Entry<DbeMobEntity,Integer>> it = attackers.entrySet().iterator(); it.hasNext();) {
                Map.Entry<DbeMobEntity,Integer> entry = it.next();
                DbeMobEntity actor = entry.getKey();
                if (actor == null || !actor.isEntityAlive() || actor.worldObj != victim.worldObj
                        || actor.companion.party.downed() || !inPursuitRange(actor,victim)
                        || !qualifies(actor) || !CombatRules.canHit(actor, victim)
                        || actor.getAttackTarget() != victim && actor.ticksExisted > entry.getValue()) it.remove();
            }
            return !attackers.isEmpty();
        }
    }

    // Stop regeneration on engagement. Otherwise a fast airborne titan can
    // heal the opening attacks away between first approach and first contact.
    static void engage(DbeMobEntity actor, EntityLivingBase target) {
        if (!qualifies(actor)) return;
        actor.titanGuardUntil = actor.ticksExisted + 80;
        Pressure p = fights.get(target);
        if (p == null) fights.put(target, p = new Pressure());
        if (!p.attackers.containsKey(actor)) p.attackers.put(actor, actor.ticksExisted);
        p.ceiling = Math.min(health(target), p.ceiling);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void onHeal(LivingHealEvent event) {
        if (!isTitan(event.entityLiving) || event.entityLiving.worldObj.isRemote) return;
        Pressure p = fights.get(event.entityLiving);
        if (p != null && p.active(event.entityLiving)) event.setCanceled(true);
    }

    @SubscribeEvent public void onWorldEnd(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.world.isRemote || fights.isEmpty()) return;
        for (Iterator<Map.Entry<EntityLivingBase, Pressure>> it = fights.entrySet().iterator(); it.hasNext();) {
            Map.Entry<EntityLivingBase, Pressure> entry = it.next();
            EntityLivingBase target = entry.getKey();
            if (target == null || target.isDead || !target.isEntityAlive()) { it.remove(); continue; }
            if (target.worldObj != event.world) continue;
            Pressure p = entry.getValue();
            boolean active = p.active(target);
            float current = health(target);
            if (Float.isFinite(current)) {
                if (p.pending > 0) {
                    current = (float)Math.max(0, current - p.pending);
                    set(target, current);
                    p.pending = 0;
                }
                if (active) {
                    p.ceiling = Math.min(current, p.ceiling);
                    if (current > p.ceiling) set(target, p.ceiling);
                }
            }
            if (!active && p.pending == 0) it.remove();
        }
    }

    @SubscribeEvent public void unload(WorldEvent.Unload event) {
        if (event.world.isRemote) erasures.clear();
        else fights.keySet().removeIf(t -> t == null || t.worldObj == event.world);
    }

    static boolean hit(EntityLivingBase target, DamageSource source, float amount) {
        if (!match(source.getEntity(), target)) return target.attackEntityFrom(source, amount);
        DbeMobEntity actor = (DbeMobEntity)source.getEntity();
        World world = target.worldObj;
        if (world.isRemote || !(amount > 0) || !Float.isFinite(amount) || !actor.isEntityAlive()
                || !CombatRules.canHit(actor, target) || Hakai.isMarked(target)) return false;
        if (actor.getProfile().role == CombatRole.DESTROYER) return Hakai.titan(actor, target, true);
        if (ForgeHooks.onLivingAttack(target, source, amount)) return false;
        amount = ForgeHooks.onLivingHurt(target, source, amount);
        if (!(amount > 0) || !Float.isFinite(amount) || !target.isEntityAlive()) return false;
        if (PlayerEvasion.angel(actor.currentModelKey())) {
            erase(target);
            return true;
        }
        float before = health(target);
        Pressure p = fights.get(target);
        if (p == null) fights.put(target, p = new Pressure());
        boolean priority = qualifies(actor);
        if (priority) {
            actor.titanGuardUntil = actor.ticksExisted + 80;
            p.attackers.put(actor, actor.ticksExisted + 40);
        }
        if (!Float.isFinite(before)) {
            // Only hits made before the first finite Titan tick are waiting here.
            p.pending += amount;
        } else {
            float after = (float)Math.max(0, Math.min(before, p.ceiling) - p.pending - amount);
            p.pending = 0;
            if (priority || !p.attackers.isEmpty()) p.ceiling = after;
            set(target, after);
            target.func_110142_aN().func_94547_a(source, before, amount);
        }
        target.setRevengeTarget(actor);
        target.hurtTime = target.maxHurtTime = 10;
        world.setEntityState(target, (byte)2);
        return true;
    }

    static void erase(EntityLivingBase victim) {
        if (!isTitan(victim) || victim.worldObj.isRemote) return;
        fights.remove(victim);
        set(victim, 0);
        Hakai.finishTitan(victim);
        // Their normal setDead waits for a death animation and creates a new Titan Spirit.
        // Erasure has already completed its own animation. Retire only this entity.
        victim.isDead = true;
    }

    // EntityTitan rejects setDead before its own death animation. In 1.7 the
    // vanilla removal packet then drops the id but leaves the model in the world.
    // Only a confirmed erasure sends this client-only cleanup.
    private static final ConcurrentLinkedQueue<Erase> erasures = new ConcurrentLinkedQueue<>();

    public static final class Erase implements IMessage {
        private int id, dimension;
        public Erase() {}
        Erase(Entity victim) {
            id = victim.getEntityId();
            dimension = victim.dimension;
        }
        @Override public void toBytes(ByteBuf out) { out.writeInt(id).writeInt(dimension); }
        @Override public void fromBytes(ByteBuf in) { id = in.readInt(); dimension = in.readInt(); }
    }

    public static final class EraseHandler implements IMessageHandler<Erase, IMessage> {
        @Override public IMessage onMessage(Erase message, MessageContext context) {
            if (context.side.isClient() && titan != null) erasures.offer(message);
            return null;
        }
    }

    @SideOnly(Side.CLIENT)
    @SubscribeEvent public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || erasures.isEmpty()) return;
        for (Erase notice; (notice = erasures.poll()) != null;) {
            FighterEffects.current().erased(notice.id, notice.dimension);
        }
    }
}
