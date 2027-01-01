package com.dragonblockentities.entity;

import JinRyuu.JRMCore.JRMCoreH;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

/** One server clock per contest. Clients can report a press, never a winner or a damage value. */
public final class Clash {
    private static final Map<EntityLivingBase, Clash> active = new IdentityHashMap<>();
    private static final Map<Entity, Anchor> anchors = new IdentityHashMap<>();

    public static boolean locked(Entity e) {
        return e != null && !e.worldObj.isRemote && anchors.containsKey(e);
    }

    // Server positions, not client-reported movement. No potion, flight flag, NBT
    // or persistent speed change to clean up on disconnect or dimension transfer.
    private static final class Anchor {
        final EntityLivingBase actor;
        final net.minecraft.world.World world;
        final double x, y, z;
        final int slot;

        Anchor(EntityLivingBase e) {
            actor = e;
            world = e.worldObj;
            x = e.posX;
            y = e.posY;
            z = e.posZ;
            slot = e instanceof EntityPlayerMP ? ((EntityPlayerMP)e).inventory.currentItem : -1;
            anchors.put(e, this);
            hold();
        }

        boolean valid() {
            return actor.worldObj == world && actor.isEntityAlive() && !actor.isRiding()
                    && world.getEntityByID(actor.getEntityId()) == actor;
        }

        void hold() {
            actor.motionX = actor.motionY = actor.motionZ = 0;
            actor.moveStrafing = actor.moveForward = actor.fallDistance = 0;
            actor.setSprinting(false);
            actor.setSneaking(false);
            if (actor instanceof EntityPlayerMP) {
                EntityPlayerMP p = (EntityPlayerMP)actor;
                p.inventory.currentItem = slot;
                if (p.isUsingItem()) p.clearItemInUse();
                if (p.getDistanceSq(x, y, z) > .000001 && p.playerNetServerHandler != null)
                    p.playerNetServerHandler.setPlayerLocation(x, y, z, p.rotationYaw, p.rotationPitch);
            }
            if (actor.posX != x || actor.posY != y || actor.posZ != z) actor.setPosition(x, y, z);
        }
    }

    private final Anchor a, b;
    private final DbeMobEntity otherMob;
    private static final int LEAD = 6;
    private final EntityLivingBase challenger;
    private final EntityPlayerMP player;
    private final int bias;
    private final DbeMobEntity mob;
    private final EntityLivingBase body;
    private final KiSide enemy, ally;
    private double health, vitality;
    private final int pushInterval;
    private int enemyPush = -1, allyPush = -1;
    private int age, taps, lastTap = -3;
    private double split;

    public static void register() {
        Events events = new Events();
        FMLCommonHandler.instance().bus().register(events);
        MinecraftForge.EVENT_BUS.register(events);
        FMLCommonHandler.instance().bus().register(events.absorption);
        MinecraftForge.EVENT_BUS.register(events.absorption);
    }

    public static final class Events {
        private final KiAbsorption.Events absorption = new KiAbsorption.Events();
        @SubscribeEvent public void launch(net.minecraftforge.event.entity.EntityJoinWorldEvent event) {
            if (event.world.isRemote) return;
            if (!anchors.isEmpty() && locked(KiRival.source(event.entity))) {
                event.setCanceled(true);
                return;
            }
            if (event.entity instanceof JinRyuu.JRMCore.entity.EntityEnergyAtt)
                KiRival.remember((JinRyuu.JRMCore.entity.EntityEnergyAtt)event.entity);
            absorption.launch(event.entity);
        }
        @SubscribeEvent public void attack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
            Entity from = event.source.getEntity();
            if (from != event.entityLiving && locked(from)) event.setCanceled(true);
        }
        // Only accepted direct hits. Native effect-enabled explosions already arrive
        // as EntityJRMCexpl and the renderer handles those without a second flash.
        @SubscribeEvent(priority = cpw.mods.fml.common.eventhandler.EventPriority.LOWEST)
        public void hit(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
            if (event.entityLiving.worldObj.isRemote || event.ammount <= 0
                    || !(event.source.getSourceOfDamage() instanceof JinRyuu.JRMCore.entity.EntityEnergyAtt)) return;
            JinRyuu.JRMCore.entity.EntityEnergyAtt e = (JinRyuu.JRMCore.entity.EntityEnergyAtt)event.source.getSourceOfDamage();
            if (e.isSpiral() || e.isExplosion() || e.isShield() || e.getEff() == 1 || locked(e.shootingEntity)
                    || e.getEntityData().getBoolean("DBE_HitShown")) return;
            e.getEntityData().setBoolean("DBE_HitShown", true);
            EntityLivingBase target = event.entityLiving;
            Vec3 at = Vec3.createVectorHelper(target.posX, target.posY + target.height * .56, target.posZ);
            int c = e.getCol();
            int[] palette = JinRyuu.JRMCore.JRMCoreH.techCol;
            int rgb = e.destroyer ? 0x9a36ff : c > 0 && c < palette.length ? palette[c] : 0x50cbff;
            DbeKiImpact.spawn(target.worldObj, at, Math.max(.48F, Math.min(e.width, e.isLargeBlast() ? 8 : 2)), rgb,
                    e.isDisk() ? DbeKiImpact.CUT : e.isLargeBlast() ? DbeKiImpact.NOVA
                            : e.isBarrage() || e.isLaser() ? DbeKiImpact.VOLLEY : DbeKiImpact.KI);
        }
        @SubscribeEvent public void interact(net.minecraftforge.event.entity.player.PlayerInteractEvent event) {
            if (locked(event.entityPlayer)) event.setCanceled(true);
        }
        @SubscribeEvent public void use(net.minecraftforge.event.entity.player.PlayerUseItemEvent.Start event) {
            if (locked(event.entityPlayer)) event.setCanceled(true);
        }
        @SubscribeEvent public void interactEntity(net.minecraftforge.event.entity.player.EntityInteractEvent event) {
            if (locked(event.entityPlayer)) event.setCanceled(true);
        }
        @SubscribeEvent public void move(TickEvent.PlayerTickEvent event) {
            if (!event.side.isServer()) return;
            Anchor anchor = anchors.get(event.player);
            if (anchor != null && anchor.valid()) anchor.hold();
        }
        @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END || active.isEmpty()) return;
            for (Clash c : new ArrayList<>(active.values())) c.advance();
        }
        @SubscribeEvent public void unload(WorldEvent.Unload event) {
            if (event.world.isRemote) return;
            for (Clash c : new ArrayList<>(active.values()))
                if (c.a.world == event.world) c.finish(0);
        }
    }

    private Clash(EntityLivingBase p, DbeMobEntity opponent, EntityLivingBase host,
                  KiSide npcBeam, KiSide playerBeam, double at, double ratio) {
        challenger = p;
        bias = npcBeam == null ? 0 : ratio > 1.12 ? 1 : ratio < .89 ? -1 : 0;
        pushInterval = ratio > 1.6 || ratio < 1 / 1.6 ? 5 : 3;
        player = p instanceof EntityPlayerMP && PlayerMelee.ready != null ? (EntityPlayerMP)p : null;
        mob = opponent;
        body = host;
        enemy = npcBeam;
        ally = playerBeam;
        split = at;
        health = body.getHealth();
        vitality = player == null ? p.getHealth() : CombatRules.vitality(player);
        a = new Anchor(body);
        b = new Anchor(p);
        otherMob = p instanceof EntityPlayerMP ? null : PlayerMelee.driver(p);
        active.put(p, this);
        if (otherMob != null) {
            otherMob.contest = this;
            otherMob.stopForImpact();
            otherMob.cancelAction();
            otherMob.startAction(ally.pressAction(), 65);
        }
        mob.contest = this;
        if (player != null) mob.duel.struck(player, true);
        mob.stopForImpact();
        if (enemy == null) {
            // Reserve immediately in case a disconnect saves the player mid-exchange.
            RushGate.lock(player);
            mob.interruptForHit();
            mob.startAction("exchange_rival", 49);
            PlayerMelee.signal.accept(player, "RUSH");
        } else {
            enemy.start(this, challenger, ally);
            ally.start(this, null, enemy);
            // The launch clip may have ended before contact. Own the rig for the
            // whole lock, including NPC+ hosts and spectators tracking it late.
            mob.cancelAction();
            mob.startAction(enemy.pressAction(), 65);
            if (player != null) PlayerMelee.signal.accept(player, "BEAM");
            drawBeam();
        }
        if (player != null) PlayerMelee.meter.accept(player, 0);
    }

    static void tap(EntityPlayerMP p) {
        Clash c = active.get(p);
        if (c != null && c.age - c.lastTap >= 2) {
            c.lastTap = c.age;
            c.taps++;
        }
    }

    // Match JRMCore's melee attribute calculation at contact, including active forms,
    // fusion, release and training weights. Do not consume stamina or roll damage here.
    static double punchPower(EntityPlayerMP p) {
        return punchPower(p, false);
    }

    static double punchPower(EntityPlayerMP p, boolean defending) {
        int type = JRMCoreH.getByte(p, "jrmcPwrtyp");
        int race = JRMCoreH.getByte(p, "jrmcRace");
        int release = JRMCoreH.getByte(p, "jrmcRelease");
        String effects = JRMCoreH.getString(p, "jrmcStatusEff");
        int[] attributes = JRMCoreH.PlyrAttrbts(p);
        if (type != 1 || attributes == null || attributes.length < 6 || attributes[0] <= 0) return 0;
        int str = JRMCoreH.getPlayerAttribute(p, attributes, 0, JRMCoreH.getByte(p, "jrmcState"),
                JRMCoreH.getByte(p, "jrmcState2"), race, JRMCoreH.getString(p, "jrmcSSltX"), release,
                JRMCoreH.getInt(p, "jrmcArcRsrv"), JRMCoreH.StusEfcts(14, effects), JRMCoreH.StusEfcts(12, effects),
                JRMCoreH.StusEfcts(5, effects), JRMCoreH.StusEfcts(13, effects), JRMCoreH.StusEfcts(19, effects),
                JRMCoreH.StusEfcts(20, effects), type, JRMCoreH.getString(p, "jrmcSSlts").split(","),
                JRMCoreH.StusEfcts(10, effects) || JRMCoreH.StusEfcts(11, effects),
                JRMCoreH.getString(p, "jrmcMajinAbsorptionData"));
        int attack = JRMCoreH.stat(p, 0, type, 0, str, race, JRMCoreH.getByte(p, "jrmcClass"), 0f);
        double base = defending ? p.getEntityAttribute(SharedMonsterAttributes.attackDamage).getBaseValue()
                : p.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        return base + Math.max(0, attack) * LightImpact.releaseFactor(release, defending) * JRMCoreH.weightPerc(0, p);
    }

    // True consumes only this incoming punch. In a mismatch the stronger strike
    // is allowed through its original hit path; no second hit or lock is created.
    static boolean meet(EntityPlayerMP p, DbeMobEntity mob, boolean playerPunch) {
        if (mob.getProfile().role.ordinary() || Hakai.isMarked(p) || Hakai.isMarked(mob)) return false;
        if (PlayerMelee.ready == null || mob.contest != null || active.containsKey(p)
                || mob.getAttackTarget() != p || mob.reaction.occupied() || mob.isCasting()
                || !mob.isActionLocked() || mob.getDistanceSqToEntity(p) > 10 || !mob.canEntityBeSeen(p)) return false;
        String a = mob.getCurrentAction();
        if (!MeleeTiming.basic(a) && !"rush_jabs".equals(a) && !"rush_kick".equals(a)
                && !"drive_punch".equals(a) && !"power_punch".equals(a)) return false;
        EntityLivingBase body = mob.combatHost == null ? mob : mob.combatHost;
        if (locked(body) || body.isRiding() || !PlayerMelee.ready.test(p, body) || !RushGate.ready(p, body)) return false;
        int edge = ClashPower.compare(punchPower(p),
                mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue());
        if (edge != 0) return playerPunch ? edge < 0 : edge > 0;
        new Clash(p, mob, body, null, null, .5, 0);
        return true;
    }

    static boolean tryBeam(DbeKiWave wave, EntityLivingBase owner, Vec3 from, Vec3 dir, float reach, KiContact barrier) {
        DbeMobEntity mob = PlayerMelee.driver(owner);
        if (mob == null || mob.contest != null || mob.reaction.staggered()) return false;
        KiRival rival = KiRival.first(wave, owner, from, dir, reach, wave.waveWidth() * .65, barrier);
        if (rival == null) return false;
        if (!inRange(owner, rival.caster))
            return rival.collide(wave, wave.power(), wave.waveWidth());
        return startKi(mob, owner, new KiSide(wave), wave.power(), wave.waveWidth(), rival);
    }

    private static boolean inRange(EntityLivingBase owner, EntityLivingBase challenger) {
        double gap = challenger.getDistanceToEntity(owner);
        return gap >= 4 && gap <= DbeKiWave.MAX_RANGE;
    }

    static boolean tryBall(DbeKiBlast ball, EntityLivingBase owner, float damage, KiRival rival) {
        DbeMobEntity mob = PlayerMelee.driver(owner);
        return mob != null && mob.contest == null && !mob.reaction.staggered() && inRange(owner, rival.caster)
                && startKi(mob, owner, new KiSide(ball), damage, ball.visualSize(), rival);
    }

    private static boolean startKi(DbeMobEntity mob, EntityLivingBase owner, KiSide incoming,
                                   float power, float size, KiRival rival) {
        EntityLivingBase p = rival.caster;
        if (locked(owner) || locked(p) || p.isRiding() || owner.isRiding() || p == owner || !p.canEntityBeSeen(owner)
                || p instanceof EntityPlayerMP && PlayerMelee.ready != null && !PlayerMelee.ready.test((EntityPlayerMP)p, null))
            return false;
        Vec3 muzzle = Vec3.createVectorHelper(p.posX, p.posY + p.height * (rival.spiral ? .765 : .65), p.posZ);
        Vec3 head = rival.head();
        if (owner.worldObj.rayTraceBlocks(muzzle, head) != null) return false;
        // Balls use their caller's ordinary collision path, waves resolve here.
        if (ClashPower.compare(power, rival.damage) != 0)
            return incoming.radius == 0 && rival.collide(incoming.shot, power, size);
        KiSide returning = KiSide.from(rival, owner);
        Vec3 line = span(owner, p, incoming, returning);
        double gap = line.lengthVector();
        double free = gap - 2 * (incoming.radius + returning.radius);
        // tryBall's caller already resolves instant projectile collisions on a failed lock.
        if (free <= 2) return incoming.radius == 0 && rival.collide(incoming.shot, power, size);
        // A full Spirit Bomb already accounts for the collected energy. Weighting
        // its 7.5-block shell again makes it almost impossible to push back before
        // the separate 4:1 instant-collision rule applies. Use the same units both ways.
        double strength = incoming.gatheredSpirit() || returning.gatheredSpirit()
                ? Math.sqrt((double)rival.damage / power)
                : KiRival.strength(rival.damage, rival.width) / KiRival.strength(power, size);
        // Project a descending cast onto the same axis used throughout the lock.
        double start = incoming.radius > 0
                ? line.dotProduct(Vec3.createVectorHelper(incoming.shot.posX - owner.posX,
                    incoming.shot.posY - (owner.posY + owner.height * incoming.height()), incoming.shot.posZ - owner.posZ))
                    / gap + incoming.radius
                : rival.along + incoming.forward() - returning.radius;
        double fraction = Math.max(.18, Math.min(.82, (start - 2 * incoming.radius) / free));
        // Position the new ball before spawning it. Do not touch the live enemy
        // projectile until the spawn succeeds.
        if (rival.shot != returning.shot) {
            if (returning.radius > 0 && position(owner, p, incoming, returning, fraction, true) == null) return false;
            if (!owner.worldObj.spawnEntityInWorld(returning.shot)) return false;
            if (!rival.field) rival.shot.setDead();
        }
        new Clash(p, mob, owner, incoming, returning, fraction, strength);
        return true;
    }

    private static Vec3 span(EntityLivingBase body, EntityLivingBase challenger, KiSide enemy, KiSide ally) {
        return Vec3.createVectorHelper(challenger.posX - body.posX,
                challenger.posY + challenger.height * ally.height() - (body.posY + body.height * enemy.height()),
                challenger.posZ - body.posZ);
    }

    private static Vec3 position(EntityLivingBase body, EntityLivingBase challenger, KiSide enemy,
                                 KiSide ally, double split, boolean beforeSpawn) {
        Vec3 line = span(body, challenger, enemy, ally);
        double distance = line.lengthVector();
        double free = distance - 2 * (enemy.radius + ally.radius);
        if (free <= 1) return null;
        // Pressure and the sphere radii only change distance along the muzzle line.
        // Raising the seam would rotate the beam away from the opponent as it shortens.
        Vec3 axis = line.normalize();
        double contact = 2 * enemy.radius + free * split;
        Vec3 at = Vec3.createVectorHelper(body.posX + axis.xCoord * contact,
                body.posY + body.height * enemy.height() + axis.yCoord * contact, body.posZ + axis.zCoord * contact);
        if (ally.radius > 0) at = ally.placeBall(at, axis, 1, enemy.radius > 0);
        if (beforeSpawn) return at;
        if (enemy.radius > 0) at = enemy.placeBall(at, axis, -1, ally.radius > 0);
        if (ally.radius == 0) ((DbeKiWave)ally.shot).aimAt(at);
        if (enemy.radius == 0) ((DbeKiWave)enemy.shot).aimAt(at);
        return at;
    }

    private void drawBeam() {
        Vec3 at = position(body, challenger, enemy, ally, split, false);
        if (at == null) { finish(0); return; }
        if (age == 0 || age % 16 == 0)
            body.worldObj.playSoundEffect(at.xCoord, at.yCoord, at.zCoord, "jinryuudragonbc:DBC3.force",
                    age == 0 ? .72f : .28f, age == 0 ? 1f : .8f);
        // A clash is sustained contact. Only a real hit after release creates an explosion.
        double dx = challenger.posX - body.posX, dz = challenger.posZ - body.posZ;
        double flat = Math.hypot(dx, dz);
        if (flat > .01) {
            float yaw = (float)Math.toDegrees(Math.atan2(-dx, dz));
            body.renderYawOffset = body.rotationYawHead = body.rotationYaw = yaw;
        }
        double pitch = enemy.radius > 0
                ? Math.toDegrees(Math.atan2(body.posY + body.height * enemy.height()
                    - challenger.posY - challenger.height * ally.height(), flat))
                : ((DbeKiWave)enemy.shot).beamPitch();
        mob.setPressPose(pitch, (.5 - split) / .4);
        if (otherMob != null) otherMob.setPressPose(-pitch, (split - .5) / .4);
    }

    private int effort(int since) {
        return since < 0 ? 0 : Math.min(8, 1 + (age - since) / pushInterval);
    }

    private int spiritPressure(int score) {
        score += effort(allyPush) - effort(enemyPush);
        // Let two pressure beats develop. Only the losing caster, once per
        // side, can add force. Neither original projectile damage is touched.
        if (age < 10) return score;
        if (score >= 2 && enemyPush < 0 && enemy.gatheredSpirit() && mob.forms.pushSpirit()) {
            enemyPush = age;
            health = body.getHealth();
            return score - 1;
        }
        if (score <= -2 && allyPush < 0 && ally.gatheredSpirit() && otherMob != null && otherMob.forms.pushSpirit()) {
            allyPush = age;
            vitality = challenger.getHealth();
            return score + 1;
        }
        return score;
    }

    private void advance() {
        if (mob.contest != this || !a.valid() || !b.valid()
                || player != null && (player.playerNetServerHandler == null || !player.playerNetServerHandler.netManager.isChannelOpen())
                || challenger.worldObj != body.worldObj || challenger.isRiding() || PlayerMelee.driver(body) != mob
                || challenger.getDistanceSqToEntity(body) > (enemy == null ? 16 : 4096)
                || !challenger.canEntityBeSeen(body) || body.getHealth() < health
                || (player == null ? challenger.getHealth() : CombatRules.vitality(player)) < vitality
                || enemy != null && (enemy.shot.isDead || ally.shot.isDead
                        || !DbeKiBlast.permits(enemy.shot, challenger) || !DbeKiBlast.permits(ally.shot, body))) {
            finish(0);
            return;
        }
        a.hold();
        b.hold();
        age++;
        // At equal power five valid clicks per second hold a melee draw.
        // Sustained ki pressure keeps its slower cadence.
        int interval = enemy == null ? 4 : 7;
        int score = player == null ? bias * (age / 5) : taps - age / interval + bias * (age / 20);
        mob.getLookHelper().setLookPositionWithEntity(challenger, 60, 60);
        body.motionX = body.motionY = body.motionZ = 0;
        if (enemy == null) {
            ExchangeBeat.play(body, player, age);
        } else {
            score = spiritPressure(score);
            split += (.5 - .40 * score / LEAD - split) * .21;
            drawBeam();
            if (mob.contest != this) return;
        }
        if (player != null && age % 2 == 0) PlayerMelee.meter.accept(player, score * 100 / LEAD);
        if (Math.abs(score) >= LEAD || age >= (enemy == null ? 48 : player == null ? 32 : 64)) finish(Integer.signum(score));
    }

    private void finish(int result) {
        if (!active.remove(challenger, this)) return;
        anchors.remove(body);
        anchors.remove(challenger);
        if (otherMob != null && otherMob.contest == this) {
            otherMob.contest = null;
            if (!otherMob.reaction.occupied()) otherMob.cancelAction();
        }
        if (enemy == null) RushGate.lock(player);
        mob.contest = null;
        if (!mob.reaction.occupied()) mob.cancelAction();
        if (player != null && player.playerNetServerHandler != null) PlayerMelee.signal.accept(player, enemy == null && result > 0 ? "WIN" : "END");
        if (enemy != null) {
            ally.finish(result > 0, body);
            enemy.finish(result < 0, challenger);
            if (result != 0 && body.isEntityAlive() && !mob.reaction.occupied()) {
                String pose = enemy.pressAction();
                float pitch = mob.pressPitch();
                mob.startAction(("ki_press_ball".equals(pose) ? "ki_press" : pose)
                        + (result < 0 ? "_win" : "_loss"), 7);
                mob.setPressPose(pitch, 0);
                // The contest cleared the caster's normal descent on entry.
                // Resume it after the winning push, without cancelling a loser's knockback.
                if (!body.onGround && result < 0) mob.recoverSpiritBomb(8);
            }
            return;
        }
        if (result < 0) {
            mob.startAction("exchange_finish", 8);
            double before = CombatRules.vitality(player);
            float damage = (float)mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
            new HitResponse.Strike(mob, player).melee(player, damage);
            if (CombatRules.vitality(player) < before) {
                double d = Math.max(.1, player.getDistanceToEntity(body));
                player.motionX = (player.posX - body.posX) / d * 1.2;
                player.motionZ = (player.posZ - body.posZ) / d * 1.2;
                player.motionY = .36;
                player.velocityChanged = true;
                DbeKiImpact.contact(body, player, DbeKiImpact.HEAVY, .63f);
            }
        }
    }
}
