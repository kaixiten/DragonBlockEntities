package com.dragonblockentities.entity;

import com.dragonblockentities.presentation.FighterEffects;
import com.dragonblockentities.roster.LookCatalog;
import java.util.List;

import com.dragonblockentities.lib.DbeLog;
import com.dragonblockentities.model.ModelAssets;
import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.IAnimationTickable;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.manager.AnimationData;
import com.dragonblockentities.internal.gecko.core.manager.AnimationFactory;

import JinRyuu.DragonBC.common.Npcs.EntityDBC;

/**
 * Base class of every mob in this mod.
 *
 * <p>{@link NpcBrain} and {@link SkillExecutor} drive combat on the server.
 * GeckoLib renders the synchronized actions. A concrete mob only has to
 * return its {@link MobProfile} and show up in the roster.</p>
 *
 * <p>Animation layout: a "main" controller drives the looping state machine
 * (idle/walk/run/fly/hurt/death) and an "action" controller plays one-shot clips (punches and ki
 * casts) that must not be interrupted by movement.</p>
 */
public abstract class DbeMobEntity extends EntityDBC implements IAnimatable, IAnimationTickable {

    // ---------------------------------------------------------------- data watcher
    // Keep the public and protected constants available to existing integrations.
    protected static final int DW_STATE = EntitySync.STATE, DW_SKILL = EntitySync.SKILL;
    protected static final int DW_ACTION = EntitySync.ACTION, DW_ACTION_ID = EntitySync.ACTION_ID;
    protected static final int DW_BURST = EntitySync.BURST, DW_CAST = EntitySync.CAST;
    private static final int DW_VISUALS = EntitySync.VISUALS, DW_GRIP = EntitySync.GRIP;
    int nextTimeSkip;
    TimeSkip timeSkip;
    int nextHammer;
    DbeHammer hammer;
    void setHammerAway(boolean away) { setVisualBit(EntitySync.HAMMER_AWAY,away); }
    public boolean hammerAway() { return visualBit(EntitySync.HAMMER_AWAY); }
    public static final String OUTFIT_TAG = "DbeOutfitWear";
    public static final int STATE_CASTING = EntitySync.CASTING;
    public static final int STATE_FLYING = EntitySync.FLYING;
    public static final int STATE_ACTION = EntitySync.ACTION_LOCK;
    private static final byte STATUS_KAIOKEN_CALL = 82;
    private ClientMotion clientMotion;

    /**
     * CN: 近战距离阈值 —— **全项目唯一的一套**，以前散落着 1.9 / 2.0 / 2.0 三个值，
     *     停步、锁移动、进近战姿态、真正出拳各用各的，体型一变就出现"贴脸打不到人"。
     *     现在统一：进入近战（brain/meleeStance）用 MELEE_ENTER_DISTANCE，
     *     停步/锁移动用略小的 MELEE_STOP_DISTANCE（留 0.1 格滞回，避免在边界上抖）。
     * EN: The single set of melee thresholds. Previously 1.9/2.0/2.0 were scattered across
     *     stop / lock / stance / strike, so a size change produced "adjacent but can't hit".
     */
    /** 进入近战状态/允许出拳的最大距离（格，实体位置距离）。 */
    public static final float MELEE_ENTER_DISTANCE = 2.2F;

    // Only for canceling uncommitted air strikes after a target escapes.
    // The attack still needs its own stricter range at startup and contact.
    boolean outsideAirWindup(EntityLivingBase target) {
        return air.active() && !target.onGround && getDistanceSqToEntity(target) > 3.3 * 3.3;
    }
    /** 停步并锁定移动的距离，比进入距离略小，形成滞回。 */
    public static final float MELEE_STOP_DISTANCE = 2.0F;

    /**
     * CN: 飞行续航 / 冷却（tick）。原来写死 120 / 160 —— 冷却比续航长 40 tick，
     *     会出现"飞一半没气掉下来"。现在冷却 = 续航 + 落地缓冲，续航期间可被续飞规则延长。
     * EN: Flight duration / cooldown. Was hardcoded 120/160, so the cooldown outlasted the
     *     flight and mobs dropped mid-chase. Cooldown now = duration + a short landing buffer.
     */
    /** 一次起飞的续航 tick。 */
    public static final int FLIGHT_DURATION_TICKS = 120;
    /** 目标仍在空中时每次续飞的最小剩余 tick。 */
    public static final int FLIGHT_SUSTAIN_TICKS = 40;
    /** 两次起飞之间的冷却，必须 >= 续航，否则会飞一半没气。 */
    public static final int FLIGHT_COOLDOWN_TICKS = FLIGHT_DURATION_TICKS + 20;

    /** Keep the inherited anger value consistent while the brain has a target. */
    public static final int ANGER_KEEP_ALIVE = 400;
    /** 保底刷新时的随机抖动上限，避免所有怪物同一 tick 同步。 */
    public static final int ANGER_KEEP_ALIVE_JITTER = 400;

    private final AnimationFactory factory = new AnimationFactory(this);

    private String pendingAction = null;
    private int actionTicks = 0;
    private int burstTicks = 0;
    final CombatKi ki = new CombatKi(this);
    final CombatMind mind = new CombatMind(this);
    final CombatDuel duel = new CombatDuel(this);
    final AerialCombat air = new AerialCombat(this);
    final MovingTarget pursuit = new MovingTarget(this);
    private final SkillExecutor skills = new SkillExecutor(this);
    public final FighterForms forms = new FighterForms(this);

    void fitForm(float w, float h) {
        double x=posX, y=posY, z=posZ;
        setSize(w,h);
        setPosition(x,y,z);
    }

    protected DbeMobEntity(World world) {
        super(world);
        MobProfile profile = getProfile();
        this.experienceValue = profile.experienceValue;
        SelectedRoster.Look appearance = SelectedRoster.get(profile.registryName);
        if (appearance!=null) this.setSize(appearance.width, appearance.height);
        else this.setSize(profile.width, profile.height);
        // 关掉 DBC 自带的飞行：它的空中移动不做方块碰撞，实测会出现"人一半陷在方块里"
        // （而且陷住之后就不再攻击了，只能杀掉重召）。移动交给原版地面 AI。
        this.canFly = false;
        // 关掉 DBC 自带的气功：它是"看见目标就到点直接喷"，没有任何蓄力动作/特效可挂钩
        // （实测就是"直接发射，蓄力毛都没有"）。气功统一走本 mod 的技能系统：
        // 蓄力(动画 + 手上聚气点) → 发射。
        this.canFireKiAttacks = false;
        this.aggressive = profile.aggressive;
        this.texture = profile.textureKey;
        getNavigator().setCanSwim(true);
    }

    /** The data driven definition of this mob. Implemented by the generated roster classes. */
    public abstract MobProfile getProfile();

    @Override
    protected void entityInit() {
        super.entityInit();
        EntitySync.register(dataWatcher);
    }

    public void setCastTimer(int ticks) { EntitySync.writeCast(dataWatcher, ticks); }

    public int castTimerTicks() { return EntitySync.castTime(dataWatcher.getWatchableObjectInt(DW_CAST)); }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        MobProfile p = getProfile();
        getEntityAttribute(SharedMonsterAttributes.maxHealth).setBaseValue(p.maxHealth);
        getEntityAttribute(SharedMonsterAttributes.attackDamage).setBaseValue(p.attackDamage);
        getEntityAttribute(SharedMonsterAttributes.movementSpeed).setBaseValue(p.movementSpeed);
        getEntityAttribute(SharedMonsterAttributes.followRange).setBaseValue(48.0D);
    }

    // ---------------------------------------------------------------- state

    protected boolean stateBit(int mask) {
        return (dataWatcher.getWatchableObjectByte(DW_STATE) & mask) != 0;
    }

    private void setStateBit(int mask, boolean on) {
        byte v = dataWatcher.getWatchableObjectByte(DW_STATE);
        byte n = (byte) (on ? (v | mask) : (v & ~mask));
        if (v != n) dataWatcher.updateObject(DW_STATE, Byte.valueOf(n));
    }

    public boolean isCasting() { return stateBit(STATE_CASTING); }

    public int getCastingSkill() { return Math.max(-1, dataWatcher.getWatchableObjectInt(DW_SKILL)); }

    // DW_SKILL is free during follow-through. -1 is idle, values below -1
    // carry the successful shot's skill and the action clock at launch.
    // Both values travel in the existing NPC+ host frame, even to late observers.
    void markKiRelease(Skill skill) {
        if (!isActionLocked() || isCasting() || kiReleaseAge() >= 0) return;
        dataWatcher.updateObject(DW_SKILL, EntitySync.release(actionTicks, skill.id));
    }

    public int kiReleaseAge() {
        return isActionLocked() ? EntitySync.releaseAge(dataWatcher.getWatchableObjectInt(DW_SKILL),
                dataWatcher.getWatchableObjectInt(DW_ACTION)) : -1;
    }

    public Skill releasedKiSkill() {
        int id = EntitySync.releaseSkill(dataWatcher.getWatchableObjectInt(DW_SKILL));
        return id >= 0 && isActionLocked() ? SkillRegistry.byId(id) : null;
    }

    private void clearKiRelease() {
        if (dataWatcher.getWatchableObjectInt(DW_SKILL) < -1) dataWatcher.updateObject(DW_SKILL, -1);
    }

    public void setCasting(boolean casting, int skillId) {
        setStateBit(STATE_CASTING, casting);
        dataWatcher.updateObject(DW_SKILL, Integer.valueOf(casting ? skillId : -1));
    }

    public boolean isActionLocked() { return stateBit(STATE_ACTION); }

    /** CN: 立即结束当前动作动画。 EN: Stop the current one-shot action immediately. */
    public void cancelAction() {
        if (timeSkip != null) timeSkip.end();
        if (KiBarrier.remaining(this) > 0) barrier.release(combatHost == null ? this : combatHost);
        clearKiRelease();
        companion.rescue.stopFollowUp();
        footwork.clear();
        punchTarget = null;
        breakKick = false;
        actionTicks = 0;
        dataWatcher.updateObject(DW_ACTION, 0);
        meleeActionLock = false;
        setStateBit(STATE_ACTION, false);
        pendingAction = null;
    }

    public boolean blinkReply() {
        return isActionLocked() && "lead_jab".equals(getCurrentAction())
            && (dataWatcher.getWatchableObjectInt(DW_ACTION_ID) & EntitySync.BLINK_REPLY) != 0;
    }
    private DbeKiBlast launchedSpirit;

    void followSpirit(DbeKiBlast shot) { launchedSpirit = shot; }

    private void updateSpiritFollow() {
        if (launchedSpirit == null) return;
        if (!"ki_press_throw".equals(getCurrentAction())) {
            launchedSpirit = null;
            return;
        }
        boolean follow = !launchedSpirit.isDead && launchedSpirit.ticksExisted < 50
                && !reaction.occupied() && spiritRecovery > 0 && isEntityAlive();
        int id = dataWatcher.getWatchableObjectInt(DW_ACTION_ID);
        int next = follow ? id | EntitySync.THROW_FOLLOW : id & ~EntitySync.THROW_FOLLOW;
        if (next != id) dataWatcher.updateObject(DW_ACTION_ID, next);
        if (!follow) launchedSpirit = null;
    }

    /** Scoped to one render, without deferring the server's contact tick. */
    public boolean renderApproach(boolean active) {
        return playback != null && playback.renderApproach(active);
    }

    boolean holdingReplyPose() { return clientMotion != null && clientMotion.holdReply(); }

    public int basicMeleeSet() {
        return EntitySync.meleeSet(dataWatcher.getWatchableObjectInt(DW_ACTION_ID));
    }

    // Keep the low 16 action bits and four style bits intact. Signed aim and
    // pressure travel with the existing action frame, including over the NPC+ bridge.
    void setPressPose(double pitch, double pressure) {
        int aim = (int)Math.round(MathHelper.clamp_double(pitch, -72, 72) / 2);
        int load = (int)Math.round(MathHelper.clamp_double(pressure, -1, 1) * 15);
        int id = dataWatcher.getWatchableObjectInt(DW_ACTION_ID);
        int next = EntitySync.press(id, aim, load);
        if (id != next) dataWatcher.updateObject(DW_ACTION_ID, next);
    }

    public float pressPitch() {
        return EntitySync.pitch(dataWatcher.getWatchableObjectInt(DW_ACTION_ID));
    }

    public float pressLoad() {
        return EntitySync.pressure(dataWatcher.getWatchableObjectInt(DW_ACTION_ID));
    }

    public static boolean isPressHold(String action) {
        return "ki_press_single".equals(action) || "ki_press_ball".equals(action) || "ki_press_wave".equals(action);
    }

    /** Starts a one-shot animation; returns false while another action still runs. */
    public boolean startAction(String animationName, int ticks) {
        return startAction(animationName, ticks, 0);
    }

    private static final String[] LINKED = { null, "pair_link_1", "pair_link_2", "pair_link_3",
        "pair_link_4", "pair_link_5", "pair_link_6", "pair_link_7", "pair_link_8", "pair_link_9", "pair_link_10" };

    int actionBeat(String action) {
        if (!(isPair(action) || "recover".equals(action)) || !isActionLocked()) return 0;
        int frame = dataWatcher.getWatchableObjectInt(DW_ACTION_ID);
        int beat = EntitySync.linkedBeat(frame);
        return beat < LINKED.length && action.equals(ActionIds.name(EntitySync.clip(frame))) ? beat : 0;
    }

    MeleeTiming timingForAction(String action) {
        return MeleeTiming.forBeat(currentModelKey(), action, actionBeat(action));
    }

    // A flight update may arrive mid-kick. Use the same replicated beat for
    // both the clip and the clock, even if the fighter takes off or lands.
    public boolean airborneMeleePose(String action) {
        if ("pair_finish_kick".equals(action)) {
            int beat = actionBeat(action);
            if (beat > 0) return action.equals(FighterCombo.AIR_TURN.move(beat));
        }
        return flyingPose();
    }

    public String linkedMeleeClip(String action) {
        int beat = actionBeat(action);
        if (beat == 0) return null;
        if ("recover".equals(action)) return beat == 2 ? "pair_reply_2" : beat == 7 ? "pair_reply_7" : null;
        // A shorter route still ends with a full follow-through, never a mid-chain jab.
        return FighterCombo.finisher(action) ? LINKED[LINKED.length - 1] : LINKED[beat];
    }

    /** Entry into the finishing move, including the ninth link of the long route. */
    public String finisherEntry() {
        int frame = dataWatcher.getWatchableObjectInt(DW_ACTION_ID);
        int beat = EntitySync.linkedBeat(frame);
        if (beat < 2 || beat >= LINKED.length || !FighterCombo.finisher(ActionIds.name(EntitySync.clip(frame))))
            return null;
        if (beat == 3) return "pair_reply_2";
        if (beat == 8) return "pair_reply_7";
        return LINKED[beat - 1];
    }

    boolean startAction(String animationName, int ticks, int linkedBeat) {
        int id = ActionIds.id(animationName);
        if (id == 0) {
            DbeLog.warn("unknown action animation: " + animationName);
            return false;
        }
        boolean meleeAnimation = animationName.equals("combo1") || animationName.equals("combo2")
            || isRush(animationName);
        // CN: 近战连段允许覆盖上一段动作锁，否则 combo2 永远起不来。
        // EN: Allow the next melee combo to replace the previous melee action lock.
        if (KiBarrier.remaining(this) > 0) {
            if (!strikeClip(animationName) || worldObj.isRemote) return false;
            barrier.shatter(combatHost == null ? this : combatHost);
        } else if (stateBit(STATE_ACTION) && actionTicks > 2 && !(meleeAnimation && meleeActionLock)) return false;
        clearKiRelease();
        this.meleeActionLock = meleeAnimation;
        pendingAction = animationName;
        actionTicks = Math.max(1, ticks);
        if (MeleeTiming.basic(animationName)) {
            String key = currentModelKey();
            actionTicks = MeleeTiming.forBeat(key, animationName, linkedBeat).duration(animationName, actionTicks);
            SelectedRoster.Look look = SelectedRoster.get(key);
            if (look != null && !companion.rescue.active()) {
                int set = look.meleeBank.basicIndex();
                if (set > 0) id = EntitySync.withMeleeSet(id, set);
            }
        }
        // 动画**名字**必须同步（客户端只认编号）；tick 数给动作锁和蓄力进度用
        if (linkedBeat > 0 && linkedBeat < LINKED.length && (isPair(animationName)
                || "recover".equals(animationName) && (linkedBeat == 2 || linkedBeat == 7))) {
            id = EntitySync.withLinkedBeat(id, linkedBeat);
        }
        dataWatcher.updateObject(DW_ACTION_ID, Integer.valueOf(id));
        dataWatcher.updateObject(DW_ACTION, Integer.valueOf(actionTicks));
        setStateBit(STATE_ACTION, true);
        return true;
    }

    /** 当前一次性动作动画名：两侧都从 dataWatcher 的编号还原（服务端字段同步不过去） */
    public String getCurrentAction() {
        return ActionIds.name(EntitySync.clip(dataWatcher.getWatchableObjectInt(DW_ACTION_ID)));
    }

    public int actionTicks() { return actionTicks; }

    public int burstTicks() { return EntitySync.burstTime(dataWatcher.getWatchableObjectInt(DW_BURST)); }
    public boolean gatheringKi() { return isActionLocked() && "ki_focus".equals(getCurrentAction()); }
    public boolean empowered() { return stateBit(EntitySync.EMPOWERED); }
    void syncEmpowered(boolean active) { setStateBit(EntitySync.EMPOWERED, active); }

    /** Form selects the materials. Only an active charge, burst or timed mode can light them. */
    public float auraScale() {
        if (!isEntityAlive()) return 0;
        if (forms.remaining()>0 && !forms.returningToBase()) return 1.05F + .45F*(1-forms.remaining()/24F);
        if (!hasAnyAura()) return 0;
        if (gatheringKi() && !forms.returningToBase()) return 1.55F;
        if (isChargingKi() && isChargeVisualActive()) return 1.30F;
        if (empowered()) return 1.25F;
        return burstTicks() > 0 ? 1 : 0;
    }

    // A transformation pose can outlast its synced burst. Keep its fade on
    // the same side of the water pass without extending the actual effect.
    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    private int auraFinishUntil;

    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public boolean hasRenderAura() {
        if (!isEntityAlive()) return false;
        int windup = forms.remaining();
        if (windup > 0 && !forms.returningToBase()) {
            auraFinishUntil = ticksExisted + windup + FighterForms.FINISH_TICKS;
            return true;
        }
        if (ticksExisted < auraFinishUntil || auraScale() > 0 || kaiokenActive() || kaiokenWave()) return true;
        // The wake interpolates between the previous and current ticks.
        return (rushGlow(0) > .01F || rushGlow(1) > .01F) && hasAnyAura();
    }

    // Translucent water is drawn after pass 0, even when the water is far
    // behind the fighter. Its fog overwrites any flame that did not write
    // depth. Keep the aura and the opaque body together, in one Forge pass.
    @Override
    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public boolean shouldRenderInPass(int pass) {
        return pass == (!isInWater() && hasRenderAura() ? 1 : 0);
    }

    public void auraBurst(int ticks) {
        burstTicks = ticks;
        EntitySync.writeBurst(dataWatcher, ticks);
    }

    private String combatTeam = "";
    public final Companion companion = new Companion(this);
    public final EnemySquad squad = new EnemySquad(this);

    public void setCombatTeam(String team) {
        combatTeam = team == null ? "" : team;
    }

    public String combatTeam() { return combatTeam; }

    @Override
    public void writeEntityToNBT(net.minecraft.nbt.NBTTagCompound nbt) {
        super.writeEntityToNBT(nbt);
        EntityPersistence.write(this, nbt);
    }

    @Override
    public void readEntityFromNBT(net.minecraft.nbt.NBTTagCompound nbt) {
        super.readEntityFromNBT(nbt);
        EntityPersistence.read(this, nbt);
    }

    // EntityDBCNeut privately broadcasts player aggression on hit AND death to
    // every neutral fighter within 32 blocks. Extend EntityDBC directly so only
    // NpcBrain handles retaliation. Reject external player targets at all three
    // vanilla entry points, without displacing a legitimate combat target.
    @Override public void setAttackTarget(EntityLivingBase target) {
        if (combatHost != null && target != null && target != combatHost.getAttackTarget()) return;
        if (!(target instanceof EntityPlayer && companion.bound() && !companion.berserk())) super.setAttackTarget(target);
    }

    // A CNPC model is never spawned. Its host owns targeting, movement, health and damage credit.
    net.minecraft.entity.EntityLiving combatHost;
    int hostAggroRange = 64;
    private HostHit hostHit;

    public boolean avoidsHostHit(EntityLivingBase host, DamageSource source) {
        return HostHit.avoids(this, host, source);
    }

    public float noteHostHit(EntityLivingBase host, DamageSource source, float incoming) {
        if (host == null || host != combatHost) return incoming;
        if (hostHit == null || !hostHit.belongsTo(host)) hostHit = new HostHit(this, host);
        return hostHit.begin(source, incoming);
    }

    public float guardHostPunch(EntityLivingBase host, DamageSource source, float amount) {
        return hostHit != null && hostHit.belongsTo(host) ? hostHit.guard(source, amount) : amount;
    }

    void finishHostHit(EntityLivingBase host) {
        if (hostHit != null && hostHit.belongsTo(host)) hostHit.finish();
    }

    public void tickHost(net.minecraft.entity.EntityLiving host, double damage) {
        tickHost(host, damage, 64);
    }

    public void tickHost(net.minecraft.entity.EntityLiving host, double damage, int aggroRange) {
        if (combatHost != host) hostHit = null;
        combatHost = host;
        hostAggroRange = aggroRange;
        ticksExisted = host.ticksExisted;
        setPositionAndRotation(host.posX, host.posY, host.posZ, host.rotationYaw, host.rotationPitch);
        prevPosX = host.prevPosX;
        prevPosY = host.prevPosY;
        prevPosZ = host.prevPosZ;
        rotationYawHead = host.rotationYawHead;
        renderYawOffset = host.renderYawOffset;
        motionX = host.motionX;
        motionY = host.motionY;
        motionZ = host.motionZ;
        onGround = host.onGround;
        fallDistance = host.fallDistance;
        setHealth(getMaxHealth() * host.getHealth() / Math.max(1f, host.getMaxHealth()));
        getEntityAttribute(SharedMonsterAttributes.attackDamage).setBaseValue(damage);
        if (getAttackTarget() != host.getAttackTarget()) {
            brain.stopCombat();
            setAttackTarget(host.getAttackTarget());
        }
        // Display drivers do not run the native entity's onLivingUpdate.
        setVisualBit(EntitySync.ALERT, getAttackTarget() != null && getAttackTarget().isEntityAlive());
        finishHostHit(host);
        // The display model never runs onLivingUpdate, including flight detection.
        air.observe(getAttackTarget());
        // PathNavigate checks the driver's footing when finding a route, then
        // the NPC's footing when advancing it. NPC+ can clear its flag even on
        // level terrain; repair it only for a fighter standing on a real floor.
        if (!onGround && !getProfile().role.ordinary() && !isFlightActive() && MovingTarget.grounded(host))
            onGround = true;
        tickCombat();
        syncHostPosition();
        host.motionX = motionX;
        host.motionY = motionY;
        host.motionZ = motionZ;
        host.rotationYaw = rotationYaw;
        host.rotationPitch = rotationPitch;
        host.renderYawOffset = renderYawOffset;
        host.rotationYawHead = rotationYawHead;
        host.fallDistance = fallDistance;
        if (!getNavigator().noPath()) {
            if (!host.onGround && onGround && brain.state() == NpcBrain.State.CHASE && !isFlightActive()
                    && !getProfile().role.ordinary() && MovingTarget.grounded(host)) host.onGround = true;
            if (host.getNavigator().getClass() != getNavigator().getClass()) {
                // NPC+ flying navigation casts setPath's argument to NPCPath.
                // Keep the driver's ground route, passing just its next point to
                // the host. Asking the flying navigator to replan would cut over walls.
                host.getNavigator().clearPathEntity();
                getNavigator().onUpdateNavigation();
                getMoveHelper().setMoveTo(posX, posY, posZ, 0);
                if (!getNavigator().noPath()) {
                    net.minecraft.util.Vec3 point = getNavigator().getPath().getPosition(host);
                    if (point != null && pursuit.runToWaypoint(point)) {
                        host.motionX = host.motionZ = 0;
                    } else if (point != null) {
                        host.getMoveHelper().setMoveTo(point.xCoord, point.yCoord, point.zCoord, 1);
                    }
                }
            } else if (host.getNavigator().getPath() != getNavigator().getPath())
                host.getNavigator().setPath(getNavigator().getPath(), 1);
        } else {
            host.getNavigator().clearPathEntity();
            if (brain.state() != NpcBrain.State.CHARGE && !pursuit.movedThisTick()
                    && getMoveHelper().isUpdating() && getMoveHelper().getSpeed() > 0
                    && (getProfile().role != CombatRole.CIVILIAN || brain.state() == NpcBrain.State.RESCUE)
                    && !strikeCommitted() && !isActionLocked() && getAttackTarget() != null) {
                EntityLivingBase target = getAttackTarget();
                host.getMoveHelper().setMoveTo(target.posX, hasFlightAbility() ? target.posY : host.posY, target.posZ, 1);
            }
        }
    }

    // A flying NPC+ host can have zero gravity. After the final approach
    // tick it can then stay just above melee footing forever. Settle only a
    // short hover above a real floor and let collisions choose the endpoint.
    private void landCombatHost() {
        // The driver's navigator accepts support within .08, even before
        // collision. Read the host's actual footing for the final fraction.
        if (combatHost.onGround || air.active() || !hasFlightAbility() || combatHost.hurtTime > 0
                || brain.state() != NpcBrain.State.CHASE && brain.state() != NpcBrain.State.MELEE
                || isActionLocked() || isCasting() || strikeCommitted() || scriptedTicks > 0
                || reaction.holdingGround() || reaction.occupied() || reaction.underBeam()
                || motionY > .001 || motionY < -.09 || combatHost.isRiding()
                || combatHost.riddenByEntity != null || combatHost.isInWater()) return;
        EntityLivingBase target = getAttackTarget();
        if (!(target instanceof EntityPlayer)) return;
        double offset = Math.abs(target.boundingBox.minY - boundingBox.minY);
        if (offset > 1.1 || onGround && offset < .001) return;
        // A purely horizontal player step can clear onGround for the whole
        // chase. Confirm support under the feet without changing that flag.
        // An explicitly flying player can skim the very same runway.
        if (!target.onGround && (AerialCombat.playerFlying((EntityPlayer)target)
                || !MovingTarget.grounded(target))) return;
        AxisAlignedBB sole = AxisAlignedBB.getBoundingBox(posX-.05, boundingBox.minY-1.08, posZ-.05,
                posX+.05, boundingBox.minY, posZ+.05);
        if (!worldObj.getCollidingBoundingBoxes(combatHost, sole).isEmpty())
            moveInFlight(0, -.34, 0);
    }

    private void syncHostPosition() {
        if (combatHost != null && (posX != combatHost.posX || posY != combatHost.posY || posZ != combatHost.posZ))
            combatHost.setPosition(posX, posY, posZ);
    }

    public void detachHost() {
        brain.stopCombat();
        setVisualBit(EntitySync.ALERT, false);
        air.observe(null);
        pursuit.observe(null, false);
        interruptForHit();
        forms.detachHost();
        combatHost = null;
        hostAggroRange = 64;
        hostHit = null;
    }

    // Server and client must agree when to hand off to another animation.
    public boolean usesFlightTrack() {
        if (!isActionLocked()) return !isCasting();
        String action = getCurrentAction();
        // Finish the approach before a grab. A confirmed hold then owns both bodies.
        if ("grab".equals(action)) return dataWatcher.getWatchableObjectInt(DW_GRIP) < 0;
        return performingPair() || "lead_jab".equals(action) || "cross_punch".equals(action)
                || "recover".equals(action);
    }

    public boolean trackingFastTarget() {
        // Keep publishing the real separation while the victim flies away.
        // Stopping on contact snaps the attacker back to its lagging vanilla position.
        if (isActionLocked() && "vanish_kick".equals(getCurrentAction())) return true;
        if (air.active()) return false; // FlightFrame goes only to the chased player.
        return pursuit.movedThisTick() || performingStrike() && (pursuit.chasingRunner(getAttackTarget())
                || pursuit.followingStrike() && strikeCommitted());
    }

    /** Injury and fatigue use current health. Only clothing remembers past damage. */
    public static int injuryStage(float health, float maximum) {
        if (!(maximum > 0) || health > .75F * maximum) return 0;
        float ratio = health / maximum;
        return ratio <= .1F ? 4 : ratio <= .25F ? 3 : ratio <= .5F ? 2 : 1;
    }

    public int outfitWear() {
        return EntitySync.wear(dataWatcher.getWatchableObjectInt(DW_VISUALS));
    }

    /** Restore one fighter or one detached UI preview. Never share state between looks. */
    public void setOutfitWear(int value) {
        if (value < 0 || value > 4) value = 0;
        if (value > 0) {
            FighterPowers.Trait trait = powers.trait();
            if (trait == FighterPowers.Trait.BUU || trait == FighterPowers.Trait.ZAMASU) value = 0;
        }
        int bits = dataWatcher.getWatchableObjectInt(DW_VISUALS);
        int next = EntitySync.withWear(bits, value);
        if (bits != next) dataWatcher.updateObject(DW_VISUALS, next);
    }

    public void rememberOutfit(float health, float maximum) {
        if (!(health > 0)) return;
        int stage = injuryStage(health, maximum);
        if (stage > outfitWear()) setOutfitWear(stage);
    }

    /** During an active fight the AI task sends the outfit with movement and pose. */
    public boolean drivingHost(net.minecraft.entity.EntityLiving host) {
        return combatHost == host;
    }

    // Keep the outfit when the AI releases its combat effects.
    public int[] hostResetFrame() {
        return EntitySync.reset(dataWatcher.getWatchableObjectInt(DW_VISUALS));
    }

    // The host's existing metadata already occupies these watcher indices.
    public int[] hostFrame() {
        return EntitySync.capture(dataWatcher);
    }

    public void applyHostFrame(int[] state) {
        EntitySync.apply(dataWatcher, state);
    }

    @Override public void setRevengeTarget(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer && companion.bound() && !companion.berserk())) super.setRevengeTarget(target);
    }

    @Override public void setTarget(Entity target) {
        if (!(target instanceof EntityPlayer && companion.bound() && !companion.berserk())) super.setTarget(target);
    }

    @Override protected Entity findPlayerToAttack() { return null; }

    // EntityDBC defaults to the legacy player-only AI. Run the vanilla path navigator
    // and move helper instead, with NpcBrain as the only writer of combat intent.
    @Override protected boolean isAIEnabled() { return true; }
    @Override public void lookForTarget() {}

    void blinkTo(double x, double y, double z) {
        setPositionAndUpdate(x, y, z);
        int bits = dataWatcher.getWatchableObjectInt(DW_VISUALS);
        dataWatcher.updateObject(DW_VISUALS, EntitySync.nextBlink(bits));
    }

    public int blinkSequence() { return EntitySync.blink(dataWatcher.getWatchableObjectInt(DW_VISUALS)); }
    public boolean rearStrikeBlink() { return visualBit(EntitySync.REAR); }
    void markRearStrikeBlink() { setVisualBit(EntitySync.REAR, true); }

    public void teleportBehindTarget() {
        teleportBehind(getAttackTarget(), false);
    }

    private int breakFollowUntil, breakOpponent = -1;

    void closeRiposte(EntityLivingBase target, boolean afterStep) {
        if (punchTarget != null || skills.isBusy() || skills.isWaveActive()
                || getDistanceToEntity(target) > MELEE_ENTER_DISTANCE || !air.aligned(target)
                || isActionLocked() && !"guard_hit".equals(getCurrentAction())) return;
        // A confirmed parry recovers the interrupted jab, not a skill or a throw.
        cancelAction();
        meleeCooldown = meleeComboIndex = 0;
        if (!startPunch(target, afterStep)) return;
        // Give the fighter a follow-up after a parry without making it a
        // guaranteed chain. Slow rigs keep their original recovery.
        if (!afterStep) meleeCooldown = Math.max(meleeCooldown,
                MeleeTiming.forMove(currentModelKey(), getCurrentAction()) == MeleeTiming.FIGHTER ? 9 : 12);
        else {
            // One linked follow-up on a clean break, then leave an opening
            // instead of replacing the player's stun lock with our own.
            breakOpponent = target.getEntityId();
            breakFollowUntil = ticksExisted + meleeCooldown + 3;
        }
    }

    private boolean tapOpening;

    void punishTap(EntityPlayer target) {
        if (punchTarget != null || skills.isBusy() || skills.isWaveActive() || isActionLocked()
                || !air.aligned(target) || !CombatRules.canHit(this, target)) return;
        boolean blink = counterEnergy.ready() && getProfile().canTeleport && teleportBehind(target, true);
        if (blink) {
            counterEnergy.spend();
            syncHostPosition();
            markRearStrikeBlink();
        }
        if (getDistanceToEntity(target) > MELEE_ENTER_DISTANCE) return;
        meleeCooldown = meleeComboIndex = 0;
        tapOpening = true;
        try {
            startPunch(target, true);
        } finally {
            tapOpening = false;
        }
    }

    void guardRiposte(EntityLivingBase target) {
        if (!counterEnergy.ready() || meleeCooldown > 0 || punchTarget != null || skills.isBusy() || skills.isWaveActive()
                || isActionLocked() && !"guard_hit".equals(getCurrentAction())) return;
        if (!teleportBehind(target, true)) return;
        counterEnergy.spend();
        syncHostPosition();
        cancelAction();
        meleeComboIndex = 0;
        boolean direct = target instanceof EntityPlayer && MeleeTiming.forMove(currentModelKey(), "lead_jab") == MeleeTiming.FIGHTER;
        if (startPunch(target, false, direct)) {
            markRearStrikeBlink();
            // Allow the defender to act after hitstun before linking a second strike.
            meleeCooldown = Math.max(meleeCooldown, 15);
            // The guard impact is the tell. Resolve once at the safe arrival point,
            // through the same arc, damage, block and clash checks as a normal jab.
            if (direct) {
                dataWatcher.updateObject(DW_ACTION_ID, dataWatcher.getWatchableObjectInt(DW_ACTION_ID) | EntitySync.BLINK_REPLY);
                punchWindup = 0;
                resolvePunch();
            }
        }
    }

    private boolean teleportBehind(EntityLivingBase target, boolean counter) {
        if (!moveBehind(target, counter, counter ? Math.max(1.04, (width + target.width) * .5 + .04) : 1.65)) return false;
        playSound("jinryuudragonbc:DBC3.teleport", 1, 1);
        return true;
    }

    boolean moveBehind(EntityLivingBase target, boolean counter, double distance) {
        if (worldObj.isRemote || reaction.holdingGround() || !getProfile().canTeleport || !CombatRules.canHit(this, target)) return false;
        boolean grounded = !hasFlightAbility();
        if (grounded && Math.abs(target.boundingBox.minY - boundingBox.minY) > 1) return false;
        int[] turns = counter ? new int[]{0, 25, -25, 45, -45} : new int[]{0, 45, -45, 90, -90};
        for (int turn : turns) {
            double angle = Math.toRadians(target.rotationYaw + turn);
            double x = target.posX + Math.sin(angle) * distance;
            double z = target.posZ - Math.cos(angle) * distance;
            double y = target.boundingBox.minY;
            int ix = (int)Math.floor(x), iy = (int)Math.floor(y), iz = (int)Math.floor(z);
            if (!worldObj.checkChunksExist(ix-1, iy, iz-1, ix+1, iy+2, iz+1)) continue;
            EntityLivingBase body = combatHost == null ? this : combatHost;
            AxisAlignedBB box = body.boundingBox.getOffsetBoundingBox(x - body.posX, y - body.boundingBox.minY, z - body.posZ);
            if (!worldObj.checkNoEntityCollision(box, body) || !worldObj.getCollidingBoundingBoxes(body, box).isEmpty()
                    || worldObj.isAnyLiquid(box) || worldObj.func_147470_e(box)) continue;
            if (CombatRules.obstruction(worldObj, Vec3.createVectorHelper(x, y + getEyeHeight(), z),
                    net.minecraft.util.Vec3.createVectorHelper(target.posX, target.posY + target.getEyeHeight(), target.posZ)) != null) continue;
            if (grounded ? !hasLandingSupport(box) : target.onGround
                    && worldObj.getCollidingBoundingBoxes(body, box.getOffsetBoundingBox(0, -.3, 0)).isEmpty()) continue;
            getNavigator().clearPathEntity();
            blinkTo(x, y, z);
            motionX = motionY = motionZ = fallDistance = 0;
            // A throw can end on the floor while the pursuer is still flying.
            // Re-evaluate the landing before testing a same-tick rear punch.
            if (target.onGround && air.active()) air.observe(target);
            faceEntity(target, 180, 90);
            rotationYawHead = renderYawOffset = rotationYaw;
            return true;
        }
        return false;
    }

    // A wall grazing the side of the destination must not count as a floor.
    // A planted heel is enough to punch from an edge. Landing, lunging
    // and teleporting still use the stricter support under the centre.
    @Override
    public boolean canEntityBeSeen(Entity target) {
        return CombatRules.obstruction(worldObj,
                Vec3.createVectorHelper(posX, posY + getEyeHeight(), posZ),
                Vec3.createVectorHelper(target.posX, target.posY + target.getEyeHeight(), target.posZ)) == null;
    }

    private boolean plantedForPunch() {
        AxisAlignedBB box = boundingBox;
        AxisAlignedBB sole = AxisAlignedBB.getBoundingBox(
                box.minX, box.minY - .12, box.minZ, box.maxX, box.minY, box.maxZ);
        return !worldObj.getCollidingBoundingBoxes(combatHost == null ? this : combatHost, sole).isEmpty();
    }

    boolean hasLandingSupport(AxisAlignedBB box) {
        double x = (box.minX + box.maxX) * .5, z = (box.minZ + box.maxZ) * .5;
        AxisAlignedBB foot = AxisAlignedBB.getBoundingBox(x-.05, box.minY-.3, z-.05, x+.05, box.minY, z+.05);
        return !worldObj.getCollidingBoundingBoxes(combatHost == null ? this : combatHost, foot).isEmpty();
    }

    // ---------------------------------------------------------------- profile-driven state

    /** Translate only the generated companion suffix on the client. The
     * server and NBT retain the owner's original name and model identity. */
    @Override public String getCommandSenderName() {
        String raw=super.getCommandSenderName();
        if(worldObj==null || !worldObj.isRemote || !hasCustomNameTag() || !raw.startsWith("§b")) return raw;
        int i=raw.indexOf(" · ",2);
        if(i<3) return raw;
        LookCatalog.Look look=LookCatalog.get(currentModelKey());
        if(look==null) return raw;
        String suffix=raw.substring(i+3), person=PartnerStory.person(look);
        if(suffix.equals(person)) return raw.substring(0,i+3)+com.dragonblockentities.DbeText.text(person);
        if(suffix.equals(look.label)) return raw.substring(0,i+3)+com.dragonblockentities.DbeText.look(look.key);
        return raw;
    }

    public String currentModelKey() {
        String form=forms==null?null:forms.key();
        return form==null || form.equals(getProfile().registryName) ? getProfile().modelKey : form;
    }

    public String currentTextureKey() {
        String form=forms==null?null:forms.key();
        return form==null || form.equals(getProfile().registryName) ? getProfile().textureKey : form;
    }

    public float[] currentScale() {
        SelectedRoster.Look appearance = SelectedRoster.get(forms.key());
        float[] scale = appearance==null ? getProfile().modelScale : appearance.scale;
        return forms.size()==1 ? scale : new float[]{scale[0]*forms.size()};
    }

    public AuraStyle auraStyle() {
        return resolveAura(AuraStyle.byId(EntitySync.aura(dataWatcher.getWatchableObjectByte(DW_STATE))));
    }

    AuraStyle resolveAura(AuraStyle style) {
        // Local display actors do not receive spawn metadata. BASE is also the
        // default in old saves and before the first NPC+ frame. A BASE look
        // keeps its own profile colour (including evolved Vegeta).
        if (forms != null && (style == AuraStyle.BASE || forms.friezaLine()
                && (style == AuraStyle.FRIEZA_GOLD || style == AuraStyle.FRIEZA_BLACK))) {
            SelectedRoster.Look look = SelectedRoster.get(forms.key());
            if (look != null) return look.aura;
        }
        return style;
    }

    // A form change selects a visual style explicitly. Ki amount and power-up never change it.
    public void setAuraStyle(AuraStyle style) {
        if (worldObj.isRemote) return;
        int flags = dataWatcher.getWatchableObjectByte(DW_STATE) & 0xff;
        int value = EntitySync.withAura(flags, style == null ? 0 : style.id);
        if (flags != value) dataWatcher.updateObject(DW_STATE, (byte)value);
    }

    /** Visual profile for either end of a form transition, independent of spawn stats. */
    public static MobProfile auraProfile(String key) {
        return MobProfiles.byName().get(key);
    }

    // A fighter spawned in a higher form keeps its original combat profile
    // when reverting. Resolve the base light against the displayed form.
    private MobProfile baseAuraProfile() {
        MobProfile spawn = getProfile();
        if (forms == null) return spawn;
        String key = forms.key();
        if (key.equals(spawn.registryName)) return spawn;
        return MobProfiles.byName().getOrDefault(key, spawn);
    }

    public int currentAuraColor() {
        AuraStyle style = auraStyle();
        return style == AuraStyle.BASE ? baseAuraProfile().auraRGB() : style.color;
    }

    /** Second aura colour (flame core / lightning glow), falls back to the primary one. */
    public int currentAuraColor2() {
        AuraStyle style = auraStyle();
        return style == AuraStyle.BASE ? baseAuraProfile().auraRGB2() : style.accent;
    }

    public boolean currentAuraLightning() {
        return baseAuraProfile().auraLightning;
    }

    public boolean hasAnyAura() {
        return auraStyle() != AuraStyle.BASE || baseAuraProfile().hasAura();
    }

    /** Inherited DBC aggression timer, independent of aura visibility. */
    public int angerLevel() {
        return angerLevel;
    }

    // ---------------------------------------------------------------- tick

    private int noSkillTicks;

    // ---- scripted movement: heavy-hit absorb / dashes / evasion ----
    private int scriptedTicks;
    private int scriptedMode; // 1 = absorb, 2 = dash, 3 = evasion
    private double scriptedDirX;
    private double scriptedDirZ;
    private double scriptedSpeed;
    private double scriptedRemaining;
    private boolean inScriptedMove;
    private int evasionDashes;
    private int evasionCooldown;
    private boolean wasOnGround = true;
    /** 普通飞行剩余 tick。 */
    private int airHoverTicks;
    // 0 = inactive, 1 = controlled descent, >1 = hold after launch.
    private int spiritRecovery;
    private int flightCooldown;
    /** 近战节流：防止父类 attackTime + 动作锁叠加导致出拳过慢。 */
    private int meleeCooldown;
    private EntityLivingBase punchTarget;
    final ComboFootwork footwork = new ComboFootwork(this);
    final KickLaunch kickLaunch = new KickLaunch(this);
    final SpinThrow grab = new SpinThrow(this);
    final BrolyGrab drive = new BrolyGrab(this);

    void grip(EntityLivingBase other) {
        dataWatcher.updateObject(DW_GRIP, other == null ? -1 : other.getEntityId());
    }

    public Entity gripPartner() {
        int id = dataWatcher.getWatchableObjectInt(DW_GRIP);
        return id < 0 ? null : worldObj.getEntityByID(id);
    }

    public boolean holdingForHakai() {
        return isActionLocked() && "ki_press_single".equals(getCurrentAction())
                && dataWatcher.getWatchableObjectInt(DW_GRIP) >= 0;
    }

    /** The visible action clock is replicated to each tracking client. */
    public float hakaiAge(float partial) {
        // The action lock has three grace ticks. They are not part of the effect.
        int remaining = dataWatcher.getWatchableObjectInt(DW_ACTION);
        return Math.max(0, Math.min(Hakai.TICKS, Hakai.HOLD_TICKS - remaining - 1 + partial));
    }

    public double hakaiLift(float partial) {
        Entity other = holdingForHakai() ? gripPartner() : null;
        return other == null ? 0 : Hakai.lift(this, other, hakaiAge(partial));
    }

    public boolean tossing() {
        return isCasting() && getCastingSkill() == SkillRegistry.GIANT_TOSS.id;
    }

    public boolean carryingForDrive() {
        if (!isActionLocked() || getCastingSkill() != SkillRegistry.BROLY_GRAB.id) return false;
        String action = getCurrentAction();
        return "broly_carry".equals(action) || "broly_windup".equals(action);
    }

    public float grabLift(float partial) {
        return (SpinThrow.RELEASE - castTimerTicks() - 1 + partial - SpinThrow.CATCH) / 10F;
    }

    public float grabYaw(float partial) {
        if (isCasting() && getCastingSkill() == com.dragonblockentities.skill.SkillRegistry.GRAB.id) {
            Entity partner = gripPartner();
            if (partner == null || !partner.isEntityAlive()) return 0;
            return SpinThrow.angle(SpinThrow.RELEASE - castTimerTicks() - 1 + partial);
        }
        if (!isActionLocked() || !"grab".equals(getCurrentAction())) return 0;
        int remaining = dataWatcher.getWatchableObjectInt(DW_ACTION);
        if (remaining > SkillRegistry.GRAB.animTicks - SpinThrow.RELEASE + 1) return 0;
        return SpinThrow.angle(com.dragonblockentities.skill.SkillRegistry.GRAB.animTicks - remaining - 1 + partial);
    }

    boolean beingThrown() {
        return isActionLocked() && ("grabbed".equals(getCurrentAction())
                || "hit_heavy".equals(getCurrentAction()) && gripPartner()!=null);
    }
    private int punchWindup, pairDelay;
    private double driveX, driveY, driveZ;
    private double hookX, hookZ;
    private boolean hookGround;
    private boolean driveAir;
    private double punchOriginX, punchOriginY, punchOriginZ;
    private boolean steppedIn;
    private double strikeX, strikeZ, strikeY;
    // Each short phrase has one damage check. Visual follow-through never clears hurt resistance.
    private int meleeComboIndex;

    /** True while the brain is controlling a close engagement. */
    private boolean meleeStance;
    /** 近战动作锁：允许边跑边打，不参与 shouldLockMovement。 */
    private boolean meleeActionLock;
    private int dbcAiTuneTimer;
    private final NpcBrain brain = new NpcBrain(this);
    final CounterEnergy counterEnergy = new CounterEnergy();
    final FighterPowers powers = new FighterPowers(this);
    final KiBarrier barrier = new KiBarrier();

    public void tickHostPowers(EntityLivingBase host, boolean killed) {
        if (killed || !host.isEntityAlive()) {
            powers.resetHost(host);
            return;
        }
        counterEnergy.tick();
        powers.tick(host);
    }

    // A shot can approach a passive host before NPC+ decides to fight. Its
    // unspawned model has no action clock until the Fight task starts.
    public boolean tickIdleIntake() {
        if (combatHost != null || !isActionLocked() || !(KiAbsorption.ACTION.equals(getCurrentAction())
                || KiBarrier.ACTION.equals(getCurrentAction()))) return false;
        tickActionClock();
        return true;
    }
    void sustainIntake(int remaining) {
        sustainGuard(KiAbsorption.ACTION, remaining);
    }
    void sustainGuard(String action, int remaining) {
        if (remaining>actionTicks && isActionLocked() && action.equals(getCurrentAction())) {
            actionTicks=remaining;
            dataWatcher.updateObject(DW_ACTION, actionTicks);
        }
    }
    final HitResponse reaction = new HitResponse(this);
    PlayerMelee comboContact;
    Clash contest;

    boolean meetsPunch(EntityPlayer player) {
        return punchTarget == player && punchWindup > 0 && punchWindup <= 2 && canLandStrike(player);
    }
    final PlayerEvasion evasion = new PlayerEvasion(this);
    /** 真正离地 tick 数，用于过滤台阶造成的单 tick onGround 抖动。 */
    private int airborneTicks;
    private float maxAirFall;
    /** 冲刺/脚本位移结束后短暂禁止 landing。 */
    private int suppressLandingTicks;

    public boolean isSkillSuppressed() {
        return noSkillTicks > 0;
    }

    public void suppressSkills(int ticks) {
        this.noSkillTicks = Math.max(this.noSkillTicks, ticks);
    }

    private boolean shouldLockMovement() {
        // CN: 近战动作允许移动（边跑边打）；其它动作/施法/光柱仍然锁。
        // EN: Melee actions may move; casting and other one-shot actions still lock.
        if (air.active() || footwork.active() || punchTarget instanceof EntityPlayer || duel.launch.dashing()
                || reaction.holdingGround() || reaction.occupied() || isCasting()
                || skills.inPlayerCombo() || skills.isWaveActive()) {
            return true;
        }
        EntityLivingBase melee = getAttackTarget();
        if ((brain.state() == NpcBrain.State.MELEE || brain.state() == NpcBrain.State.RESCUE) && melee != null
                && (getProfile().role.ordinary() ? OrdinaryCombat.inReach(this, melee)
                        : getDistanceToEntity(melee) < MELEE_STOP_DISTANCE)) {
            return true;
        }
        return isActionLocked() && !meleeActionLock;
    }

    /** CN: 开始一段脚本位移。 EN: Start a scripted horizontal movement. */
    private void startScriptedMove(String animation, int ticks, double dx, double dz, double distance, int mode) {
        if (mode != 1 && getProfile().role.ordinary()) return;
        if (mode != 1 && (reaction.holdingGround() || !hasFlightAbility() && !hasLandingSupport(boundingBox))) return;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4D) {
            return;
        }
        this.cancelAction();
        this.scriptedDirX = dx / len;
        this.scriptedDirZ = dz / len;
        this.scriptedRemaining = distance;
        this.scriptedSpeed = distance / Math.max(1, ticks);
        this.scriptedTicks = ticks;
        this.scriptedMode = mode;
        this.stepHeight = 1.0F;
        // Aerial retreat ends with six ticks to settle before deciding to rush back.
        this.startAction(animation, ticks + ("air_retreat".equals(animation) ? 6 : 2));
    }

    /** CN: 平滑短冲，不做瞬移。 EN: Smooth short dash, no blink. */
    public void startDashFront() { startDashFront(false); }

    void startDashFront(boolean intercept) {
        EntityLivingBase target = getAttackTarget();
        double dx = target == null ? -Math.sin(Math.toRadians(rotationYaw)) : target.posX - posX;
        double dz = target == null ? Math.cos(Math.toRadians(rotationYaw)) : target.posZ - posZ;
        if (intercept) {
            dx += duel.read.leadX();
            dz += duel.read.leadZ();
        }
        // An intercept is committed once. The normal dash still covers at most five blocks.
        boolean urgent = intercept && duel.read.recovery() == PlayerRead.Recovery.HEALTH;
        double reach = urgent ? 6.4 : intercept ? 5.6 : 5;
        double travel = Math.min(reach, Math.max(0, Math.hypot(dx, dz) - 1.6));
        startScriptedMove("dash_front", intercept ? 7 : 10, dx, dz, travel, 2);
    }

    boolean chargingSpiritBomb() {
        return isCasting() && getCastingSkill() == SkillRegistry.SPIRIT_BOMB.id;
    }

    void recoverSpiritBomb(int ticks) {
        if (onGround || !hasFlightAbility()) return;
        EntityLivingBase target = getAttackTarget();
        boolean close = target != null && target.posY <= posY + 1 && getDistanceToEntity(target) <= 10;
        spiritRecovery = close ? 1 : ticks + 1;
        motionY = fallDistance = 0;
    }

    /** Short hover for an ordinary ranged attack cast in flight. */
    public void startSpiritHover(int ticks) {
        if (!hasFlightAbility()) return;
        // CN: 玩家在地面且距离 10 格内时不悬停，避免“近距离贴地飞”。
        // EN: No hover when the grounded target is within 10 blocks.
        EntityLivingBase target = getAttackTarget();
        if (target != null && getDistanceToEntity(target) <= 10.0D
                && target.posY <= posY + 1.0D) {
            this.airHoverTicks = 0;
            return;
        }
        this.airHoverTicks = Math.max(this.airHoverTicks, ticks);
        this.fallDistance = 0.0F;
    }

    // Four vulnerable steps toward a shoulder, keeping the opponent in
    // front. Commit once so turning or backing out can beat the follow-up.
    boolean stepInside(EntityPlayer p, boolean clinch) {
        if (scriptedTicks > 0 || (!onGround && !air.active()) || !canEntityBeSeen(p)
                || reaction.holdingGround() || companion.rescue.active()) return false;
        double dx = p.posX - posX, dz = p.posZ - posZ, gap = Math.hypot(dx, dz);
        if (gap < .7 || gap > MELEE_ENTER_DISTANCE || Math.abs(p.posY - posY) > .8) return false;
        double side = clinch ? .68 : .44;
        double radius = Math.min(gap, clinch ? 1.36 : 1.58);
        double forward = gap - Math.sqrt(radius * radius - side * side);
        if (dx * duel.read.leadZ() - dz * duel.read.leadX() > 0) side = -side;
        for (int n = 0; n < 2; n++, side = -side) {
            double x = (forward * dx - side * dz) / gap;
            double z = (forward * dz + side * dx) / gap;
            if (!pursuit.laneClear(x, 0, z, air.active())) continue;
            startScriptedMove("angle_step", 4, x, z, Math.hypot(x, z), 3);
            return scriptedTicks > 0;
        }
        return false;
    }

    // A missed intercept leaves a short, vulnerable lateral recovery.
    boolean resetSpacing(EntityPlayer p) {
        if (scriptedTicks > 0 || !canEntityBeSeen(p) || (!onGround && !air.active())) return false;
        double dx = p.posX - posX, dz = p.posZ - posZ;
        double len = Math.hypot(dx, dz);
        if (len < .2) return false;
        double side = dx * duel.read.leadZ() - dz * duel.read.leadX() > 0 ? -1 : 1;
        for (int attempt = 0; attempt < 2; attempt++, side = -side) {
            double x = (-dz * side - .18 * dx) / len, z = (dx * side - .18 * dz) / len;
            if (EscapeRoute.safeStep(this, x*.5, 0, z*.5, !air.active())
                    && EscapeRoute.safeStep(this, x, 0, z, !air.active())) {
                startScriptedMove("angle_step", 4, x, z, 1, 3);
                if (scriptedTicks > 0) soundRush(false);
                meleeComboIndex = 0;
                return scriptedTicks > 0;
            }
        }
        return false;
    }

    boolean stepOutForShot(EntityLivingBase target, double distance) {
        if (scriptedTicks > 0 || !hasLandingSupport(boundingBox)) return false;
        double dx = posX - target.posX, dz = posZ - target.posZ;
        double length = Math.hypot(dx, dz);
        if (length < .1 || !EscapeRoute.clear(this, dx / length, 0, dz / length)) {
            // Directly overhead or backed against a wall. Probe a lateral exit.
            Vec3 side = EscapeRoute.choose(this, target);
            if (side == null) return false;
            dx = side.xCoord;
            dz = side.zCoord;
        }
        // tickScriptedMove rechecks collision, liquid and foot support at each step.
        startScriptedMove("evasion_back", 12, dx, dz, distance, 3);
        return scriptedTicks > 0;
    }

    void withdrawForKi(EntityLivingBase target, double distance) {
        boolean airborne = air.active() || isFlightActive();
        startScriptedMove(airborne ? "air_retreat" : "evasion_back", 12,
            posX - target.posX, posZ - target.posZ, distance, 3);
    }

    /** CN: 低血量后撤闪避。 EN: Low-health backward evasion. */
    public void startEvasionDash() {
        EntityLivingBase target = getAttackTarget();
        if (target == null) {
            return;
        }
        withdrawForKi(target, 3.0D);
    }

    /** CN: 被 Heavy Hit 击飞。 EN: Launch backward after a Heavy Hit. */
    private void startAbsorbKnockback(Entity sourceEntity, float damage) {
        if (sourceEntity == null || scriptedMode == 1) {
            return;
        }
        double ratio = damage / Math.max(1.0D, getMaxHealth());
        if (ratio < 0.05D) {
            return;
        }
        double distance = 15.0D * Math.min(2.0D, ratio / 0.05D);
        skills.cancelCast();
        this.cancelAction();
        startScriptedMove("absorb", 40, posX - sourceEntity.posX, posZ - sourceEntity.posZ, distance, 1);
    }

    void kaiokenStep(double x, double y, double z) {
        // Use vanilla collision resolution for the lunge, bypassing only our own cast lock.
        super.moveEntity(x, y, z);
        motionX = motionY = motionZ = fallDistance = 0;
    }

    // One-shot status prevents replay when a client starts tracking mid-combo.
    void startKaiokenCall() {
        worldObj.setEntityState(this, STATUS_KAIOKEN_CALL);
    }

    @Override
    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public void handleHealthUpdate(byte status) {
        if (status == STATUS_KAIOKEN_CALL) {
            if (kaiokenActive()) FighterEffects.current().charge(this, SkillRegistry.KAIOKEN_ATTACK);
            return;
        }
        super.handleHealthUpdate(status);
    }

    public boolean kaiokenActive() {
        return isCasting() && (getCastingSkill() == SkillRegistry.KAIOKEN_ATTACK.id || kaiokenWave());
    }

    public boolean kaiokenWave() {
        return isActionLocked() && "kaioken_kame".equals(getCurrentAction());
    }

    void brakeForCharge(EntityLivingBase target) {
        // A flying-capable NPC+ host can retain 91% of its horizontal speed
        // even on a level floor. Clearing the driver's path is not sufficient.
        // Only brake the part of its approach that would close the safe gap.
        // The host can hover just off the ground before DBE takes flight.
        if (combatHost == null || combatHost.hurtTime > 0 || air.active()) return;
        double dx = target.posX - posX, dz = target.posZ - posZ;
        double flat = dx * dx + dz * dz;
        if (flat < 1.0E-6) return;
        double closing = (dx * motionX + dz * motionZ) / flat;
        if (closing > 0) {
            motionX -= dx * closing;
            motionZ -= dz * closing;
        }
        combatHost.getMoveHelper().setMoveTo(posX, posY, posZ, 0);
    }

    void stopForImpact() {
        stopForImpact(false);
    }

    void stopForImpact(boolean preserveHover) {
        spiritRecovery = 0;
        // Clearing the path alone leaves the current move request and dash alive.
        motionX = motionZ = 0;
        moveForward = moveStrafing = 0;
        if (!preserveHover || onGround) airHoverTicks = 0;
        getNavigator().clearPathEntity();
        getMoveHelper().setMoveTo(posX, posY, posZ, 0);
        if (scriptedMode == 2 || scriptedMode == 3) {
            evasionDashes = 0;
            finishScriptedMove();
        }
    }

    void prepareRescue() {
        interruptForHit();
        meleeCooldown = 0;
        motionX = motionZ = 0;
        getMoveHelper().setMoveTo(posX, posY, posZ, 0);
    }

    void interruptForHit() {
        spiritRecovery = 0;
        ki.stop(false);
        skills.interruptForHit();
        scriptedTicks = scriptedMode = evasionDashes = airHoverTicks = 0;
        meleeComboIndex = 0;
        stepHeight = .6F;
        getNavigator().clearPathEntity();
        cancelAction();
    }

    // Impact displacement still collides with blocks while attack movement is locked.
    void moveFromImpact(double x, double y, double z) {
        super.moveEntity(x, y, z);
        velocityChanged = true;
    }

    private void tickScriptedMove() {
        if (scriptedTicks <= 0) {
            return;
        }
        if (scriptedRemaining <= 0.0D) {
            finishScriptedMove();
            return;
        }
        double step = Math.min(scriptedSpeed, scriptedRemaining);
        boolean adjusting = scriptedMode == 3 && "angle_step".equals(getCurrentAction());
        if (adjusting) step = Math.min(scriptedRemaining, scriptedSpeed * (scriptedTicks >= 3 ? 1.4 : .6));
        if (scriptedMode == 3 && "air_retreat".equals(getCurrentAction())) {
            // Brake over the same 12 ticks while looking at the opponent. Travel stays committed.
            step = Math.min(scriptedRemaining, scriptedSpeed * (.5 + (scriptedTicks - .5) / 12));
            EntityLivingBase target = getAttackTarget();
            if (target != null) {
                faceEntity(target, 30, 20);
                renderYawOffset = rotationYawHead = rotationYaw;
            }
        }
        if (scriptedMode == 2) {
            EntityLivingBase target = getAttackTarget();
            if (!CombatRules.canHit(this, target) || target instanceof EntityPlayer && !canEntityBeSeen(target)) {
                finishScriptedMove();
                return;
            }
            // Two fighters may dash at each other during the same tick.
            double gap = (target.posX - posX) * scriptedDirX + (target.posZ - posZ) * scriptedDirZ;
            if (gap <= 1.55) {
                finishScriptedMove();
                return;
            }
            step = Math.min(step, gap - 1.5);
        }
        if ((scriptedMode != 1 && !hasFlightAbility()
                || "angle_step".equals(getCurrentAction()) || scriptedMode == 3 && (duel.powerOpening() || duel.takingFiringLane())
                || scriptedMode == 2 && getAttackTarget() instanceof EntityPlayer)
                && !EscapeRoute.safeStep(this, scriptedDirX * step, 0, scriptedDirZ * step, !air.active())) {
            finishScriptedMove();
            return;
        }
        double beforeX = posX;
        double beforeZ = posZ;
        this.inScriptedMove = true;
        // CN: 直接调用父类 moveEntity，绕过本类/其它 AI 对冲刺位移的拦截。
        // EN: Call super.moveEntity directly so dash displacement cannot be swallowed.
        super.moveEntity(scriptedDirX * step, 0.0D, scriptedDirZ * step);
        this.inScriptedMove = false;
        if (adjusting && getAttackTarget() != null) {
            faceEntity(getAttackTarget(), 180, 90);
            rotationYawHead = renderYawOffset = rotationYaw;
        }
        double moved = Math.sqrt((posX - beforeX) * (posX - beforeX) + (posZ - beforeZ) * (posZ - beforeZ));
        if (moved < step * .4) {
            finishScriptedMove();
            return;
        }
        scriptedRemaining -= moved;
        scriptedTicks--;
        if (this.isCollidedHorizontally || scriptedRemaining <= 0.0D || scriptedTicks <= 0) {
            finishScriptedMove();
        }
    }

    private void finishScriptedMove() {
        int mode = scriptedMode;
        // A prepared shot already has its own eleven-tick windup. Do not
        // idle another six ticks after braking, or a flyer closes the lane.
        boolean settling = mode == 3 && scriptedTicks == 0 && "air_retreat".equals(getCurrentAction())
                && !duel.takingFiringLane();
        scriptedTicks = 0;
        scriptedMode = 0;
        scriptedRemaining = 0.0D;
        this.stepHeight = 0.6F;
        if (!settling) this.cancelAction();
        if (mode == 2 || mode == 3) {
            // 冲刺/后撤结束后的几 tick 不要误播 landing。
            suppressLandingTicks = 8;
        }
        if (mode == 3 && evasionDashes > 0) {
            evasionDashes--;
            if (evasionDashes > 0) {
                startEvasionDash();
            }
        }
    }

    // Vanilla fall() can already have played the impact inside super.moveEntity
    // before touchDown handles the same collision. A short throw only hits the latter.
    private int fallSoundTick = -1;

    @Override
    protected String func_146067_o(int damage) {
        if (damage <= 4 && !reaction.launched()) return super.func_146067_o(damage);
        fallSoundTick = ticksExisted;
        return CombatSounds.LAND;
    }

    boolean playedFallSound() { return fallSoundTick == ticksExisted; }

    void protectedLanding(float distance) {
        // Same big-fall threshold as func_146067_o, including Jump Boost.
        // A launch has its own contact sound in touchDown, even on short drops.
        if (playedFallSound() || reaction.launched()) return;
        net.minecraft.potion.PotionEffect jump = getActivePotionEffect(net.minecraft.potion.Potion.jump);
        float allowance = jump == null ? 0 : jump.getAmplifier() + 1;
        if (distance <= 7F + allowance) return;
        fallSoundTick = ticksExisted;
        playSound(CombatSounds.LAND, 1F, 1F);
    }

    @Override
    public void moveEntity(double x, double y, double z) {
        if (beingThrown() || tossing() || kaiokenActive() || isCasting() && (getCastingSkill() == SkillRegistry.GRAB.id
                || getCastingSkill() == SkillRegistry.BROLY_GRAB.id)) {
            motionX = motionY = motionZ = fallDistance = 0;
            return;
        }
        // DBC 父类 AI 在 super.onLivingUpdate() 里才真正调用 moveEntity。
        // 只在 onLivingUpdate 末尾清零 motion 太晚，这一 tick 的位移已经发生。
        // 所以这里直接取消水平位移，避免蓄力/发射/爆气/攻击时平移。
        if (!worldObj.isRemote && scriptedTicks > 0 && !inScriptedMove) {
            if (hasFlightAbility()) return;
            // The scripted step supplies X/Z only. Knockback and gravity still own Y.
            x = z = 0;
        }
        // A cast owns vertical movement even when the navigation AI is suspended.
        if (!worldObj.isRemote && !inScriptedMove) {
            if (chargingSpiritBomb() && hasFlightAbility()) {
                y = motionY = skills.spiritLift();
                fallDistance = 0;
            } else if (ki.charging() || isChargingKi() || skills.isWaveActive()) {
                x = z = motionX = motionZ = 0;
                if (hasFlightAbility()) {
                    motionY = 0;
                    y = onGround ? -.001D : 0;
                }
            } else if (spiritRecovery > 0 && !reaction.occupied() && !onGround && hasFlightAbility()) {
                y = motionY = spiritRecovery > 1 ? 0 : Math.max(-.24D, y);
                fallDistance = 0;
            }
        }
        // A hovering mob may receive no movement packet for many ticks. Vanilla's local
        // gravity would make it fall between packets. Airborne displacement (including
        // knockback) already arrives through the tracker's position interpolation.
        if (worldObj.isRemote && flyingPose()) {
            x = y = z = motionX = motionY = motionZ = fallDistance = 0;
        } else if (!worldObj.isRemote && !inScriptedMove && (air.holdHeight() || holdingAirStance())) {
            y = motionY = 0;
            fallDistance = 0;
        }
        if (!worldObj.isRemote && shouldLockMovement() && !inScriptedMove) {
            x = 0.0D;
            z = 0.0D;
            this.motionX = 0.0D;
            this.motionZ = 0.0D;
            this.getNavigator().clearPathEntity();
        }
        // A zero-Y move clears vanilla onGround even on a solid floor, leaving
        // a grounded fighter at air acceleration after JRMCore stops pushing.
        if (!worldObj.isRemote && y == 0 && reaction.checkBeamFooting()) y = -.001;
        super.moveEntity(x, y, z);
        if (!worldObj.isRemote && y < 0) reaction.touchDown(-y);
    }

    @Override
    public void onLivingUpdate() {
        if (!worldObj.isRemote && companion.bound()) {
            companion.party.tick();
            if (ticksExisted % 10 == 1 && PartyAccess.reconcile(this)) return;
        }
        forms.tick();
        if (worldObj.isRemote) {
            if (clientMotion == null) clientMotion = new ClientMotion();
            newPosRotationIncrements = clientMotion.beforeTravel(this, newPosRotationIncrements,
                    newPosX, newPosY, newPosZ, (float)newRotationYaw, (float)newRotationPitch, serverPosY / 32.0);
        } else {
            // Titan slams also write velocity *after* attackEntityFrom returns.
            // Resist that extra launch for this hit, without overriding other duels.
            if (ticksExisted - titanImpact <= 1 && TitanBattle.match(this, getAttackTarget())
                    && TitanBattle.qualifies(this)) {
                double lateral = Math.hypot(motionX, motionZ);
                if (lateral > .18) {
                    motionX *= .18 / lateral;
                    motionZ *= .18 / lateral;
                }
                if (motionY > .1) motionY = .1;
            }
            air.observe(getAttackTarget());
        }
        if (!worldObj.isRemote && shouldLockMovement()) {
            this.motionX = 0.0D;
            this.motionZ = 0.0D;
            this.getNavigator().clearPathEntity();
        }
        super.onLivingUpdate();
        if (!worldObj.isRemote) {
            EntityLivingBase enemy = getAttackTarget();
            setVisualBit(EntitySync.ALERT, enemy != null && enemy.isEntityAlive());
        }
        // CN: 根因6 —— EntityDBC.onLivingUpdate() 每 tick 都会
        //     movementSpeed.setBaseValue(this.moveSpeed)，把 profile 的值覆盖成 DBC 内部字段
        //     （实测属性一直是 0.699 而不是 profile 的 3.0）。
        //     必须在 super 之后把 profile 值写回去，否则 getAIMoveSpeed() 读到的一直是 DBC 的值。
        // EN: EntityDBC.onLivingUpdate() overwrites movementSpeed every tick with its own
        //     moveSpeed field, so the profile value never survived (measured 0.699 instead of 3.0).
        //     Re-apply it here, after super.
        applyProfileMoveSpeed();
        if (!worldObj.isRemote && shouldLockMovement()) {
            this.motionX = 0.0D;
            this.motionZ = 0.0D;
        }
        if (worldObj.isRemote) {
            clientMotion.afterTravel(this);
            return;
        }
        if (getHealth() <= 0.0F || isDead) {
            return;
        }
        tickCombat();
    }

    private int kickReadyAt;
    private int closeOpponent = -1;

    // One roll per approach, not per tick. Keep the timer on the fighter across
    // target switches and CNPC task restarts. Leave a dead band at the boundary.
    boolean tryBackKick(EntityPlayer player) {
        // Finish the ordinary approach before rolling a back kick. Paid
        // counters and the explicit follow-up to a throw use separate paths.
        if (closeOpponent == player.getEntityId() || getDistanceToEntity(player) > MELEE_ENTER_DISTANCE)
            return false;
        closeOpponent = player.getEntityId();
        if (ticksExisted < kickReadyAt || !getProfile().canTeleport || isSkillSuppressed()
                || isActionLocked() || meleeCooldown > 0 || strikeCommitted()
                || grab.held() || scriptedTicks > 0 || skills.isBusy() || skills.isWaveActive()
                || reaction.occupied() || reaction.holdingGround() || footwork.active() || mind.holdsBack()
                || duel.lights.active() || duel.launch.pursuing() || !duel.open(player)
                || !CombatRules.canHit(this,player) || !canEntityBeSeen(player)
                || !air.aligned(player) || getRNG().nextInt(20) != 0) return false;
        return startBackKick(player);
    }

    boolean followThrow(EntityPlayer player, double offset) {
        if (meleeCooldown > 0 || isActionLocked() || strikeCommitted() || isSkillSuppressed()
                || reaction.holdingGround() || skills.isBusy() || skills.isWaveActive()
                || !skills.ready(SkillRegistry.TELEPORT) || !ki.canPay(SkillRegistry.TELEPORT)
                || !duel.ownsExchange(player) || !duel.lights.rear()) return false;
        if (!blinkForKick(player, offset)) return false;
        skills.payForPursuit();
        if (ticksExisted < kickReadyAt) return attackEntityAsMob(player);
        kickReadyAt = ticksExisted + 200;
        armBackKick(player, false);
        return true;
    }

    private boolean startBackKick(EntityPlayer player) {
        if (!beginReadKick(player)) return false;
        armBackKick(player, false);
        return true;
    }

    private boolean breakKick;

    // The old action and its deadlines survive a failed search for a safe landing.
    boolean breakStringWithKick(EntityPlayer player) {
        if (!counterEnergy.ready()
                || !duel.open(player) && !duel.ownsExchange(player)
                || !blinkForKick(player)) return false;
        syncHostPosition();
        cancelAction();
        duel.struck(player, true);
        counterEnergy.spend();
        armBackKick(player, true);
        return true;
    }

    private void armBackKick(EntityPlayer player, boolean reversal) {
        startAction("vanish_kick", 12);
        breakKick = reversal;
        punchTarget = player;
        punchOriginX = posX;
        punchOriginY = posY;
        punchOriginZ = posZ;
        steppedIn = false;
        commitStrike(player);
        duel.started(player, null);
        punchWindup = reversal ? 5 : 4;
        // Leave three ticks after heavy hitstun before anyone starts another attack.
        if (reversal) duel.reserveCounter(player, punchWindup + 14 + 3);
        pairDelay = 0;
        meleeCooldown = actionTicks;
        meleeComboIndex = 0;
    }

    boolean beginReadKick(EntityPlayer player) {
        if (ticksExisted < kickReadyAt || !blinkForKick(player)) return false;
        kickReadyAt = ticksExisted + 200;
        return true;
    }

    private boolean blinkForKick(EntityPlayer player) {
        return blinkForKick(player, 1.04);
    }

    private boolean blinkForKick(EntityPlayer player, double distance) {
        if (!moveBehind(player, true, Math.max(distance, (width + player.width) * .5 + .04))) return false;
        playSound("jinryuudragonbc:DBC3.teleport", 1, 1);
        markRearStrikeBlink();
        return true;
    }

    boolean behindPlayer(EntityPlayer player) {
        double angle = Math.toRadians(player.rotationYaw);
        return (posX-player.posX)*Math.sin(angle) - (posZ-player.posZ)*Math.cos(angle) > .45;
    }

    private void tickCombat() {
        double combatX = posX, combatY = posY, combatZ = posZ;
        if (exclusiveActionOwnsTick()) return;
        tickCombatTimers();
        tickReactions();
        tickBrain();

        // The brain can retarget. Use its choice both for approach and for the
        // flight sample, and recheck it after casting before sending the packet.
        EntityLivingBase target = getAttackTarget();
        tickMeleeAndFlight(target);
        boolean advanceCast = skills.advanceCastClock();
        tickActionClock(advanceCast);
        setStateBit(STATE_FLYING, isFlightActive());
        unstickFromBlocks();
        updateLanding();
        skills.tick(advanceCast);
        if (target instanceof net.minecraft.entity.player.EntityPlayerMP && target == getAttackTarget()
                && air.active() && pursuit.sendFlightSample(target, getDistanceSq(combatX, combatY, combatZ) > .0025)) {
            MeleePause.flight(this, (net.minecraft.entity.player.EntityPlayerMP)target);
        }
    }

    // A contest or grab pauses the ordinary clocks. Hakai and time skip
    // still advance their own actions before consuming the tick.
    private boolean exclusiveActionOwnsTick() {
        if (holdingForHakai()) {
            stopForImpact();
            motionY = fallDistance = 0;
            tickActionClock();
            return true;
        }
        if (Hakai.isMarked(this)) {
            stopForImpact();
            motionY = fallDistance = 0;
            brain.tick();
            tickActionClock();
            return true;
        }
        if (combatHost == null) {
            counterEnergy.tick();
            powers.tick(this);
        }
        if (getAttackTarget() != null && getDistanceSqToEntity(getAttackTarget()) > 49) closeOpponent = -1;
        updateSpiritFollow();
        if (timeSkip != null) {
            timeSkip.tick();
            if (timeSkip != null) {
                tickActionClock();
                return true;
            }
        }
        if (hammer != null || isActionLocked() && DbeHammer.THROW.equals(getCurrentAction())) DbeHammer.tick(this);
        if (contest != null) {
            stopForImpact();
            motionY = 0;
            fallDistance = 0;
            return true;
        }
        drive.tickThrown();
        return grab.held();
    }

    private void tickCombatTimers() {
        if (noSkillTicks > 0) {
            noSkillTicks--;
        }
        if (--dbcAiTuneTimer <= 0) {
            dbcAiTuneTimer = 40;
            tuneDbcAi();
        }
        if (evasionCooldown > 0) evasionCooldown--;
        if (meleeCooldown > 0) meleeCooldown--;
        if (suppressLandingTicks > 0) suppressLandingTicks--;
        if (flightCooldown > 0) flightCooldown--;
    }

    private void tickReactions() {
        mind.tick(getAttackTarget());
        duel.tick(getAttackTarget());
        ki.tick();
        reaction.tick();
        setVisualBit(EntitySync.BEAM, reaction.underBeam());
        if (companion.bound()) brain.checkRescue();
        kickLaunch.tick();
        footwork.tick();
        if (punchTarget != null) tickPunch();
        evasion.tick();
        reaction.tryRiposte();
        if (scriptedTicks > 0) {
            tickScriptedMove();
        }
    }

    private void tickBrain() {
        duel.regroup();
        brain.tick();
        if (combatHost != null) landCombatHost();
        brain.tickMovement();
    }

    private void tickMeleeAndFlight(EntityLivingBase target) {
        boolean ready = !reaction.holdingGround() && !reaction.occupied() && scriptedTicks == 0 && !skills.isBusy()
            && !skills.isWaveActive();
        boolean free = ready && !isActionLocked();
        boolean canPunch = free || ready && KiBarrier.remaining(this) > 0;
        boolean rescuing = brain.state() == NpcBrain.State.RESCUE;
        meleeStance = (brain.state() == NpcBrain.State.MELEE || rescuing) && target != null;
        boolean ordinary = getProfile().role.ordinary();
        boolean autoPair = !ordinary && !rescuing && !isSkillSuppressed() && target instanceof EntityPlayer;
        if (ready && meleeStance && meleeCooldown <= 0 && autoPair && (canPunch || performingPair() && actionTicks == 1)
                && !evasion.finishPair() && duel.canLinkPair((EntityPlayer)target)) {
            startPunch(target, true);
        } else if (canPunch && meleeStance && meleeCooldown <= 0) {
            if (!free || rescuing || TitanBattle.match(this, target) || companion.rescue.followUp(target) != null || !skills.tryMelee(target))
                startPunch(target, autoPair);
        } else if (target == null || TitanBattle.reach(this, target) > 5) {
            meleeComboIndex = 0;
        }
        EntityLivingBase destination = brain.state() == NpcBrain.State.FOLLOW_AIR ? companion.owner() : target;
        double fromX = posX, fromZ = posZ;
        tickFlight(destination);
        // A boosted player can cover the whole reach between two AI decisions.
        // Start the normal tell now, while both bodies are actually in range.
        if (!ordinary && free && !rescuing && pursuit.movedThisTick() && !isActionLocked() && !strikeCommitted()
                && target instanceof EntityPlayer && getDistanceToEntity(target) <= MELEE_ENTER_DISTANCE
                && meleeCooldown <= 0 && air.aligned(target)
                // Flight can cross the entire approach band in one move. Give the
                // same once-per-approach roll priority over an immediate jab.
                && !(air.active() && target instanceof EntityPlayer && tryBackKick((EntityPlayer)target))
                && !skills.tryMelee(target))
            startPunch(target, autoPair);
        updateChasePose(destination, fromX, fromZ);
        if (!ordinary && free && !rescuing && !isActionLocked() && ticksExisted % 20 == 0 && onGround && evasionCooldown == 0
                && getHealth() < getMaxHealth() * .30F && target != null && getDistanceToEntity(target) <= 5
                && (!(target instanceof EntityPlayer) || duel.threatened())) {
            evasionDashes = 2;
            evasionCooldown = 140;
            startEvasionDash();
        }
    }

    private void updateLanding() {
        // CN: 只有真正离地数 tick 后才算落地，避免冲刺/台阶的单 tick 抖动。
        // EN: Only count as landing after several real airborne ticks.
        if (!onGround) {
            airborneTicks++;
            if (fallDistance > maxAirFall) {
                maxAirFall = fallDistance;
            }
        }
        if (!wasOnGround && onGround && airborneTicks >= 6 && maxAirFall >= 1.0F) {
            EntityLivingBase landTarget = getAttackTarget();
            boolean targetCloseAndLow = landTarget != null
                    && getDistanceToEntity(landTarget) <= 10.0D
                    && landTarget.posY <= posY + 1.0D;
            if (!targetCloseAndLow && !stateBit(STATE_FLYING) && !isActionLocked()
                    && scriptedTicks <= 0 && suppressLandingTicks <= 0) {
                startAction("landing", 13);
            }
        }
        if (onGround) {
            airborneTicks = 0;
            maxAirFall = 0.0F;
        }
        wasOnGround = onGround;
    }

    private void tickActionClock() { tickActionClock(true); }

    private void tickActionClock(boolean advanceAction) {
        if (burstTicks > 0) EntitySync.writeBurst(dataWatcher, --burstTicks);
        if (advanceAction && actionTicks > 0) {
            if (actionTicks == 1 && KiBarrier.remaining(this) > 0)
                barrier.release(combatHost == null ? this : combatHost);
            actionTicks--;
            dataWatcher.updateObject(DW_ACTION, Integer.valueOf(actionTicks));
            if (actionTicks == 0) {
                clearKiRelease();
                setStateBit(STATE_ACTION, false);
                meleeActionLock = false;
                pendingAction = null;
            }
        }
    }

    void moveInFlight(double x, double y, double z) {
        // Lunges and combo steps bypass vanilla pathing. An unbroken attack
        // can still finish at its current reach, without walking up the beam.
        if (reaction.underBeam()) return;
        super.moveEntity(x, y, z);
        // Hit listeners use the actual NPC as the damage source this tick.
        // Publish the collision-resolved step before contact, not a tick behind.
        syncHostPosition();
        velocityChanged = true;
    }

    // A guard occupies the action controller. It does not cancel an existing
    // hover. Never turn an ordinary jump or an incoming launch into flight.
    private boolean holdingAirStance() {
        if (airHoverTicks <= 0 || onGround || !isActionLocked() || !hasFlightAbility()
                || getAttackTarget() == null || scriptedTicks > 0 || isRiding() || beingThrown() || grab.held()
                || evasion.active()) return false;
        String action = getCurrentAction();
        // A blocked blow pauses movement, but its brief hit stop is not a launch.
        if ("guard_hit".equals(action)) return reaction.canHoldGuardHeight();
        if (reaction.holdingGround()) return false;
        return "guard".equals(action) || "recover".equals(action)
                || "rush_jabs".equals(action) || "rush_kick".equals(action) || KiBarrier.ACTION.equals(action);
    }

    private void tickFlight(EntityLivingBase target) {
        if (!hasFlightAbility()) {
            airHoverTicks = spiritRecovery = 0;
            return;
        }
        if (chargingSpiritBomb()) {
            spiritRecovery = 0;
            if (air.active()) air.tick(target);
            motionY = fallDistance = 0;
            return;
        }
        if (skills.currentCast() == SkillRegistry.KI_RAIN && target != null
                && !reaction.occupied() && !reaction.holdingGround() && scriptedTicks == 0) {
            if (air.active()) air.tick(target);
            double step = skills.rainStep();
            if (step > 0) moveInFlight(0, step, 0);
            if (!onGround) airHoverTicks = 2;
            motionY = fallDistance = 0;
            return;
        }
        if (KiBarrier.remaining(this) > 0 && brain.state() == NpcBrain.State.FLY
                && target != null && target == getAttackTarget()
                && !reaction.occupied() && !reaction.holdingGround() && scriptedTicks == 0) {
            airHoverTicks = 2;
            barrier.advance(this, target);
            return;
        }
        if (spiritRecovery > 0) {
            // Hand control back immediately on an interruption or active pursuit.
            if (onGround || isCasting() || scriptedTicks > 0 || reaction.occupied()
                    || reaction.holdingGround() || air.active() || brain.state() == NpcBrain.State.FLY) {
                spiritRecovery = 0;
            } else {
                if (spiritRecovery > 1) spiritRecovery--;
                fallDistance = 0;
            }
        }
        if (duel.lights.closing() && target instanceof EntityPlayer && brain.state() == NpcBrain.State.PURSUIT
                && !isActionLocked() && !reaction.occupied() && scriptedTicks == 0) {
            airHoverTicks = 2;
            duel.lights.fly((EntityPlayer)target);
            return;
        }
        if (air.active()) {
            airHoverTicks = 0;
            air.tick(target);
            return;
        }
        if (holdingAirStance()) {
            motionY = fallDistance = 0;
            return;
        }
        if (target == null && !onGround && scriptedTicks == 0 && !isCasting()
            && !reaction.holdingGround() && !reaction.occupied() && TitanBattle.avoidHotLanding(this)) {
            airHoverTicks = 2;
            return;
        }
        if (target == null || scriptedTicks > 0 || reaction.holdingGround() || reaction.occupied()) {
            airHoverTicks = 0;
            return;
        }
        if (isCasting() || skills.isWaveActive()) {
            if (!onGround) airHoverTicks = Math.max(airHoverTicks, 2);
            fallDistance = 0;
            return;
        }
        if (TitanBattle.match(this, target) && (brain.state() == NpcBrain.State.FLY || meleeStance)
                && !ki.charging() && canEntityBeSeen(target)) {
            airHoverTicks = 2;
            TitanBattle.follow(this, target);
            return;
        }
        boolean following = brain.state() == NpcBrain.State.FOLLOW_AIR;
        boolean supporting = squad.airSupport();
        boolean closing = brain.state() == NpcBrain.State.RESCUE
            && getDistanceToEntity(target) > MELEE_STOP_DISTANCE && canEntityBeSeen(target);
        if (!supporting && !following && !closing && brain.state() != NpcBrain.State.FLY) {
            if (airHoverTicks > 0 && !onGround && !target.onGround && meleeStance) {
                motionY = 0;
                fallDistance = 0;
            } else {
                airHoverTicks = 0;
            }
            return;
        }
        if (airHoverTicks <= 0) {
            airHoverTicks = FLIGHT_DURATION_TICKS;
            flightCooldown = FLIGHT_COOLDOWN_TICKS;
        }
        airHoverTicks--;
        fallDistance = 0;
        double dx = (following ? companion.party.x(target) : target.posX) - posX;
        double dz = (following ? companion.party.z(target) : target.posZ) - posZ;
        if(supporting) { dx=squad.x()-posX; dz=squad.z()-posZ; }
        double flat = Math.hypot(dx, dz);
        // An assisted launch is short. Match its horizontal recoil before the
        // target lands, then use the usual reach, facing and sight tests.
        boolean pursuing = !following && !strikeCommitted() && companion.rescue.followUp(target) != null;
        double speed = pursuing ? Math.min(.60, Math.max(0, (flat - 1.2) * .6))
                : Math.min(.78, Math.max(0, (flat - (following ? .35 : 1.55)) * .14));
        boolean landing = !supporting && air.landing(target);
        // During a reprieve match altitude only, as in AerialCombat.tick.
        if (landing && !following && !closing && target instanceof EntityPlayer
                && mind.holdsBack() && getDistanceSqToEntity(target) <= 16 * 16) speed = 0;
        double dy = target.posY - posY + (!following && !closing && !landing && target.onGround ? 1 : 0);
        if(supporting) {
            speed=Math.min(.78,flat*.22);
            dy=squad.y()-posY;
        }
        double lift = MathHelper.clamp_double(dy * .32, -.48, .54);
        if (dy < 0) lift = -air.descend(target, -dy, -lift);
        if (landing && -dy <= .24) lift = dy - .01;
        motionX = motionZ = 0;
        motionY = 0;
        double ratio = speed / Math.max(flat, .001);
        moveInFlight(dx * ratio, lift, dz * ratio);
        if (landing && onGround) motionY = -.08;
    }

    private void unstickFromBlocks() {
        if (ticksExisted % 20 != 0) return;
        int fx = MathHelper.floor_double(posX);
        int fz = MathHelper.floor_double(posZ);
        int fy = MathHelper.floor_double(posY + 0.05D);
        if (!worldObj.getBlock(fx, fy, fz).isNormalCube()) return;
        // CN: 原来无条件往上找最多 8 格，找到"头顶两格是空气"就把怪顶上去 —— 但没看那两格
        //     脚下有没有地板，可能把怪顶进一个悬空位置或者更糟的封闭夹层里。
        //     现在要求目标位置脚下必须是实心地板（能站住），否则宁可留在原地让 escapePit 处理。
        // EN: The old loop only checked for two air blocks above and could push the mob into a
        //     floating or sealed pocket. Now the destination must have a solid floor to stand on.
        for (int up = 1; up <= 8; up++) {
            int y = fy + up;
            if (!worldObj.isAirBlock(fx, y, fz) || !worldObj.isAirBlock(fx, y + 1, fz)) continue;
            // 必须有地板能站住
            net.minecraft.block.Block floor = worldObj.getBlock(fx, y - 1, fz);
            if (floor == null || floor.getMaterial().isSolid()) {
                blinkTo(posX, y, posZ);
                motionY = 0.0D;
                skills.cancelCast();
                cancelAction();
                DbeLog.debug("unstuck: pushed out of a block at {},{},{}",
                    Integer.valueOf(fx), Integer.valueOf(fy), Integer.valueOf(fz));
                return;
            }
        }
    }

    public static boolean isProtectedPlayer(net.minecraft.entity.Entity e) {
        if (!(e instanceof EntityPlayer)) return false;
        EntityPlayer p = (EntityPlayer) e;
        return p.capabilities.isCreativeMode || p.capabilities.disableDamage;
    }

    @Override
    public float getAIMoveSpeed() {
        if (brain == null || reaction.occupied() || shouldLockMovement()) return 0;
        if (brain.state() == NpcBrain.State.DISENGAGE) return .25F;
        if (brain.state() == NpcBrain.State.FOLLOW) return .33F;
        if (brain.state() != NpcBrain.State.CHASE && brain.state() != NpcBrain.State.MELEE
                && brain.state() != NpcBrain.State.RESCUE) return 0;
        boolean chase = brain.state() == NpcBrain.State.CHASE && getAttackTarget() instanceof EntityPlayer
                && mind.wantsPressure();
        return (float) Math.min(chase ? .56 : .38, getProfile().movementSpeed);
    }

    public NpcBrain brain() {
        return brain;
    }

    public int scriptedMode() {
        return scriptedMode;
    }

    // SelectedFighter binds after construction. Re-evaluate on an actual form change,
    // not from the temporary Goku profile or the current animation lock.
    public boolean hasFlightAbility() {
        return !getProfile().role.ordinary() && FlightRules.canFly(forms == null ? getProfile().registryName : forms.key());
    }

    public boolean canUseFlight() {
        return hasFlightAbility() && (!isActionLocked() || isCasting());
    }

    /** CN: 飞行是否已经冷却好（空中目标/头顶目标会绕过这个检查）。 */
    public boolean flightReady() {
        return hasFlightAbility() && (airHoverTicks > 0 || flightCooldown <= 0);
    }

    public boolean flyingPose() {
        // A movement update can reach the client one or two ticks before
        // the matching metadata. Keep the glide through that gap only.
        // Never extend a true landing, a strike or an interrupted flight.
        return (stateBit(STATE_FLYING) || worldObj.isRemote && clientMotion != null && clientMotion.grace() >= 3
                && !onGround && hurtTime == 0 && !isActionLocked() && !isRiding() && !isDead) && hasFlightAbility();
    }
    boolean cruisingRecovery() {
        return stateBit(EntitySync.CHASE_FLIGHT) && isActionLocked() && "recover".equals(getCurrentAction());
    }
    boolean flightPoseAllowed() {
        return playback != null && playback.approaching() || !isActionLocked() || cruisingRecovery();
    }
    public boolean chaseFlight() { return stateBit(EntitySync.CHASE_FLIGHT) && flightPoseAllowed() && hasFlightAbility(); }
    public boolean holdingPunchPose() {
        return clientMotion != null && clientMotion.holdPunch() && !preparingFlyingPunch() && !isActionLocked() && !chaseFlight();
    }
    public float flightSlope() { return clientMotion == null ? 0 : clientMotion.slope(); }
    public float flightSlope(float partial) { return clientMotion == null ? 0 : clientMotion.slope(partial); }
    public float barrierLean(float partial) { return clientMotion == null ? 0 : clientMotion.guardLean(partial); }
    public boolean steadyGlide() { return flightPoseAllowed() && (stateBit(EntitySync.CHASE_FLIGHT) || clientMotion != null && clientMotion.grace() > 0) && hasFlightAbility(); }
    public boolean steeringFlight() { return clientMotion != null && clientMotion.steering() && flyingPose() && flightPoseAllowed(); }
    public float flightYaw(float partial) { return clientMotion == null ? 0 : clientMotion.yaw(partial); }
    public float rushGlow(float partial) { return clientMotion == null ? 0 : clientMotion.glow(partial); }

    // The client cannot reliably tell an attack target from a companion's
    // owner. Send just the pose change, without reserving an attack or a hit.
    public boolean preparingFlyingPunch() {
        return flyingPose() && !isActionLocked() && visualBit(EntitySync.WINDUP);
    }

    private int nextRushSound;

    void soundRush(boolean flight) {
        if (ticksExisted < nextRushSound) return;
        CombatSounds.dash(this, flight);
        nextRushSound = ticksExisted + 10;
    }

    private void updateChasePose(EntityLivingBase dest, double fromX, double fromZ) {
        boolean fast = false, windup = false;
        boolean coasting = pursuit.movedThisTick() && "recover".equals(getCurrentAction());
        if (dest != null && isFlightActive() && (!isActionLocked() || coasting) && !strikeCommitted()) {
            double dx = dest.posX - fromX, dz = dest.posZ - fromZ;
            double flat = Math.hypot(dx, dz);
            double advance = ((posX - fromX)*dx + (posZ - fromZ)*dz) / Math.max(.01, flat);
            boolean cruising = stateBit(EntitySync.CHASE_FLIGHT);
            // Keep the racing pose through the last few blocks of a pursuit.
            boolean pursuing = dest == getAttackTarget() && (cruising || coasting || pursuit.chasingRunner(dest));
            fast = flat >= (pursuing ? 2.85 : duel.lights.closing() ? 3.5 : cruising ? 6.5 : 9)
                && advance >= (pursuing ? .19 : cruising ? .32 : .48);
            // Ordinary pursuit stays in flight until the body is actually within reach.
            windup = !isActionLocked() && dest == getAttackTarget() && brain.state() == NpcBrain.State.MELEE
                && advance > .1 && !isCollidedHorizontally && meleeCooldown <= 1
                && Math.abs(dest.posY-posY) <= .78 && getDistanceToEntity(dest) <= MELEE_ENTER_DISTANCE
                && canEntityBeSeen(dest);
        }
        if (fast && !stateBit(EntitySync.CHASE_FLIGHT) && dest == getAttackTarget()) soundRush(true);
        setStateBit(EntitySync.CHASE_FLIGHT, fast);
        setVisualBit(EntitySync.WINDUP, windup);
    }

    protected boolean isFlightActive() {
        // CN: 只有真正处于悬停/飞行状态才播 fly_idle/fly_fast，普通下落/击退不算。
        // EN: Only actual hover/flight uses fly animations; falling/knockback must not.
        return !onGround && hasFlightAbility() && (chargingSpiritBomb() || spiritRecovery > 0 || airHoverTicks > 0 || air.active()
                || isCasting() && getCastingSkill() == SkillRegistry.BROLY_GRAB.id);
    }

    @Override
    public boolean attackEntityAsMob(net.minecraft.entity.Entity target) {
        return startPunch(target, false);
    }

    private boolean startPunch(net.minecraft.entity.Entity target, boolean autoPair) {
        return startPunch(target, autoPair, false);
    }

    private boolean runnerStrike;

    boolean readyToIntercept(EntityPlayer p) {
        return meleeCooldown <= 0 && punchTarget == null && duel.open(p) && !footwork.active();
    }

    boolean strikeRunner(EntityPlayer p) {
        return startPunch(p, false, false, true);
    }

    // The flank dash is the wind-up. Consume this punch once, at the actual
    // collision-resolved endpoint, through the normal block and damage path.
    void finishReadDash(EntityPlayer player) {
        if (!pursuit.behind(player) || !startPunch(player, false, false, true)) return;
        punchWindup = 0;
        syncHostPosition();
        resolvePunch();
    }

    private boolean startPunch(net.minecraft.entity.Entity target, boolean autoPair, boolean blink) {
        return startPunch(target, autoPair, blink, false);
    }

    private boolean startPunch(net.minecraft.entity.Entity target, boolean autoPair, boolean blink, boolean intercept) {
        return startPunch(target, autoPair, blink, intercept, false);
    }

    // Start the normal tell from a short approach. Only the windup may close
    // this gap; resolvePunch still requires actual reach, aim and line of sight.
    boolean tryStepJab(EntityLivingBase target, double distance) {
        if (air.active() && distance > MELEE_ENTER_DISTANCE) return false;
        if (!(target instanceof EntityPlayer) || distance <= MELEE_ENTER_DISTANCE || distance > MovingTarget.JAB_START
                || meleeCooldown > 0 || punchTarget != null || isActionLocked() || isSkillSuppressed()
                || footwork.active() || footwork.recoiling(target) || duel.launch.pursuing() || duel.lights.active()
                || companion.rescue.active() || evasion.active() || !pursuit.canLunge(target)
                || Math.abs(target.posY - posY) > (air.active() ? 1 : .55)
                || !air.active() && !onGround || pursuit.chasingRunner(target)) return false;
        SelectedRoster.Look look = SelectedRoster.get(currentModelKey());
        if (look != null && look.giant()) return false;
        double yaw = Math.toRadians(rotationYaw);
        double dx = target.posX - posX, dz = target.posZ - posZ;
        if (dz * Math.cos(yaw) - dx * Math.sin(yaw) < .58 * Math.hypot(dx,dz)) return false;
        return startPunch(target, false, false, false, true);
    }

    private boolean startPunch(net.minecraft.entity.Entity target, boolean autoPair, boolean blink, boolean intercept, boolean approach) {
        if (!(target instanceof EntityLivingBase) || !CombatRules.canHit(this, (EntityLivingBase) target)
                || worldObj.isRemote || grab.held() || !canEntityBeSeen(target) || skills.isBusy() || skills.isWaveActive()
                || scriptedTicks > 0 || reaction.holdingGround() || meleeCooldown > 0
                || isActionLocked() && KiBarrier.remaining(this) <= 0 && !(autoPair && performingPair() && actionTicks == 1)
                || TitanBattle.reach(this, target) > (approach ? MovingTarget.JAB_START : MELEE_ENTER_DISTANCE)) return false;
        if (!air.aligned((EntityLivingBase)target)) return false;
        if (target instanceof EntityPlayer && !duel.open((EntityPlayer) target)
                && !duel.canWindUpHammer((EntityPlayer)target)
                && !(autoPair && duel.canLinkPair((EntityPlayer)target))) return false;
        if (getProfile().role.ordinary()) {
            if (blink || intercept || approach || !onGround || !OrdinaryCombat.inReach(this, (EntityLivingBase)target))
                return false;
            String punch = getProfile().role == CombatRole.HERCULE && meleeComboIndex == 1 ? "cross_punch" : "lead_jab";
            if (!startAction(punch, 10)) return false;
            punchTarget = (EntityLivingBase)target;
            steppedIn = runnerStrike = false;
            commitStrike(punchTarget, false, false);
            if (target instanceof EntityPlayer) duel.started(punchTarget, null);
            punchWindup = Math.min(4, actionTicks - 1);
            meleeCooldown = OrdinaryCombat.interval(this);
            meleeComboIndex = 1 - meleeComboIndex;
            return true;
        }
        boolean rescue = companion.rescue.active();
        boolean hammer = duel.launch.hammering();
        boolean titan = TitanBattle.match(this, target);
        boolean rear = intercept || duel.lights.rear();
        boolean basic = target instanceof EntityPlayer && !rescue && !duel.launch.kicking() && !hammer && !rear;
        if (!blink && basic && duel.followingDrop((EntityPlayer)target)) return false;
        boolean finishing = !blink && basic && duel.finishingLight((EntityPlayer)target);
        boolean second = basic && duel.secondJab((EntityPlayer) target);
        String pair = tapOpening ? "pair_straights" : basic && autoPair ? duel.pairAction((EntityPlayer)target)
                : companion.rescue.followUp((EntityLivingBase)target);
        int duration = pair != null ? (FighterCombo.finisher(pair) ? 12 : 11)
                : hammer ? 15 : finishing ? 13 : rescue ? 8 : 10;
        String clip = blink ? "lead_jab" : pair != null ? pair : rescue ? "combo1" : hammer ? "air_hammer"
            : rear || duel.launch.flanking() ? "flank_punch" : finishing ? "push_kick"
            : titan ? (meleeComboIndex == 1 ? "cross_punch" : "lead_jab")
            : basic ? (second ? "cross_punch" : "lead_jab")
            : duel.launch.kicking() || meleeComboIndex == 1 ? "rush_kick" : "rush_jabs";
        int linkedBeat = basic && !blink && pair != null && !tapOpening ? duel.linkedBeat((EntityPlayer)target) : 0;
        MeleeTiming timing = MeleeTiming.forBeat(currentModelKey(), clip, linkedBeat);
        int windup = pair != null ? timing.hit : timing.ticks(hammer ? 6 : finishing ? 5 : rescue ? 4 : 3);
        // onGround can still describe the block we just left. Let the
        // navigator finish the descent before committing a grounded punch.
        if (basic && !blink && !duel.launch.flanking() && !air.active() && !plantedForPunch()) return false;
        if (basic && pair == null && footwork.settling((EntityLivingBase)target, windup)) return false;
        EntityLivingBase victim = (EntityLivingBase)target;
        boolean home = basic && !blink && !duel.launch.flanking() && pursuit.canLunge(victim);
        // Only the lead jab earns a planted approach. A previous hit can
        // select a cross or finisher here even after the opponent moved away.
        if (approach && (!"lead_jab".equals(clip) || !home || !pursuit.canApproachJab(victim))) return false;
        if (!startAction(clip, duration, linkedBeat)) return false;
        // Horizontal dash travel can leave onGround false on a solid floor.
        // Drop stale hover before the controller selects a clip for the whole strike.
        if (airHoverTicks > 0 && ("rush_jabs".equals(clip) || "rush_kick".equals(clip))
                && plantedForPunch()) airHoverTicks = 0;
        runnerStrike = intercept;
        punchTarget = victim;
        punchOriginX = posX;
        punchOriginY = posY;
        punchOriginZ = posZ;
        steppedIn = !titan && !home && !blink && ("lead_jab".equals(clip) || basic && pair != null && !footwork.active() && !footwork.recoiling(punchTarget))
                && stepIntoJab(punchTarget);
        commitStrike(punchTarget, home, approach || "lead_jab".equals(clip));
        if (target instanceof EntityPlayer) duel.started((EntityPlayer)target, null);
        punchWindup = windup;
        pairDelay = 0;
        meleeCooldown = pair != null ? timing.interval : actionTicks;
        if (breakOpponent == target.getEntityId() && ticksExisted <= breakFollowUntil && pair != null) {
            meleeCooldown += 6;
            breakOpponent = -1;
        }
        meleeComboIndex = basic || duel.launch.kicking() ? 0 : 1 - meleeComboIndex;
        return true;
    }

    // Wind up for five ticks. Both feet and the strike use the line chosen here.
    boolean startDrivePunch(EntityPlayer p) {
        if (meleeCooldown > 0 || punchTarget != null || !air.aligned(p)
                || !CombatRules.canHit(this, p) || !canEntityBeSeen(p)) return false;
        double x = p.posX - posX, z = p.posZ - posZ, y = p.posY - posY;
        double flat = Math.hypot(x, z);
        if (flat < 2.25 || Math.abs(y) > (air.active() ? .95 : .52)) return false;
        double yaw = Math.toRadians(rotationYaw);
        if ((-x * Math.sin(yaw) + z * Math.cos(yaw)) < flat * .72) return false;
        double scale = Math.min(2.25, flat - 1.18) / flat;
        driveX = x * scale;
        driveZ = z * scale;
        driveAir = air.active();
        driveY = driveAir ? y * scale : 0;
        for (int n = 1; n <= 8; n++)
            if (!EscapeRoute.safeStep(this, driveX*n/8, driveY*n/8, driveZ*n/8, !driveAir)) return false;
        if (!startAction("drive_punch", 12)) return false;
        getNavigator().clearPathEntity();
        motionX = motionZ = 0;
        punchTarget = p;
        punchWindup = 5;
        steppedIn = false;
        meleeComboIndex = 1 - meleeComboIndex;
        meleeCooldown = 12;
        commitStrike(p);
        duel.started(p, null);
        return true;
    }

    private void tickPunch() {
        if (punchTarget instanceof EntityPlayer && !duel.launch.hammering() && !duel.launch.kicking()
                && (!"flank_punch".equals(getCurrentAction()) || runnerStrike)) {
            double fromX = posX, fromY = posY, fromZ = posZ;
            if (pursuit.follow(punchTarget, punchWindup)) {
                // Translate the pre-jab reach check only by real running steps,
                // never by the lunge, knockback, or the player's displacement.
                if (steppedIn) {
                    punchOriginX += posX-fromX;
                    punchOriginY += posY-fromY;
                    punchOriginZ += posZ-fromZ;
                }
                strikeY += posY-fromY;
            }
            // A late flight update can put an escaping player several blocks
            // beyond the lane after an otherwise legal close-range start.
            // Drop the jab now, before the swing sound or a stale impact.
            if (punchWindup > 1 && punchTarget == getAttackTarget()
                    && outsideAirWindup(punchTarget) && !reaction.occupied()
                    && !breakKick && !blinkReply() && !duel.lights.active() && !companion.rescue.active()
                    && (performingPair() || "lead_jab".equals(getCurrentAction()) || "cross_punch".equals(getCurrentAction()))) {
                missedStrike(punchTarget);
                meleeComboIndex = 0;
                duel.missedPunch((EntityPlayer)punchTarget, punchWindup - 1);
                return;
            }
        }
        if ("drive_punch".equals(getCurrentAction())) {
            EntityPlayer p = (EntityPlayer)punchTarget;
            if (p != getAttackTarget() || !CombatRules.canHit(this, p) || !canEntityBeSeen(p)
                    || !isActionLocked() || reaction.occupied()
                    || driveAir != air.active() || isSkillSuppressed()) {
                meleeComboIndex = 0;
                cancelAction();
                return;
            }
            if (punchWindup > 1) {
                double weight = punchWindup == 5 || punchWindup == 2 ? .16 : .34;
                double x = driveX * weight, y = driveY * weight, z = driveZ * weight;
                double forward = (p.posX - posX) * x + (p.posZ - posZ) * z;
                double step = Math.hypot(x, z);
                if (forward < step * (step + .72)
                        || !EscapeRoute.safeStep(this, x*.5, y*.5, z*.5, !driveAir)
                        || !EscapeRoute.safeStep(this, x, y, z, !driveAir)) {
                    meleeComboIndex = 0;
                    duel.jabResult(p, false);
                    return;
                }
                moveInFlight(x, driveAir ? y : -.001, z);
            }
        }
        if (punchWindup == 2 && !reaction.occupied()) CombatSounds.swing(this, false);
        if (performingPair() && punchTarget == getAttackTarget() && !reaction.occupied()) {
            // A delayed client position can still be above the landing at tick ten.
            boolean kick = FighterCombo.finisher(getCurrentAction());
            // A grounded finish needs the full upward impulse. Striking a
            // descending player early shortens the kick by several blocks.
            if (punchWindup == 1 && pairDelay < (kick ? 4 : 3) && footwork.recoiling(punchTarget)
                    && punchTarget.posY - posY > (kick ? .025 : .48)) {
                pairDelay++;
                actionTicks++;
                meleeCooldown++;
                return;
            }
        }
        if (--punchWindup <= 0) resolvePunch();
    }

    // Recheck the previous strike's direction before choosing the next windup.
    // One short step into a hook is allowed. Never rotate a string through the player's back.
    boolean prepareFollowUp(EntityLivingBase target, boolean hook) {
        double x = target.posX - posX, z = target.posZ - posZ;
        double flat = Math.hypot(x, z);
        double height = Math.abs(footwork.aimY(target) - posY);
        if (flat < .4 || !air.aligned(target) || height > 1
                || strikeX*x + strikeZ*z < .55 * Math.hypot(strikeX, strikeZ) * flat) return false;
        if (!hook) return getDistanceToEntity(target) <= MELEE_ENTER_DISTANCE;
        if (flat > 2.65 || height > .85) return false;
        double contact = footwork.recoiling(target) ? .78 : flat > 1.55 ? .99 : 1.10;
        double scale = Math.min(1.44, Math.max(0, flat - contact)) / flat;
        hookX = x * scale;
        hookZ = z * scale;
        hookGround = !air.active();
        return true;
    }

    // The long hook winds up before the first step. Peak speed coincides with the forward lean.
    boolean stepIntoHook(EntityLivingBase target, boolean burst, int remaining) {
        if (hookGround == air.active()) return false;
        double fraction = burst ? (remaining == 4 || remaining == 1 ? .135 : .365) : 1.0 / 3;
        double x = hookX * fraction, z = hookZ * fraction;
        double step = Math.hypot(x, z);
        if (step < .01) return true;
        double forward = (target.posX - posX) * x + (target.posZ - posZ) * z;
        if (forward < step * (step + .7)
                || !EscapeRoute.safeStep(this, x*.5, 0, z*.5, hookGround)
                || !EscapeRoute.safeStep(this, x, 0, z, hookGround)) return false;
        moveInFlight(x, hookGround ? -.001 : 0, z);
        return true;
    }

    void resetJab() { meleeComboIndex = 0; }

    void stepIntoKnee(EntityLivingBase target) {
        // At takeoff only. Do not drag the target or follow a dodge during the knee.
        double x = target.posX - posX, z = target.posZ - posZ;
        double flat = Math.hypot(x, z);
        if (!air.active() || !air.aligned(target) || flat <= .77 || flat > 1.5) return;
        double scale = Math.min(.4, flat - .77) / flat;
        if (EscapeRoute.safeStep(this, x*scale, 0, z*scale, false)) moveInFlight(x*scale, 0, z*scale);
    }

    // Close the last fraction of a block on the lead foot. Only the NPC moves.
    // Both the step and its original reach are fixed before the windup.
    private boolean stepIntoJab(EntityLivingBase target) {
        if (pursuit.movedThisTick()) return false;
        double dx = target.posX - posX, dz = target.posZ - posZ;
        double length = Math.hypot(dx, dz);
        if (length <= 1.17 || Math.abs(target.posY - posY) > 1) return false;
        double scale = Math.min(MovingTarget.STEP_LIMIT, length - 1.17) / length;
        double x = dx * scale, z = dz * scale;
        boolean grounded = !isFlightActive();
        if (!EscapeRoute.safeStep(this, x*.5, 0, z*.5, grounded)
                || !EscapeRoute.safeStep(this, x, 0, z, grounded)) return false;
        moveInFlight(x, grounded ? -.001 : 0, z);
        return true;
    }

    // Navigation cannot steer a committed strike. Only a bounded correction
    // during an ordinary melee windup can change its lane.
    boolean strikeCommitted() {
        return punchTarget != null || skills.castingMelee();
    }

    private static boolean isRush(String action) {
        return isPair(action) || "lead_jab".equals(action) || "rush_jabs".equals(action) || "rush_kick".equals(action) || "drive_punch".equals(action)
            || "cross_punch".equals(action) || "body_hook".equals(action) || "turn_kick".equals(action)
            || "flank_punch".equals(action) || "vanish_kick".equals(action) || "air_knee".equals(action) || "burst_hook".equals(action) || "flight_punch".equals(action);
    }

    private static boolean isPair(String action) { return action != null && action.startsWith("pair_"); }

    public boolean performingPair() { return isActionLocked() && isPair(getCurrentAction()); }

    public boolean performingStrike() {
        return isActionLocked() && strikeClip(getCurrentAction());
    }

    static boolean strikeClip(String action) {
        if (DbeHammer.THROW.equals(action) || DbeHammer.CATCH.equals(action)) return true;
        if (action != null && (action.startsWith("broly_") || action.startsWith("giant_"))) return true;
        return "grab".equals(action) || "power_punch".equals(action) || "push_kick".equals(action) || "uppercut".equals(action)
            || "air_hammer".equals(action) || "lift_dash".equals(action) || "flank_dash".equals(action)
            || "low_sweep".equals(action)
            || "combo1".equals(action) || "combo2".equals(action) || isRush(action);
    }

    void commitStrike(EntityLivingBase target) {
        String move = getCurrentAction();
        boolean regular = "cross_punch".equals(move) || "power_punch".equals(move)
                || "push_kick".equals(move) || "uppercut".equals(move) || "low_sweep".equals(move)
                || "turn_kick".equals(move);
        commitStrike(target, regular && pursuit.canLunge(target), "power_punch".equals(move));
    }

    private void commitStrike(EntityLivingBase target, boolean home, boolean opener) {
        pursuit.beginStrike(target, home, opener);
        strikeY = footwork.aimY(target);
        // Aim a little above the feet during a real ground bounce. A standing
        // target and a slightly late landing both stay in the original arc.
        if (footwork.recoiling(target)) strikeY += .21;
        strikeX = target.posX - posX;
        strikeZ = target.posZ - posZ;
        if (strikeX * strikeX + strikeZ * strikeZ > .01) {
            rotationYawHead = rotationYaw = (float)Math.toDegrees(Math.atan2(-strikeX, strikeZ));
            renderYawOffset = rotationYaw;
        }
    }

    void lowerAirStrike(EntityLivingBase target, double down) {
        if (punchTarget != target || !air.active()) return;
        double before = posY;
        moveInFlight(0, -down, 0);
        if (strikeY > target.posY) strikeY = Math.max(target.posY, strikeY + posY - before);
    }

    void steerStrike(double yaw) {
        strikeX = -Math.sin(yaw);
        strikeZ = Math.cos(yaw);
        rotationYawHead = rotationYaw = renderYawOffset = (float)Math.toDegrees(yaw);
    }

    void followSkillStrike(EntityLivingBase target, int remaining) {
        double fromY = posY;
        if (pursuit.follow(target, remaining)) strikeY += posY-fromY;
    }

    boolean canLandStrike(EntityLivingBase target) {
        if (!CombatRules.canHit(this, target) || TitanBattle.reach(this, target) > MELEE_ENTER_DISTANCE
                || !air.aligned(target) || !canEntityBeSeen(target)) return false;
        if (getProfile().role.ordinary() && !OrdinaryCombat.inReach(this, target)) return false;
        double dx = target.posX - posX, dz = target.posZ - posZ;
        double length = Math.hypot(dx, dz) * Math.hypot(strikeX, strikeZ);
        double dot = strikeX * dx + strikeZ * dz;
        if (TitanBattle.match(this, target) && TitanBattle.reach(this, target) == 0) return true;
        if (!(target instanceof EntityPlayer)) return length < .05 || dot >= length * .5;
        // Test the committed lane as well as the arc. A straight punch cannot
        // catch an opponent one body-width off line just because they are close.
        if (length < .05) return false;
        String move = getCurrentAction();
        double height = target.posY - posY;
        if ("low_sweep".equals(move))
            return dot >= length * .25 && height >= -.55 && height <= .48 && getDistanceToEntity(target) <= 2.05;
        boolean hook = "body_hook".equals(move) || "burst_hook".equals(move);
        if (hook && Math.hypot(dx, dz) > 1.55) return false;
        if ("flight_punch".equals(move) && (getDistanceToEntity(target) > 1.8 || Math.abs(height) > .78)) return false;
        if ("turn_kick".equals(move) || hook)
            return dot >= length * .57 && Math.abs(height) <= .85;
        double width = .66;
        if ("rush_kick".equals(move) || "push_kick".equals(move) || FighterCombo.finisher(move)) width = .88;
        if ("air_knee".equals(move) && Math.hypot(dx, dz) > 1.15) return false;
        if ("uppercut".equals(move) || "air_knee".equals(move)) width = .78;
        if ("air_hammer".equals(move)) width = .82;
        if (!"uppercut".equals(move) && !"air_hammer".equals(move) && !"flight_punch".equals(move)
                && Math.abs(target.posY - strikeY) > .78) return false;
        return dot >= length * .68 && Math.abs(strikeX*dz - strikeZ*dx) <= width * Math.hypot(strikeX, strikeZ);
    }

    void missedStrike(EntityLivingBase target) {
        if (target instanceof EntityPlayer) duel.read.missed((EntityPlayer)target, strikeX, strikeZ, strikeY);
    }

    private void resolvePunch() {
        EntityLivingBase target = punchTarget;
        punchTarget = null;
        boolean reversal = breakKick;
        breakKick = false;
        EntityPlayer player = target instanceof EntityPlayer ? (EntityPlayer) target : null;
        boolean hammer = "air_hammer".equals(getCurrentAction());
        boolean backKick = "vanish_kick".equals(getCurrentAction());
        boolean turned = backKick && player != null && !behindPlayer(player);
        if (turned || backKick && player == null
                || target != getAttackTarget() || !canLandStrike(target) || reaction.occupied()
                || (steppedIn && target.getDistanceSq(punchOriginX, punchOriginY, punchOriginZ)
                    > MELEE_ENTER_DISTANCE * MELEE_ENTER_DISTANCE)
                || ("flank_punch".equals(getCurrentAction()) && !duel.launch.flanking()
                    && (player == null || !(runnerStrike ? pursuit.behind(player) : duel.lights.behind(player))))
                || (hammer && (!duel.launch.hammering() || !air.canHammer(target)))) {
            companion.rescue.stopFollowUp();
            if (!reaction.occupied()) {
                missedStrike(target);
                if (reversal && player != null && target == getAttackTarget() && duel.ownsExchange(player)) {
                    if (turned && canLandStrike(player)) reaction.sawKickTurn(player);
                    duel.missedReversal(player);
                } else duel.jabResult(target, false);
                if (player != null) meleeComboIndex = 0;
            }
            return;
        }
        float damage = (float) getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        float before = target.getHealth();
        double vitality = player == null ? 0 : CombatRules.vitality(player);
        HitResponse.Strike strike = new HitResponse.Strike(this, target);
        boolean hit = strike.melee(target, damage);
        if (contest != null) return;
        boolean landed = player != null ? CombatRules.vitality(player) < vitality : target.getHealth() < before;
        if (!getProfile().role.ordinary() && player != null && landed && !strike.blocked && !strike.resisted && !duel.launch.kicking() && !hammer
                && !pursuit.carriedInFlight(player)
                && ("lead_jab".equals(getCurrentAction()) || "cross_punch".equals(getCurrentAction())
                    || "drive_punch".equals(getCurrentAction()) || performingPair() && !FighterCombo.finisher(getCurrentAction())))
            footwork.start(player, 9, true);
        if (backKick && player != null && landed && !strike.blocked && !duel.lights.rear()) {
            duel.knockedBack();
            kickLaunch.begin(player, .35);
        }
        if (reversal && landed && !strike.blocked) mind.connected(target);
        else if (player != null && strike.resisted && FighterCombo.finisher(getCurrentAction())) {
            // A resisted standalone ender cannot borrow a completed chain.
            duel.resisted(player);
        }
        else if (player != null && !landed) duel.checkedPunch(player, strike.blocked);
        else duel.jabResult(target, landed && !strike.blocked);
        if (landed) DbeKiImpact.contact(this, target,
                strike.blocked ? DbeKiImpact.GUARD : hammer || backKick || "push_kick".equals(getCurrentAction()) || FighterCombo.finisher(getCurrentAction())
                    || "flank_punch".equals(getCurrentAction()) ? DbeKiImpact.HEAVY : DbeKiImpact.LIGHT, hammer ? .85F : FighterCombo.contactHeight(getCurrentAction()));
        if (hit && landed && !strike.blocked && target.getHealth() < before) companion.rescue.landed(target);
        else companion.rescue.stopFollowUp();
    }

    /** CN: 完全停用 DBC AAI（乱跳/乱冲/自动蓄力），移动与技能全部由本 mod 接管。 EN: Disable DBC AAI entirely. */
    @Override
    public void setDifficulty(int difficulty) {
        super.setDifficulty(difficulty);
        this.aaiSystem = null;
    }

    private void tuneDbcAi() {
        this.aaiSystem = null;
        applyProfileMoveSpeed();
    }

    /**
     * CN: 把 profile 的 movementSpeed 写回属性。
     *     EntityDBC.onLivingUpdate() / updateEntityActionState() 每 tick 都会用 DBC 自己的
     *     moveSpeed 字段覆盖这个属性（实测一直是 0.699），所以必须反复写回。
     * EN: Re-apply the profile's movementSpeed. EntityDBC overwrites this attribute every tick
     *     with its own moveSpeed field, so it has to be written back repeatedly.
     */
    private void applyProfileMoveSpeed() {
        MobProfile profile = getProfile();
        if (profile == null) {
            return;
        }
        net.minecraft.entity.ai.attributes.IAttributeInstance inst =
            getEntityAttribute(SharedMonsterAttributes.movementSpeed);
        if (inst != null && inst.getBaseValue() != profile.movementSpeed) {
            inst.setBaseValue(profile.movementSpeed);
        }
    }

    private static boolean isHeavyHitCaster(Entity entity) {
        return com.dragonblockentities.compat.CnpcIntegration.isHeavyHitCaster(entity);
    }

    // JRMCore adds the DBC strength bonus after attackEntityFrom and writes
    // the result directly to health. Scale that loss once, before death checks.
    private boolean guardingPlayerPunch, preciseGuard;
    private HitPrecision precision;

    // The DBC writer has accepted this hit and is about to call setHealth.
    // NPC+ updates regeneration before the Fight task, even on its first tick.
    public float precisePunchHealth(EntityLivingBase body, float damage, float vanilla) {
        float hp = body.getHealth();
        if (!Float.isFinite(hp) || hp - damage != vanilla || damage >= hp
                || this instanceof DbeTestEntity) return vanilla;
        if (body == this && guardingPlayerPunch) {
            if (HitResponse.breaksGuard(damage, getMaxHealth())) guardingPlayerPunch = false;
            else {
                damage *= HitResponse.BLOCKED_FRACTION;
                preciseGuard = true;
            }
        }
        if (precision == null) precision = new HitPrecision();
        float value = precision.debit(body.getEntityId(), hp, damage);
        // No artificial damage, counter charge or stagger for a rounded contact.
        if (value == hp) powers.hit();
        return value;
    }

    ExecutionGuard swingBeforeExecution;
    private boolean titanDamage;
    int titanImpact = -100, titanGuardUntil = -1;
    int pendingArrowFire, titanEffectTick = -1;

    @Override
    public void setFire(int seconds) {
        if (seconds <= 0 || !TitanBattle.interceptFire(this, seconds)) super.setFire(seconds);
    }

    @Override
    public void addPotionEffect(net.minecraft.potion.PotionEffect effect) {
        if (effect.getPotionID() == net.minecraft.potion.Potion.wither.id && TitanBattle.resistEffect(this)) return;
        super.addPotionEffect(effect);
    }

    // DataWatcher #6 is the actual vanilla HP storage. A raw write can bypass
    // setHealth entirely. Track the most recent value, including non-lethal
    // direct deductions. The watcher callback runs after the new value is set.
    private float lastHealth;

    @Override
    public void func_145781_i(int slot) {
        if (slot == 6 && worldObj != null && !worldObj.isRemote) {
            float hp = getHealth();
            if (!(hp > 0) && ExecutionGuard.forcedZero(this, lastHealth)) {
                // A swing rollback may already have restored the pre-hit value.
                if (!(getHealth() > 0)) super.setHealth(lastHealth);
                return;
            }
            // Includes direct watcher damage. Ignore construction, forced
            // zero and client-only models (atlas, party and renderer previews).
            if (hp > 0 && hp < lastHealth && powers != null) rememberOutfit(hp, getMaxHealth());
            lastHealth = hp;
        }
        super.func_145781_i(slot);
    }

    @Override
    public void setHealth(float value) {
        if (!(value > 0) && ExecutionGuard.forcedZero(this, getHealth())) return;
        if (titanDamage && value < 1F) value = Math.min(1F, getHealth());
        boolean guardPaid = preciseGuard;
        preciseGuard = false;
        if (guardingPlayerPunch && !guardPaid && value < getHealth()) {
            // Vanilla passes the original amount to attackEntityFrom. Check
            // the final HP write too, after DBC adds attributes and ki.
            float hit = getHealth() - value;
            if (HitResponse.breaksGuard(hit, getMaxHealth())) guardingPlayerPunch = false;
            else value = getHealth() - hit * HitResponse.BLOCKED_FRACTION;
        }
        // A lethal value accepted by the normal damage/NBT path is final.
        // Do not mistake the nested watcher notification for a forced write.
        if (!(value > 0)) lastHealth = 0;
        super.setHealth(value);
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        int fire = pendingArrowFire;
        pendingArrowFire = 0;
        titanEffectTick = -1; // Another hit in the same tick has its own source.
        if (ExecutionGuard.rejects(this, source, amount)) return false;
        boolean vsTitan = TitanBattle.incoming(this, source);
        if (fire > 0 && !(vsTitan && source.getSourceOfDamage() instanceof net.minecraft.entity.projectile.EntityArrow))
            super.setFire(fire);
        if (vsTitan) titanEffectTick = ticksExisted;
        if (vsTitan && amount > 0) {
            amount = Math.min(amount, Math.max(0F, getHealth() - 1F));
            if (amount <= 0) return false;
        }
        if (source.getEntity() instanceof DbeMobEntity && squad.friend((DbeMobEntity)source.getEntity())) return false;
        if (companion.party.downed() && source != DamageSource.outOfWorld) return false;
        if (source.getEntity() instanceof EntityPlayer && companion.belongsTo((EntityPlayer) source.getEntity()) && !companion.berserk()) return false;
        if (!worldObj.isRemote && !vsTitan && KiBarrier.melee(this, source, amount)) return false;
        if (!worldObj.isRemote && amount > 0 && reaction.slipsLight(source)) {
            if (comboContact != null) comboContact.slipped = true;
            return false;
        }
        if (!worldObj.isRemote && amount > 0 && evasion.avoids(source)) {
            if (comboContact != null && comboContact.player == source.getEntity()) comboContact.slipped = true;
            brain.retaliate((EntityPlayer)source.getEntity());
            return false;
        }
        float before = getHealth();
        double beforeMotionX = motionX, beforeMotionY = motionY, beforeMotionZ = motionZ;
        boolean crush = comboContact != null && comboContact.player == source.getEntity() && comboContact.crush;
        boolean blocked = !crush && !worldObj.isRemote && reaction.canBlock(source, amount);
        boolean previousGuard = guardingPlayerPunch;
        boolean previousTitanDamage = titanDamage;
        titanDamage = vsTitan;
        guardingPlayerPunch = blocked && source.getEntity() instanceof EntityPlayer;
        boolean hurt;
        try {
            hurt = super.attackEntityFrom(source, blocked && !guardingPlayerPunch
                    ? amount * HitResponse.BLOCKED_FRACTION : amount);
            if (source.getEntity() instanceof EntityPlayer) blocked = guardingPlayerPunch;
        } finally {
            preciseGuard = false;
            guardingPlayerPunch = previousGuard;
            titanDamage = previousTitanDamage;
        }
        boolean roundedTap = !worldObj.isRemote && hurt && amount > 0 && getHealth() == before
                && Math.ulp(before) > 1 && PlayerMelee.bareStrike(source);
        if (!worldObj.isRemote && (getHealth() < before || roundedTap)) powers.hit();
        if (vsTitan) {
            motionX = beforeMotionX;
            motionY = beforeMotionY;
            motionZ = beforeMotionZ;
            return hurt;
        }
        if (hurt && !worldObj.isRemote) {
            if (companion.party.downed()) return true;
            if (squad.active() && getHealth()<before && source.getEntity() instanceof EntityPlayer)
                squad.hitBy((EntityPlayer)source.getEntity());
            if (evasion.active() && getHealth() < before) evasion.stop();
            Entity attacker = source.getEntity();
            if (!isEntityAlive()) return hurt;
            if (!blocked && getHealth() < before && attacker instanceof EntityLivingBase
                    && attacker != this && !isOnSameTeam((EntityLivingBase)attacker)) {
                ki.tookDamage();
                counterEnergy.hurt();
            }
            if (attacker instanceof EntityLivingBase) brain.retaliate((EntityLivingBase) attacker);
            if (attacker instanceof EntityPlayer && comboContact == null
                    && before >= getHealth() && before - getHealth() <= .001F * getMaxHealth()
                    && (roundedTap || before > getHealth() && PlayerMelee.bareStrike(source))) {
                if (before > getHealth() && !blocked) {
                    ki.onDamage((EntityLivingBase)attacker, true, before - getHealth(), getMaxHealth());
                    if (attacker == getAttackTarget()) mind.tookHit((EntityPlayer)attacker, before - getHealth());
                }
                motionX = beforeMotionX;
                motionY = beforeMotionY;
                motionZ = beforeMotionZ;
                reaction.hit((EntityPlayer)attacker, before - getHealth(), true, blocked, amount, true);
                velocityChanged = true;
                return hurt;
            }
            Entity shot = source.getSourceOfDamage();
            boolean piercing = shot instanceof DbeKiWave && ((DbeKiWave) shot).isSpiral()
                    || shot instanceof JinRyuu.JRMCore.entity.EntityEnergyAtt
                    && ((JinRyuu.JRMCore.entity.EntityEnergyAtt) shot).isSpiral();
            if (piercing) {
                // Penetration never enters the heavy launch or melee recoil path.
                motionX = beforeMotionX;
                motionY = beforeMotionY;
                motionZ = beforeMotionZ;
                if (getHealth() < before) {
                    ki.stop(false);
                    if (attacker instanceof EntityPlayer && attacker == getAttackTarget())
                        mind.tookHit((EntityPlayer) attacker, before - getHealth());
                    if (!isActionLocked() && !reaction.occupied() && !isCasting()) startAction("hit_left", 5);
                }
                return hurt;
            }
            boolean heavyNpcHit = amount >= getMaxHealth() * 0.05F && isHeavyHitCaster(attacker);
            if (heavyNpcHit) {
                // CN: 近似联动 CNPC+ Heavy Hit：NPC 重击达到 5% 最大生命 → absorb 击飞。
                // EN: CNPC+ Heavy Hit hook: NPC hit >=5% max HP → absorb knockback.
                startAbsorbKnockback(attacker, amount);
                return hurt;
            }
            if (attacker instanceof EntityLivingBase && getHealth() < before) {
                // Ignore vanilla knockback on a trade. HitResponse chooses whether
                // to stop a movement, preserve a committed attack or start a launch.
                motionY = beforeMotionY;
                if (!blocked && shot instanceof DbeKiBlast && ((DbeKiBlast)shot).isRain()
                        && reaction.rideThroughRain(before - getHealth())) {
                    motionX = beforeMotionX;
                    motionZ = beforeMotionZ;
                    ((DbeKiBlast)shot).suppressRainImpulse();
                    return hurt;
                }
                if (attacker instanceof EntityPlayer) {
                    motionX = beforeMotionX;
                    motionZ = beforeMotionZ;
                    if (!blocked && attacker == getAttackTarget()) {
                        mind.tookHit((EntityPlayer)attacker, before - getHealth());
                    }
                }
                boolean direct = source.getSourceOfDamage() == attacker && !source.isProjectile()
                    && !source.isMagicDamage() && !PlayerEvasion.isKi(source);
                boolean light = direct && PlayerMelee.bareStrike(source);
                ki.onDamage((EntityLivingBase)attacker, light && !blocked, before - getHealth(), getMaxHealth());
                if (blocked && source instanceof HitResponse.Strike) ((HitResponse.Strike)source).blocked = true;
                reaction.hit((EntityLivingBase) attacker, before - getHealth(), direct, blocked, amount, light);
                if (!blocked && source.getSourceOfDamage() instanceof JinRyuu.JRMCore.entity.EntityEnergyAtt)
                    KiImpulse.nativeHit((JinRyuu.JRMCore.entity.EntityEnergyAtt)source.getSourceOfDamage(),this);
                velocityChanged = true;
            }
        }
        return hurt;
    }

    @Override
    public void setDead() {
        if (!ExecutionGuard.forcedRemoval(this)) super.setDead();
    }

    @Override
    public void onDeath(DamageSource source) {
        if (!worldObj.isRemote && getHealth() > 0 && ExecutionGuard.protects(this)) {
            ExecutionGuard.refuse(this);
            return;
        }
        if (!worldObj.isRemote) powers.clearBonus();
        if (!worldObj.isRemote && companion.bound() && companion.party.collapse(source)) return;
        // CN: 死亡时立刻取消蓄力/爆气/脚本位移，只播死亡动作。
        // EN: Cancel charge/aura/scripted movement so death does not keep bursting.
        interruptForHit();
        setCasting(false, -1);
        setChargeVisualActive(false);
        auraBurst(0);
        setStateBit(EntitySync.EMPOWERED, false);
        cancelAction();
        startAction("death", 24);
        super.onDeath(source);
    }

    // ---------------------------------------------------------------- GeckoLib

    // Dedicated servers do not allocate controller state for fighters they never render.
    private FighterPlayback playback;

    public Animation movementClip(String name, Animation source, float thigh, float shin, float depth) {
        return playback == null ? source : playback.movementClip(name, source, thigh, shin, depth);
    }

    private boolean idleDisabled, hostAttacking;

    /** NPC+ owns the persisted flag. The renderer copies it to this display model. */
    public void setIdleDisabled(boolean disabled) { idleDisabled = disabled; }
    public boolean groundStride() { return playback != null && playback.groundStride(); }
    public boolean idlePaused() { return playback != null && playback.paused(); }
    public boolean idleDisabled() { return idleDisabled; }
    public void setHostAttacking(boolean attacking) { hostAttacking = attacking; }

    public boolean injuryAlert() { return hostAttacking || visualBit(EntitySync.ALERT); }
    public boolean relaxedPose() { return playback != null && playback.relaxedPose(); }

    @Override
    public void registerControllers(AnimationData data) {
        if (playback == null) playback = new FighterPlayback(this);
        playback.register(data);
    }

    @Override
    public AnimationFactory getFactory() {
        return this.factory;
    }

    @Override
    public int tickTimer() {
        return ticksExisted;
    }

    // ---------------------------------------------------------------- misc

    public SkillExecutor skillExecutor() {
        return skills;
    }

    /** Legacy compatibility: some tooling (and CNPC+) resolves the texture through this. */
    @Override
    public String getTexture() {
        return ModelAssets.resolveSkinPath(currentTextureKey());
    }

    public static List<MobProfile> allProfiles() {
        return MobProfiles.snapshot();
    }

    // ---------------------------------------------------------------- 气功蓄力（客户端渲染手上聚气点用）

    /** 正在蓄力的气功技能（只有 RANGED 才算"手上聚气"），没有则 null */
    public com.dragonblockentities.skill.Skill chargingKiSkill() {
        int id = getCastingSkill();
        if (id < 0) {
            return null;
        }
        com.dragonblockentities.skill.Skill s = com.dragonblockentities.skill.SkillRegistry.byId(id);
        if (s == null || s.category != com.dragonblockentities.skill.SkillCategory.RANGED) {
            return null;
        }
        return s;
    }

    public boolean isChargingKi() {
        return chargingKiSkill() != null;
    }

    /** Server has reached the visible part of the current charge. */
    public boolean isChargeVisualActive() {
        return visualBit(EntitySync.CHARGE);
    }

    public void setChargeVisualActive(boolean active) {
        setVisualBit(EntitySync.CHARGE, active);
    }

    private boolean visualBit(int flag) {
        return (dataWatcher.getWatchableObjectInt(DW_VISUALS) & flag) != 0;
    }

    private void setVisualBit(int flag, boolean active) {
        int old = dataWatcher.getWatchableObjectInt(DW_VISUALS);
        int next = active ? old | flag : old & ~flag;
        if (old != next) dataWatcher.updateObject(DW_VISUALS, next);
    }

    /** 蓄力进度 0..1：按"距离发射的剩余 tick / 技能的 castTicks"算（两侧都能算，不用额外同步） */
    public float castProgress(float partialTicks) {
        com.dragonblockentities.skill.Skill s = chargingKiSkill();
        if (s == null) {
            return 0F;
        }
        int total = kaiokenWave() ? KaiokenAttack.CHARGE_TICKS : Math.max(1, s.castTicks);
        float left = castTimerTicks() - partialTicks;
        return Math.max(0F, Math.min(1F, 1F - left / total));
    }

    /** 聚气点的 DBC 气功颜色（1..8）：技能指定优先，否则用生物自己的攻击色 */
    public int chargeKiColor() {
        MobProfile p = getProfile();
        com.dragonblockentities.skill.Skill s = chargingKiSkill();
        if (s != null) {
            // 元气弹固定白蓝配色，不受生物颜色配置影响。
            if (s.id == 9) {
                return 2;
            }
            int configured = p == null ? -1 : p.colorForSkill(s.id, -1);
            if (configured > 0) {
                return configured;
            }
            if (s.kiColor > 0) {
                return s.kiColor;
            }
        }
        return (p != null && p.attackColors.length > 0) ? p.attackColors[0] : 2;
    }

    /** 大波（kiType 5）双手聚气，其它技能只用右手 */
    public boolean chargeBothHands() {
        com.dragonblockentities.skill.Skill s = chargingKiSkill();
        return s != null && s.bothHands;
    }
}
