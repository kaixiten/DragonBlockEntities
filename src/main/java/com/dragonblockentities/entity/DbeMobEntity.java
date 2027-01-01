package com.dragonblockentities.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dragonblockentities.lib.DbeLog;
import com.dragonblockentities.lib.ModVars;
import com.dragonblockentities.skill.SkillRegistry;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import com.dragonblockentities.internal.gecko.core.AnimationState;
import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.IAnimationTickable;
import com.dragonblockentities.internal.gecko.core.PlayState;
import com.dragonblockentities.internal.gecko.core.builder.AnimationBuilder;
import com.dragonblockentities.internal.gecko.core.controller.AnimationController;
import com.dragonblockentities.internal.gecko.core.event.predicate.AnimationEvent;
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
    /** bit 0 casting, bit 1 flying, bit 2 action locked, bit 3 empowered aura, bits 4..6 aura style, bit 7 fast flight. */
    protected static final int DW_STATE = 24;
    protected static final int DW_SKILL = 25;
    protected static final int DW_ACTION = 26;
    /** 当前一次性动作动画的**编号**（见 {@link #ACTION_NAMES}）。名字不能靠字段同步，必须走 dataWatcher。 */
    protected static final int DW_ACTION_ID = 27;
    protected static final int DW_BURST = 28;
    /** 距离气功发射还剩多少 tick（蓄力进度用；动作锁长度≠蓄力长度，别拿 DW_ACTION 推） */
    protected static final int DW_CAST = 29;
    /** Share the existing visual flags slot. Bit zero keeps the original charge timing. */
    private static final int DW_VISUALS = 30;
    // EntityDBC uses slot 23. Each end of a throw tracks the other entity for render interpolation.
    private static final int DW_GRIP = 31;
    private static final int VISUAL_CHARGE = 1, VISUAL_WINDUP = 2;
    // Higher bits count relocations. Only a confirmed post-launch rear attack
    // opts the latest relocation into the departure effect.
    private static final int VISUAL_REAR = 4, VISUAL_BEAM = 8, BLINK_STEP = 16;

    public static final int STATE_CASTING = 1;
    public static final int STATE_FLYING = 2;
    public static final int STATE_ACTION = 4;
    private static final int STATE_EMPOWERED = 8;
    private static final int STATE_CHASE_FLIGHT = 0x80;
    private float flightSlope, rushGlow, prevRushGlow;
    private int clientPunchHold;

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

    /**
     * 一次性动作动画名 → 编号。**客户端播放动画只认编号**：
     * {@code pendingAction} 是服务端字段，同步不到客户端；只同步 tick 数的话
     * 客户端 {@code actionPredicate} 永远拿到 null → 一次性动画（气功蓄力/出拳/冲刺）在客户端根本不播，
     * 看上去就是"蓄力/动作毛都没有"。新增动作动画记得往这里加名字（只能追加，不能改顺序）。
     */
    private static final String[] ACTION_NAMES = {
        "ki_wave", "punch_r", "combo1", "combo2", "combo3", "dodge", "dash", "aura_burst", "hurt", "death",
        "ki_spiritbomb", "absorb", "dash_front", "landing", "evasion_back",
        // DragonMineZ 气功剪辑（2026-10-14 换的），**换/加动画务必同时加进这张表**，
        // 否则 startAction(actionId==0) 直接返回 false：服务端照样蓄力+放光球，客户端一个动画都不播。
        "ki_kame", "ki_bigbang", "ki_barrage", "ki_kienzan", "ki_special_beam",
        "hit_left", "hit_right", "hit_heavy", "stagger", "recover", "guard",
        "ki_focus", "power_punch", "push_kick", "uppercut", "rush_jabs", "rush_kick", "guard_hit", "air_retreat",
        "hit_back", "hit_flank_l", "hit_flank_r", "hit_wall", "hit_floor",
        "air_slip_up", "air_slip_down", "air_recover",
        "body_hook", "turn_kick", "lift_dash", "air_hammer", "cross_punch",
        "low_sweep", null, "air_knee", "angle_step", "ki_snap", "drive_punch", // retired slot kept for packet IDs
        "burst_hook", "flight_punch", "flank_dash", "flank_punch",
        "ki_galick", "ki_finalflash", "ki_masenko", "ki_focus_cannon", "lead_jab",
        "pair_straights", "pair_hook_cross", "pair_roundhouse", "pair_power", "pair_launch",
        "grab", "grabbed", "ki_ball", "ki_kikoho", "ki_burning", "ki_laser",
        "broly_catch", "broly_carry", "broly_slam", "broly_throw", "broly_windup"
    };

    private final AnimationFactory factory = new AnimationFactory(this);

    private String pendingAction = null;
    private int actionTicks = 0;
    private int burstTicks = 0;
    final CombatKi ki = new CombatKi(this);
    final CombatMind mind = new CombatMind(this);
    final CombatDuel duel = new CombatDuel(this);
    final AerialCombat air = new AerialCombat(this);
    private final SkillExecutor skills = new SkillExecutor(this);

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
        this.dataWatcher.addObject(DW_STATE, Byte.valueOf((byte) 0));
        this.dataWatcher.addObject(DW_SKILL, Integer.valueOf(-1));
        this.dataWatcher.addObject(DW_ACTION, Integer.valueOf(0));
        this.dataWatcher.addObject(DW_ACTION_ID, Integer.valueOf(0));
        this.dataWatcher.addObject(DW_BURST, Integer.valueOf(0));
        this.dataWatcher.addObject(DW_CAST, Integer.valueOf(0));
        this.dataWatcher.addObject(DW_VISUALS, Integer.valueOf(0));
        this.dataWatcher.addObject(DW_GRIP, Integer.valueOf(-1));
    }

    /** 距离发射的剩余 tick（同步给客户端算蓄力进度） */
    public void setCastTimer(int ticks) {
        dataWatcher.updateObject(DW_CAST, Integer.valueOf(Math.max(0, ticks)));
    }

    public int castTimerTicks() {
        return dataWatcher.getWatchableObjectInt(DW_CAST);
    }

    /** 动画名 → 编号（0 = 无） */
    private static int actionId(String name) {
        if (name == null) return 0;
        for (int i = 0; i < ACTION_NAMES.length; i++) {
            if (name.equals(ACTION_NAMES[i])) return i + 1;
        }
        return 0;
    }

    /** 编号 → 动画名（null = 无） */
    private static String actionName(int id) {
        if (id <= 0 || id > ACTION_NAMES.length) return null;
        return ACTION_NAMES[id - 1];
    }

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

    public int getCastingSkill() { return dataWatcher.getWatchableObjectInt(DW_SKILL); }

    public void setCasting(boolean casting, int skillId) {
        setStateBit(STATE_CASTING, casting);
        dataWatcher.updateObject(DW_SKILL, Integer.valueOf(casting ? skillId : -1));
    }

    public boolean isActionLocked() { return stateBit(STATE_ACTION); }

    /** CN: 立即结束当前动作动画。 EN: Stop the current one-shot action immediately. */
    public void cancelAction() {
        companion.rescue.stopFollowUp();
        footwork.clear();
        punchTarget = null;
        actionTicks = 0;
        dataWatcher.updateObject(DW_ACTION, 0);
        meleeActionLock = false;
        setStateBit(STATE_ACTION, false);
        pendingAction = null;
    }

    /** Starts a one-shot animation; returns false while another action still runs. */
    public boolean startAction(String animationName, int ticks) {
        int id = actionId(animationName);
        if (id == 0) {
            DbeLog.warn("unknown action animation: " + animationName);
            return false;
        }
        boolean meleeAnimation = animationName.equals("combo1") || animationName.equals("combo2")
            || isRush(animationName);
        // CN: 近战连段允许覆盖上一段动作锁，否则 combo2 永远起不来。
        // EN: Allow the next melee combo to replace the previous melee action lock.
        if (stateBit(STATE_ACTION) && actionTicks > 2 && !(meleeAnimation && meleeActionLock)) return false;
        this.meleeActionLock = meleeAnimation;
        pendingAction = animationName;
        actionTicks = Math.max(1, ticks);
        // 动画**名字**必须同步（客户端只认编号）；tick 数给动作锁和蓄力进度用
        dataWatcher.updateObject(DW_ACTION_ID, Integer.valueOf(id));
        dataWatcher.updateObject(DW_ACTION, Integer.valueOf(actionTicks));
        setStateBit(STATE_ACTION, true);
        return true;
    }

    /** 当前一次性动作动画名：两侧都从 dataWatcher 的编号还原（服务端字段同步不过去） */
    public String getCurrentAction() {
        return actionName(dataWatcher.getWatchableObjectInt(DW_ACTION_ID));
    }

    public int actionTicks() { return actionTicks; }

    public int burstTicks() { return dataWatcher.getWatchableObjectInt(DW_BURST); }
    public boolean gatheringKi() { return isActionLocked() && "ki_focus".equals(getCurrentAction()); }
    public boolean empowered() { return stateBit(STATE_EMPOWERED); }
    void syncEmpowered(boolean active) { setStateBit(STATE_EMPOWERED, active); }

    /** Form selects the materials. Only an active charge, burst or timed mode can light them. */
    public float auraScale() {
        if (!hasAnyAura() || !isEntityAlive()) return 0;
        if (gatheringKi()) return 1.55F;
        if (isChargingKi() && isChargeVisualActive()) return 1.30F;
        if (empowered()) return 1.25F;
        return burstTicks() > 0 ? 1 : 0;
    }

    public void auraBurst(int ticks) {
        burstTicks = ticks;
        dataWatcher.updateObject(DW_BURST, Integer.valueOf(ticks));
    }

    private String combatTeam = "";
    public final Companion companion = new Companion(this);

    public void setCombatTeam(String team) {
        combatTeam = team == null ? "" : team;
    }

    public String combatTeam() { return combatTeam; }

    @Override
    public void writeEntityToNBT(net.minecraft.nbt.NBTTagCompound nbt) {
        super.writeEntityToNBT(nbt);
        nbt.setString("DbeCombatTeam", combatTeam);
        nbt.setShort("Anger", (short) angerLevel);
        companion.save(nbt);
        ki.save(nbt);
        nbt.setString("DbeAuraStyle", auraStyle().name());
    }

    @Override
    public void readEntityFromNBT(net.minecraft.nbt.NBTTagCompound nbt) {
        super.readEntityFromNBT(nbt);
        setCombatTeam(nbt.getString("DbeCombatTeam"));
        companion.load(nbt);
        ki.load(nbt);
        setAuraStyle(AuraStyle.parse(nbt.getString("DbeAuraStyle")));
        angerLevel = companion.bound() ? 0 : nbt.getShort("Anger");
    }

    // EntityDBCNeut privately broadcasts player aggression on hit AND death to
    // every neutral fighter within 32 blocks. Extend EntityDBC directly so only
    // NpcBrain handles retaliation. Reject external player targets at all three
    // vanilla entry points, without displacing a legitimate combat target.
    @Override public void setAttackTarget(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer && companion.bound())) super.setAttackTarget(target);
    }

    @Override public void setRevengeTarget(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer && companion.bound())) super.setRevengeTarget(target);
    }

    @Override public void setTarget(Entity target) {
        if (!(target instanceof EntityPlayer && companion.bound())) super.setTarget(target);
    }

    @Override protected Entity findPlayerToAttack() { return null; }

    // EntityDBC defaults to the legacy player-only AI. Run the vanilla path navigator
    // and move helper instead, with NpcBrain as the only writer of combat intent.
    @Override protected boolean isAIEnabled() { return true; }
    @Override public void lookForTarget() {}

    void blinkTo(double x, double y, double z) {
        setPositionAndUpdate(x, y, z);
        int bits = dataWatcher.getWatchableObjectInt(DW_VISUALS);
        dataWatcher.updateObject(DW_VISUALS, (bits + BLINK_STEP) & ~VISUAL_REAR);
    }

    public int blinkSequence() { return dataWatcher.getWatchableObjectInt(DW_VISUALS) >>> 4; }
    public boolean rearStrikeBlink() { return visualBit(VISUAL_REAR); }
    void markRearStrikeBlink() { setVisualBit(VISUAL_REAR, true); }

    public void teleportBehindTarget() {
        teleportBehind(getAttackTarget(), false);
    }

    void guardRiposte(EntityLivingBase target) {
        if (meleeCooldown > 0 || punchTarget != null || skills.isBusy() || skills.isWaveActive()
                || isActionLocked() && !"guard_hit".equals(getCurrentAction())) return;
        if (!teleportBehind(target, true)) return;
        cancelAction();
        meleeComboIndex = 0;
        if (attackEntityAsMob(target)) ki.pay(com.dragonblockentities.skill.SkillRegistry.TELEPORT);
    }

    private boolean teleportBehind(EntityLivingBase target, boolean counter) {
        if (!moveBehind(target, counter, counter ? 1.20 : 1.65)) return false;
        playSound("jinryuudragonbc:DBC3.teleport", 1, 1);
        return true;
    }

    boolean moveBehind(EntityLivingBase target, boolean counter, double distance) {
        if (worldObj.isRemote || reaction.holdingGround() || !getProfile().canTeleport || !CombatRules.canHit(this, target)) return false;
        int[] turns = counter ? new int[]{0, 25, -25, 45, -45} : new int[]{0, 45, -45, 90, -90};
        for (int turn : turns) {
            double angle = Math.toRadians(target.rotationYaw + turn);
            double x = target.posX + Math.sin(angle) * distance;
            double z = target.posZ - Math.cos(angle) * distance;
            double y = target.boundingBox.minY;
            int ix = (int)Math.floor(x), iy = (int)Math.floor(y), iz = (int)Math.floor(z);
            if (!worldObj.checkChunksExist(ix-1, iy, iz-1, ix+1, iy+2, iz+1)) continue;
            net.minecraft.util.AxisAlignedBB box = boundingBox.getOffsetBoundingBox(x - posX, y - posY, z - posZ);
            if (!worldObj.checkNoEntityCollision(box, this) || !worldObj.getCollidingBoundingBoxes(this, box).isEmpty()
                    || worldObj.isAnyLiquid(box) || worldObj.func_147470_e(box)) continue;
            if (worldObj.rayTraceBlocks(net.minecraft.util.Vec3.createVectorHelper(x, y + getEyeHeight(), z),
                    net.minecraft.util.Vec3.createVectorHelper(target.posX, target.posY + target.getEyeHeight(), target.posZ)) != null) continue;
            if (target.onGround && worldObj.getCollidingBoundingBoxes(this, box.getOffsetBoundingBox(0, -.3, 0)).isEmpty()) continue;
            getNavigator().clearPathEntity();
            blinkTo(x, y, z);
            motionX = motionY = motionZ = fallDistance = 0;
            faceEntity(target, 180, 90);
            rotationYawHead = renderYawOffset = rotationYaw;
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- profile-driven state

    public String currentModelKey() {
        return getProfile().modelKey;
    }

    public String currentTextureKey() {
        return getProfile().textureKey;
    }

    public float[] currentScale() {
        MobProfile profile = getProfile();
        SelectedRoster.Look appearance = SelectedRoster.get(profile.registryName);
        return appearance==null ? profile.modelScale : appearance.scale;
    }

    public AuraStyle auraStyle() {
        return AuraStyle.byId((dataWatcher.getWatchableObjectByte(DW_STATE) >>> 4) & 7);
    }

    // A form change selects a visual style explicitly. Ki amount and power-up never change it.
    public void setAuraStyle(AuraStyle style) {
        if (worldObj.isRemote) return;
        int flags = dataWatcher.getWatchableObjectByte(DW_STATE) & 0xff;
        int value = (flags & ~0x70) | ((style == null ? 0 : style.id) << 4);
        if (flags != value) dataWatcher.updateObject(DW_STATE, (byte)value);
    }

    public int currentAuraColor() {
        AuraStyle style = auraStyle();
        return style == AuraStyle.BASE ? getProfile().auraRGB() : style.color;
    }

    /** Second aura colour (flame core / lightning glow), falls back to the primary one. */
    public int currentAuraColor2() {
        AuraStyle style = auraStyle();
        return style == AuraStyle.BASE ? getProfile().auraRGB2() : style.accent;
    }

    public boolean currentAuraLightning() {
        return getProfile().auraLightning;
    }

    public boolean hasAnyAura() {
        return auraStyle() != AuraStyle.BASE || getProfile().hasAura();
    }

    /** Inherited DBC aggression timer, independent of aura visibility. */
    public int angerLevel() {
        return angerLevel;
    }

    // ---------------------------------------------------------------- tick

    private int noSkillTicks;

    /**
     * CN: 测试专用 —— 冻结 AI（不追击、不出拳、不抽技能），但**保留施法**。
     *     卡片要「强制放某个技能并看清光带」时用：AI 正常跑的话会追过来，
     *     中途进 DASH/MELEE 把强制施法打断（K-001 蓄力到 19/37 tick 就被 cancelCast 掐掉）。
     *     只给 testcard 用，游戏逻辑不读它。
     * EN: Test-only AI freeze: no chasing / melee / skill draws, but casting still works.
     *     Without it a forced cast gets interrupted by the AI closing in.
     */
    private boolean aiFrozenForTest = false;

    public void setAiFrozenForTest(boolean frozen) {
        this.aiFrozenForTest = frozen;
    }

    public boolean isAiFrozenForTest() {
        return aiFrozenForTest;
    }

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

    public boolean carryingForDrive() {
        if (!isActionLocked() || getCastingSkill() != SkillRegistry.BROLY_GRAB.id) return false;
        String action = getCurrentAction();
        return "broly_carry".equals(action) || "broly_windup".equals(action);
    }

    public float grabLift(float partial) {
        return (SpinThrow.RELEASE - castTimerTicks() - 1 + partial - SpinThrow.CATCH) / 10F;
    }

    public float grabYaw(float partial) {
        if (isCasting() && getCastingSkill() == com.dragonblockentities.skill.SkillRegistry.GRAB.id)
            return SpinThrow.angle(SpinThrow.RELEASE - castTimerTicks() - 1 + partial);
        if (!isActionLocked() || !"grab".equals(getCurrentAction())) return 0;
        int remaining = dataWatcher.getWatchableObjectInt(DW_ACTION);
        return SpinThrow.angle(com.dragonblockentities.skill.SkillRegistry.GRAB.animTicks - remaining - 1 + partial);
    }

    private boolean beingThrown() {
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
    final HitResponse reaction = new HitResponse(this);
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
        if (aiFrozenForTest || air.active() || footwork.active() || punchTarget instanceof EntityPlayer || duel.launch.pursuing()
                || reaction.holdingGround() || reaction.occupied() || isCasting()
                || skills.inPlayerCombo() || skills.isWaveActive()) {
            return true;
        }
        EntityLivingBase melee = getAttackTarget();
        if ((brain.state() == NpcBrain.State.MELEE || brain.state() == NpcBrain.State.RESCUE) && melee != null
                && getDistanceToEntity(melee) < MELEE_STOP_DISTANCE) {
            return true;
        }
        return isActionLocked() && !meleeActionLock;
    }

    /** CN: 开始一段脚本位移。 EN: Start a scripted horizontal movement. */
    private void startScriptedMove(String animation, int ticks, double dx, double dz, double distance, int mode) {
        if (mode != 1 && reaction.holdingGround()) return;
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
        if (onGround) return;
        EntityLivingBase target = getAttackTarget();
        boolean close = target != null && target.posY <= posY + 1 && getDistanceToEntity(target) <= 10;
        spiritRecovery = close ? 1 : ticks + 1;
        motionY = fallDistance = 0;
    }

    /** Short hover for an ordinary ranged attack cast in flight. */
    public void startSpiritHover(int ticks) {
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
                startScriptedMove("angle_step", 6, x, z, 1, 3);
                meleeComboIndex = 0;
                return scriptedTicks > 0;
            }
        }
        return false;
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

    void stopForImpact() {
        spiritRecovery = 0;
        // Clearing the path alone leaves the current move request and dash alive.
        motionX = motionZ = 0;
        moveForward = moveStrafing = 0;
        airHoverTicks = 0;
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
        if (("angle_step".equals(getCurrentAction()) || scriptedMode == 2 && getAttackTarget() instanceof EntityPlayer)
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
        boolean settling = mode == 3 && scriptedTicks == 0 && "air_retreat".equals(getCurrentAction());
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

    @Override
    public void moveEntity(double x, double y, double z) {
        if (beingThrown() || isCasting() && (getCastingSkill() == SkillRegistry.GRAB.id
                || getCastingSkill() == SkillRegistry.BROLY_GRAB.id)) {
            motionX = motionY = motionZ = fallDistance = 0;
            return;
        }
        // DBC 父类 AI 在 super.onLivingUpdate() 里才真正调用 moveEntity。
        // 只在 onLivingUpdate 末尾清零 motion 太晚，这一 tick 的位移已经发生。
        // 所以这里直接取消水平位移，避免蓄力/发射/爆气/攻击时平移。
        if (!worldObj.isRemote && scriptedTicks > 0 && !inScriptedMove) {
            return;
        }
        // A cast owns vertical movement even when the navigation AI is suspended.
        if (!worldObj.isRemote && !inScriptedMove) {
            if (chargingSpiritBomb()) {
                y = motionY = skills.spiritLift();
                fallDistance = 0;
            } else if (ki.charging() || isChargingKi() || skills.isWaveActive()) {
                x = z = motionX = motionY = motionZ = 0;
                y = onGround ? -.001D : 0;
            } else if (spiritRecovery > 0 && !reaction.occupied() && !onGround) {
                y = motionY = spiritRecovery > 1 ? 0 : Math.max(-.24D, y);
                fallDistance = 0;
            }
        }
        // A hovering mob may receive no movement packet for many ticks. Vanilla's local
        // gravity would make it fall between packets. Airborne displacement (including
        // knockback) already arrives through the tracker's position interpolation.
        if (worldObj.isRemote && stateBit(STATE_FLYING)) {
            x = y = z = motionX = motionY = motionZ = fallDistance = 0;
        } else if (!worldObj.isRemote && air.holdHeight() && !inScriptedMove) {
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

    private int heardCast = -1;

    @Override
    public void onLivingUpdate() {
        if (worldObj.isRemote) {
            int cast = getCastingSkill();
            if (cast != heardCast) {
                heardCast = cast;
                if (isChargingKi()) com.dragonblockentities.client.KiChargeSound.start(this, chargingKiSkill());
            }
            // Dash and flight are sent every tick. Vanilla's three-tick interpolation
            // otherwise finishes the approach on screen after the hit has landed.
            boolean firstImpact = hurtTime > 0 && hurtTime >= maxHurtTime - 1 && isActionLocked()
                    && (getCurrentAction().startsWith("hit_") || "stagger".equals(getCurrentAction())
                        || "guard_hit".equals(getCurrentAction()));
            // A counter or rear pursuit crosses the opponent in one tick. The move
            // and action packets can arrive in either order. Never lerp through the opponent.
            if (newPosRotationIncrements > 0 && isActionLocked() && getDistanceSq(newPosX, newPosY, newPosZ) > 1
                    && ("guard_hit".equals(getCurrentAction()) || "rush_jabs".equals(getCurrentAction())
                        || "lead_jab".equals(getCurrentAction()) || "flank_punch".equals(getCurrentAction()))) {
                setPositionAndRotation(newPosX, newPosY, newPosZ, (float)newRotationYaw, (float)newRotationPitch);
                lastTickPosX = prevPosX = posX;
                lastTickPosY = prevPosY = posY;
                lastTickPosZ = prevPosZ = posZ;
                prevRenderYawOffset = renderYawOffset = prevRotationYawHead = rotationYawHead = rotationYaw;
                newPosRotationIncrements = 0;
                motionX = motionY = motionZ = 0;
            }
            if (newPosRotationIncrements > 1 && (firstImpact || beingThrown() || performingPair() || stateBit(STATE_FLYING)
                    || (isActionLocked() && ("dash_front".equals(getCurrentAction())
                        || "drive_punch".equals(getCurrentAction()) || "body_hook".equals(getCurrentAction())
                        || "burst_hook".equals(getCurrentAction()) || "flight_punch".equals(getCurrentAction()))))) {
                newPosRotationIncrements = 1;
            }
            if (firstImpact) motionX = motionZ = 0;
            if (stateBit(STATE_FLYING) && newPosRotationIncrements == 0) {
                // Recover any height lost before the first flight flag arrived.
                double altitude = serverPosY / 32.0;
                if (Math.abs(posY - altitude) > .125) setPosition(posX, altitude, posZ);
            }
        } else {
            air.observe(getAttackTarget());
        }
        if (!worldObj.isRemote && shouldLockMovement()) {
            this.motionX = 0.0D;
            this.motionZ = 0.0D;
            this.getNavigator().clearPathEntity();
        }
        super.onLivingUpdate();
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
        // 客户端不再产生任何粒子（原来这里是光环粒子风暴 clientAura()）；
        // 光环的颜色/闪电标记仍然保留在 profile 里，留给之后的 DBC 风格光环渲染用。
        if (worldObj.isRemote) {
            // Follow the actual path rather than the target's head pitch. A short
            // low-pass filter damps packet jitter without steering the server.
            double flat = Math.hypot(posX - prevPosX, posZ - prevPosZ);
            boolean dash = flyingPose() && isActionLocked()
                    && ("dash_front".equals(getCurrentAction()) || "flight_punch".equals(getCurrentAction())
                        || "flank_dash".equals(getCurrentAction()));
            // Carry the chamber into the brief pause before the next attack.
            // Animation only. Any real action, retreat or interruption takes priority.
            if (preparingFlyingPunch() || dash && "dash_front".equals(getCurrentAction())) {
                clientPunchHold = 12;
            } else if (isActionLocked() || flat > .32 || Math.abs(posY-prevPosY) > .7) {
                clientPunchHold = 0;
            } else if (clientPunchHold > 0) {
                clientPunchHold--;
            }
            boolean glide = chaseFlight() || dash || preparingFlyingPunch() && rushGlow > 0;
            prevRushGlow = rushGlow;
            // A flying attack has a stationary windup and recovery. Light up
            // only during actual travel, never on a blink or at a wall.
            if (glide && flat > .22 && flat < 2.8) rushGlow = Math.min(1, rushGlow + .62F);
            else rushGlow = Math.max(0, rushGlow - (isActionLocked() && !dash ? .85F : .44F));
            double slope = glide && flat > .08 ? Math.atan2(posY - prevPosY, flat) : 0;
            flightSlope += .45F * (MathHelper.clamp_double(slope, -.47, .56) - flightSlope);
            return;
        }
        if (getHealth() <= 0.0F || isDead) {
            return;
        }
        drive.tickThrown();
        if (grab.held()) return;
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
        mind.tick(getAttackTarget());
        duel.tick(getAttackTarget());
        ki.tick();
        reaction.tick();
        setVisualBit(VISUAL_BEAM, reaction.underBeam());
        if (!aiFrozenForTest && companion.bound()) brain.checkRescue();
        kickLaunch.tick();
        footwork.tick();
        if (punchTarget != null) tickPunch();
        reaction.tryRiposte();
        if (scriptedTicks > 0) {
            tickScriptedMove();
        }
        // CN: 测试冻结 —— 不跑行为树（否则会追击/出拳打断强制施法），
        //     但保留目标，施法系统照常工作。
        // EN: Test freeze — skip the behaviour tree (it would chase/melee and cancel a forced
        //     cast) while keeping the target so casting still works.
        if (aiFrozenForTest) {
            this.motionX = 0.0D;
            this.motionZ = 0.0D;
            getNavigator().clearPathEntity();
        } else {
            // 行为树根 Selector：每 tick 只选一个状态。
            duel.regroup();
            brain.tick();
            brain.tickMovement();
        }

        EntityLivingBase target = getAttackTarget();
        boolean ready = !aiFrozenForTest && !reaction.holdingGround() && !reaction.occupied() && scriptedTicks == 0 && !skills.isBusy()
            && !skills.isWaveActive();
        boolean free = ready && !isActionLocked();
        boolean rescuing = brain.state() == NpcBrain.State.RESCUE;
        meleeStance = (brain.state() == NpcBrain.State.MELEE || rescuing) && target != null && !aiFrozenForTest;
        boolean autoPair = !rescuing && !isSkillSuppressed() && target instanceof EntityPlayer;
        if (ready && meleeStance && meleeCooldown <= 0 && autoPair && (free || performingPair() && actionTicks == 1)
                && duel.canLinkPair((EntityPlayer)target)) {
            startPunch(target, true);
        } else if (free && meleeStance && meleeCooldown <= 0) {
            if (rescuing || companion.rescue.followUp(target) != null || !skills.tryMelee(target))
                startPunch(target, autoPair);
        } else if (target == null || getDistanceToEntity(target) > 5) {
            meleeComboIndex = 0;
        }
        EntityLivingBase destination = brain.state() == NpcBrain.State.FOLLOW_AIR ? companion.owner() : target;
        double fromX = posX, fromZ = posZ;
        tickFlight(destination);
        updateChasePose(destination, fromX, fromZ);
        if (free && !rescuing && !isActionLocked() && ticksExisted % 20 == 0 && onGround && evasionCooldown == 0
                && getHealth() < getMaxHealth() * .30F && target != null && getDistanceToEntity(target) <= 5
                && (!(target instanceof EntityPlayer) || duel.threatened())) {
            evasionDashes = 2;
            evasionCooldown = 140;
            startEvasionDash();
        }
        if (burstTicks > 0) dataWatcher.updateObject(DW_BURST, --burstTicks);
        if (actionTicks > 0) {
            actionTicks--;
            dataWatcher.updateObject(DW_ACTION, Integer.valueOf(actionTicks));
            if (actionTicks == 0) {
                setStateBit(STATE_ACTION, false);
                meleeActionLock = false;
                pendingAction = null;
            }
        }
        setStateBit(STATE_FLYING, isFlightActive());
        unstickFromBlocks();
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
        skills.tick();
    }

    void moveInFlight(double x, double y, double z) {
        // Lunges and combo steps bypass vanilla pathing. An unbroken attack
        // can still finish at its current reach, without walking up the beam.
        if (reaction.underBeam()) return;
        super.moveEntity(x, y, z);
        velocityChanged = true;
    }

    private void tickFlight(EntityLivingBase target) {
        if (chargingSpiritBomb()) {
            spiritRecovery = 0;
            if (air.active()) air.tick(target);
            motionY = fallDistance = 0;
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
        if (duel.lights.returning() && target instanceof EntityPlayer && brain.state() == NpcBrain.State.PURSUIT
                && !isActionLocked() && !reaction.occupied() && !aiFrozenForTest && scriptedTicks == 0) {
            airHoverTicks = 2;
            duel.lights.fly((EntityPlayer)target);
            return;
        }
        if (air.active()) {
            airHoverTicks = 0;
            air.tick(target);
            return;
        }
        if (aiFrozenForTest || target == null || scriptedTicks > 0 || reaction.holdingGround() || reaction.occupied()) {
            airHoverTicks = 0;
            return;
        }
        if (isCasting() || skills.isWaveActive()) {
            if (!onGround) airHoverTicks = Math.max(airHoverTicks, 2);
            fallDistance = 0;
            return;
        }
        boolean following = brain.state() == NpcBrain.State.FOLLOW_AIR;
        boolean closing = brain.state() == NpcBrain.State.RESCUE
            && getDistanceToEntity(target) > MELEE_STOP_DISTANCE && canEntityBeSeen(target);
        if (!following && !closing && brain.state() != NpcBrain.State.FLY) {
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
        double dx = target.posX - posX, dz = target.posZ - posZ;
        double flat = Math.hypot(dx, dz);
        // An assisted launch is short. Match its horizontal recoil before the
        // target lands, then use the usual reach, facing and sight tests.
        boolean pursuing = !following && !strikeCommitted() && companion.rescue.followUp(target) != null;
        double speed = pursuing ? Math.min(.60, Math.max(0, (flat - 1.2) * .6))
                : Math.min(.78, Math.max(0, (flat - (following ? 2.6 : 1.55)) * .14));
        double lift = MathHelper.clamp_double((target.posY - posY + (!following && !closing && target.onGround ? 1 : 0)) * .32, -.48, .54);
        motionX = motionZ = 0;
        motionY = 0;
        double ratio = speed / Math.max(flat, .001);
        moveInFlight(dx * ratio, lift, dz * ratio);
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
        if (brain == null || aiFrozenForTest || reaction.occupied() || shouldLockMovement()) return 0;
        if (brain.state() == NpcBrain.State.DISENGAGE) return .25F;
        if (brain.state() == NpcBrain.State.FOLLOW) return .33F;
        if (brain.state() != NpcBrain.State.CHASE && brain.state() != NpcBrain.State.MELEE
                && brain.state() != NpcBrain.State.RESCUE) return 0;
        return (float) Math.min(.38, getProfile().movementSpeed);
    }

    public NpcBrain brain() {
        return brain;
    }

    public int scriptedMode() {
        return scriptedMode;
    }

    public boolean canUseFlight() {
        // CN: 原来恒返回 true，没有任何门槛。飞行本身不是错，坏的是"进了 FLY 却动不了"。
        //     这里给出真实条件：动作锁住（正在播一次性动作）时不能起飞，
        //     否则会在半空播着动作悬停（根因2 的另一半）。
        // EN: Used to always return true. Flight itself is fine; entering FLY while frozen is not.
        return !isActionLocked() || isCasting();
    }

    /** CN: 飞行是否已经冷却好（空中目标/头顶目标会绕过这个检查）。 */
    public boolean flightReady() {
        return airHoverTicks > 0 || flightCooldown <= 0;
    }

    public boolean flyingPose() { return stateBit(STATE_FLYING); }
    public boolean chaseFlight() { return stateBit(STATE_CHASE_FLIGHT) && !isActionLocked(); }
    public boolean holdingPunchPose() {
        return clientPunchHold > 0 && !preparingFlyingPunch() && !isActionLocked() && !chaseFlight();
    }
    public float flightSlope() { return flightSlope; }
    public float rushGlow(float partial) { return prevRushGlow + (rushGlow - prevRushGlow) * partial; }

    // The client cannot reliably tell an attack target from a companion's
    // owner. Send just the pose change, without reserving an attack or a hit.
    public boolean preparingFlyingPunch() {
        return flyingPose() && !isActionLocked() && visualBit(VISUAL_WINDUP);
    }

    private int nextRushSound;

    void soundRush(boolean flight) {
        if (ticksExisted < nextRushSound) return;
        CombatSounds.dash(this, flight);
        nextRushSound = ticksExisted + 10;
    }

    private void updateChasePose(EntityLivingBase dest, double fromX, double fromZ) {
        boolean fast = false, windup = false;
        if (dest != null && isFlightActive() && !isActionLocked() && !strikeCommitted()) {
            double dx = dest.posX - fromX, dz = dest.posZ - fromZ;
            double flat = Math.hypot(dx, dz);
            double advance = ((posX - fromX)*dx + (posZ - fromZ)*dz) / Math.max(.01, flat);
            boolean cruising = stateBit(STATE_CHASE_FLIGHT);
            fast = flat >= (duel.lights.returning() ? 3.5 : cruising ? 6.5 : 9)
                && advance >= (cruising ? .32 : .48);
            // Allow several frames to load the fist even on the fastest return.
            // A sideways pass, hover, retreat or friendly follow must not wind up.
            if (dest == getAttackTarget() && brain.state() != NpcBrain.State.FOLLOW_AIR
                    && advance > .12 && !isCollidedHorizontally && Math.abs(dest.posY-posY) < 1.9) {
                double range = MELEE_ENTER_DISTANCE + Math.min(5.6, advance * 4.5);
                if (visualBit(VISUAL_WINDUP)) range = Math.max(range, 5.5) + .6;
                windup = getDistanceSqToEntity(dest) <= range * range && canEntityBeSeen(dest);
            }
        }
        if (fast && !stateBit(STATE_CHASE_FLIGHT) && dest == getAttackTarget()) soundRush(true);
        setStateBit(STATE_CHASE_FLIGHT, fast);
        setVisualBit(VISUAL_WINDUP, windup);
    }

    protected boolean isFlightActive() {
        // CN: 只有真正处于悬停/飞行状态才播 fly_idle/fly_fast，普通下落/击退不算。
        // EN: Only actual hover/flight uses fly animations; falling/knockback must not.
        return !onGround && (chargingSpiritBomb() || spiritRecovery > 0 || airHoverTicks > 0 || air.active()
                || isCasting() && getCastingSkill() == SkillRegistry.BROLY_GRAB.id);
    }

    @Override
    public boolean attackEntityAsMob(net.minecraft.entity.Entity target) {
        return startPunch(target, false);
    }

    private boolean startPunch(net.minecraft.entity.Entity target, boolean autoPair) {
        if (!(target instanceof EntityLivingBase) || !CombatRules.canHit(this, (EntityLivingBase) target)
                || worldObj.isRemote || grab.held() || !canEntityBeSeen(target) || skills.isBusy() || skills.isWaveActive()
                || scriptedTicks > 0 || reaction.holdingGround() || meleeCooldown > 0
                || isActionLocked() && !(autoPair && performingPair() && actionTicks == 1)
                || getDistanceToEntity(target) > MELEE_ENTER_DISTANCE) return false;
        if (!air.aligned((EntityLivingBase)target)) return false;
        if (target instanceof EntityPlayer && !duel.open((EntityPlayer) target)
                && !duel.canWindUpHammer((EntityPlayer)target)
                && !(autoPair && duel.canLinkPair((EntityPlayer)target))) return false;
        boolean rescue = companion.rescue.active();
        boolean hammer = duel.launch.hammering();
        boolean rear = duel.lights.rear();
        boolean basic = target instanceof EntityPlayer && !rescue && !duel.launch.kicking() && !hammer && !rear;
        boolean tenth = basic && duel.tenthLight((EntityPlayer)target);
        boolean second = basic && duel.secondJab((EntityPlayer) target);
        String pair = basic && autoPair ? duel.pairAction((EntityPlayer)target)
                : companion.rescue.followUp((EntityLivingBase)target);
        int windup = pair != null ? 7 : hammer ? 6 : tenth ? 5 : rescue ? 4 : 3;
        if (basic && pair == null && footwork.settling((EntityLivingBase)target, windup)) return false;
        int duration = pair != null ? ("pair_launch".equals(pair) ? 12 : 11)
                : hammer ? 15 : tenth ? 13 : rescue ? 8 : 10;
        String clip = pair != null ? pair : rescue ? "combo1" : hammer ? "air_hammer"
            : rear || duel.launch.flanking() ? "flank_punch" : tenth ? "push_kick"
            : basic ? (second ? "cross_punch" : "lead_jab")
            : duel.launch.kicking() || meleeComboIndex == 1 ? "rush_kick" : "rush_jabs";
        if (!startAction(clip, duration)) return false;
        punchTarget = (EntityLivingBase) target;
        punchOriginX = posX;
        punchOriginY = posY;
        punchOriginZ = posZ;
        steppedIn = ("lead_jab".equals(clip) || basic && pair != null && !footwork.active() && !footwork.recoiling(punchTarget))
                && stepIntoJab(punchTarget);
        commitStrike(punchTarget);
        if (target instanceof EntityPlayer) duel.started((EntityPlayer)target, null);
        punchWindup = windup;
        pairDelay = 0;
        meleeCooldown = pair != null ? 10 : duration;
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
        if ("drive_punch".equals(getCurrentAction())) {
            EntityPlayer p = (EntityPlayer)punchTarget;
            if (p != getAttackTarget() || !CombatRules.canHit(this, p) || !canEntityBeSeen(p)
                    || !isActionLocked() || isAiFrozenForTest() || reaction.occupied()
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
            if (punchWindup == 7) CombatSounds.swing(this, true);
            // The lead contact is cosmetic. No damage event or velocity on this frame.
            if (punchWindup == 6 && canLandStrike(punchTarget, true)) {
                DbeKiImpact.contact(this, punchTarget, DbeKiImpact.LIGHT, .58F, true);
            }
            // A delayed client position can still be above the landing at tick ten.
            boolean kick = "pair_launch".equals(getCurrentAction());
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
        double dx = target.posX - posX, dz = target.posZ - posZ;
        double length = Math.hypot(dx, dz);
        if (length <= 1.17 || Math.abs(target.posY - posY) > 1) return false;
        double scale = Math.min(.68, length - 1.17) / length;
        double x = dx * scale, z = dz * scale;
        boolean grounded = !isFlightActive();
        if (!EscapeRoute.safeStep(this, x*.5, 0, z*.5, grounded)
                || !EscapeRoute.safeStep(this, x, 0, z, grounded)) return false;
        moveInFlight(x, grounded ? -.001 : 0, z);
        return true;
    }

    // Commit the attack direction during the tell. A player can step behind a punch
    // even if navigation turns the mob to face them before the contact frame.
    boolean strikeCommitted() {
        return punchTarget != null || skills.castingMelee();
    }

    private static boolean isRush(String action) {
        return isPair(action) || "lead_jab".equals(action) || "rush_jabs".equals(action) || "rush_kick".equals(action) || "drive_punch".equals(action)
            || "cross_punch".equals(action) || "body_hook".equals(action) || "turn_kick".equals(action)
            || "flank_punch".equals(action) || "air_knee".equals(action) || "burst_hook".equals(action) || "flight_punch".equals(action);
    }

    private static boolean isPair(String action) { return action != null && action.startsWith("pair_"); }

    public boolean performingPair() { return isActionLocked() && isPair(getCurrentAction()); }

    public boolean performingStrike() {
        return isActionLocked() && strikeClip(getCurrentAction());
    }

    private static boolean strikeClip(String action) {
        if (action != null && action.startsWith("broly_")) return true;
        return "grab".equals(action) || "power_punch".equals(action) || "push_kick".equals(action) || "uppercut".equals(action)
            || "air_hammer".equals(action) || "lift_dash".equals(action) || "flank_dash".equals(action)
            || "low_sweep".equals(action)
            || "combo1".equals(action) || "combo2".equals(action) || isRush(action);
    }

    void commitStrike(EntityLivingBase target) {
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

    boolean canLandStrike(EntityLivingBase target) {
        return canLandStrike(target, false);
    }

    private boolean canLandStrike(EntityLivingBase target, boolean glance) {
        if (!CombatRules.canHit(this, target) || getDistanceToEntity(target) > MELEE_ENTER_DISTANCE
                || !air.aligned(target) || !canEntityBeSeen(target)) return false;
        double dx = target.posX - posX, dz = target.posZ - posZ;
        double length = Math.hypot(dx, dz) * Math.hypot(strikeX, strikeZ);
        double dot = strikeX * dx + strikeZ * dz;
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
        if ("flight_punch".equals(move) && getDistanceToEntity(target) > 1.8) return false;
        if ("turn_kick".equals(move) || hook)
            return dot >= length * .57 && Math.abs(height) <= .85;
        double width = .66;
        if ("rush_kick".equals(move) || "push_kick".equals(move) || "pair_launch".equals(move)) width = .88;
        if ("air_knee".equals(move) && Math.hypot(dx, dz) > 1.15) return false;
        if ("uppercut".equals(move) || "air_knee".equals(move)) width = .78;
        if ("air_hammer".equals(move)) width = .82;
        if (!"uppercut".equals(move) && !"air_hammer".equals(move)
                && Math.abs(target.posY - strikeY) > (glance && footwork.recoiling(target) ? 1.05 : .78)) return false;
        return dot >= length * .68 && Math.abs(strikeX*dz - strikeZ*dx) <= width * Math.hypot(strikeX, strikeZ);
    }

    void missedStrike(EntityLivingBase target) {
        if (target instanceof EntityPlayer) duel.read.missed((EntityPlayer)target, strikeX, strikeZ, strikeY);
    }

    private void resolvePunch() {
        EntityLivingBase target = punchTarget;
        punchTarget = null;
        EntityPlayer player = target instanceof EntityPlayer ? (EntityPlayer) target : null;
        boolean hammer = "air_hammer".equals(getCurrentAction());
        if (target != getAttackTarget() || !canLandStrike(target) || reaction.occupied()
                || (steppedIn && target.getDistanceSq(punchOriginX, punchOriginY, punchOriginZ)
                    > MELEE_ENTER_DISTANCE * MELEE_ENTER_DISTANCE)
                || ("flank_punch".equals(getCurrentAction()) && !duel.launch.flanking()
                    && (player == null || !duel.lights.behind(player)))
                || (hammer && (!duel.launch.hammering() || !air.canHammer(target)))) {
            companion.rescue.stopFollowUp();
            if (!reaction.occupied()) {
                missedStrike(target);
                duel.jabResult(target, false);
                if (player != null) meleeComboIndex = 0;
            }
            return;
        }
        float damage = (float) getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        float before = target.getHealth();
        float vitality = player == null ? 0 : CombatRules.vitality(player);
        HitResponse.Strike strike = new HitResponse.Strike(this, target);
        boolean hit = target.attackEntityFrom(strike, damage);
        boolean landed = player != null ? CombatRules.vitality(player) < vitality : target.getHealth() < before;
        if (player != null && landed && !strike.blocked && !duel.launch.kicking() && !hammer
                && ("lead_jab".equals(getCurrentAction()) || "cross_punch".equals(getCurrentAction())
                    || "drive_punch".equals(getCurrentAction()) || performingPair() && !"pair_launch".equals(getCurrentAction())))
            footwork.start(player, 9, true);
        if (player != null && !landed) duel.resisted(player);
        else duel.jabResult(target, landed && !strike.blocked);
        if (landed) DbeKiImpact.contact(this, target,
                strike.blocked ? DbeKiImpact.GUARD : hammer || "push_kick".equals(getCurrentAction()) || "pair_launch".equals(getCurrentAction())
                    || "flank_punch".equals(getCurrentAction()) ? DbeKiImpact.HEAVY : DbeKiImpact.LIGHT, hammer ? .85F : .75F);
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
        try {
            // CN: 直接置空，不再运行 DBC 的 AAiSystem。 EN: Drop DBC's AAiSystem entirely.
            this.aaiSystem = null;
            applyProfileMoveSpeed();
        } catch (Throwable ignored) {
        }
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

    /** CN: 反射读取 CNPC+ 当前技能，确认是 heavy_hit。 EN: Reflect CNPC+ current ability to confirm heavy_hit. */
    private static boolean isHeavyHitCaster(Entity entity) {
        if (entity == null || !entity.getClass().getName().contains("EntityNPCInterface")) {
            return false;
        }
        try {
            java.lang.reflect.Field abilitiesField = entity.getClass().getField("abilities");
            Object abilities = abilitiesField.get(entity);
            if (abilities == null) {
                return false;
            }
            Object ability = null;
            for (String methodName : new String[] { "getCurrentAbility", "getActiveAbility" }) {
                try {
                    ability = abilities.getClass().getMethod(methodName).invoke(abilities);
                    if (ability != null) break;
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (ability == null) {
                return false;
            }
            Object typeId = ability.getClass().getMethod("getTypeId").invoke(ability);
            return "ability.cnpc.heavy_hit".equals(String.valueOf(typeId));
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        if (source.getEntity() instanceof EntityPlayer && companion.belongsTo((EntityPlayer) source.getEntity())) return false;
        float before = getHealth();
        double beforeMotionX = motionX, beforeMotionY = motionY, beforeMotionZ = motionZ;
        boolean blocked = !worldObj.isRemote && !aiFrozenForTest && reaction.canBlock(source, amount);
        boolean hurt = super.attackEntityFrom(source, blocked ? amount * .35F : amount);
        if (hurt && !worldObj.isRemote) {
            Entity attacker = source.getEntity();
            if (!isEntityAlive()) return hurt;
            if (attacker instanceof EntityLivingBase) brain.retaliate((EntityLivingBase) attacker);
            boolean heavyNpcHit = amount >= getMaxHealth() * 0.05F && isHeavyHitCaster(attacker);
            if (heavyNpcHit) {
                // CN: 近似联动 CNPC+ Heavy Hit：NPC 重击达到 5% 最大生命 → absorb 击飞。
                // EN: CNPC+ Heavy Hit hook: NPC hit >=5% max HP → absorb knockback.
                startAbsorbKnockback(attacker, amount);
                return hurt;
            }
            if (attacker instanceof EntityLivingBase && !aiFrozenForTest && getHealth() < before) {
                // Ignore vanilla knockback on a trade. HitResponse chooses whether
                // to stop a movement, preserve a committed attack or start a launch.
                motionY = beforeMotionY;
                if (attacker instanceof EntityPlayer) {
                    motionX = beforeMotionX;
                    motionZ = beforeMotionZ;
                    if (!blocked && attacker == getAttackTarget()) {
                        mind.tookHit((EntityPlayer)attacker, before - getHealth());
                        if (ki.charging()) mind.disrupted((EntityLivingBase)attacker);
                    }
                }
                ki.stop(false); // Standalone energy refill, independent of skill windups.
                boolean direct = source.getSourceOfDamage() == attacker && !source.isProjectile() && !source.isMagicDamage();
                if (blocked && source instanceof HitResponse.Strike) ((HitResponse.Strike)source).blocked = true;
                reaction.hit((EntityLivingBase) attacker, before - getHealth(), direct, blocked, amount);
                if (source.getSourceOfDamage() instanceof JinRyuu.JRMCore.entity.EntityEnergyAtt)
                    reaction.dbcContact((JinRyuu.JRMCore.entity.EntityEnergyAtt)source.getSourceOfDamage());
                velocityChanged = true;
            }
        }
        return hurt;
    }

    @Override
    public void onDeath(DamageSource source) {
        // CN: 死亡时立刻取消蓄力/爆气/脚本位移，只播死亡动作。
        // EN: Cancel charge/aura/scripted movement so death does not keep bursting.
        interruptForHit();
        setCasting(false, -1);
        setChargeVisualActive(false);
        burstTicks = 0;
        dataWatcher.updateObject(DW_BURST, 0);
        setStateBit(STATE_EMPOWERED, false);
        cancelAction();
        startAction("death", 24);
        super.onDeath(source);
    }

    // ---------------------------------------------------------------- GeckoLib

    private <E extends IAnimatable> PlayState mainPredicate(AnimationEvent<E> event) {
        AnimationController<?> controller = event.getController();
        // While a one-shot action is running the action controller owns the rig.
        // If the locomotion controller keeps writing arm/leg queues, it can
        // overwrite the action and ki_kame ends up with idle arms.
        if (stateBit(STATE_ACTION)) {
            this.lastMainAnimation = null;
            return PlayState.STOP;
        }
        // Recoil is an explicit server action. Vanilla hurtTime also runs on
        // trades and must never add a hurt loop between two attack clips.
        String anim;
        if (this.deathTime > 0) {
            anim = "death";
        } else if (visualBit(VISUAL_BEAM)) {
            // Recoil changes limbSwingAmount even with no forward input.
            anim = flyingPose() ? "fly_idle" : "idle";
        } else if (holdingPunchPose()) {
            anim = "fly_brace";
        } else if (!onGround && !stateBit(STATE_FLYING)
                && !chargingSpiritBomb()
                && (motionY > 0.015D || fallDistance > 0.2F)) {
            // CN: 普通过跳/下落一直播 jump；飞行和元气弹升空不走这里。
            // EN: Normal airborne play "jump"; flight and Spirit Bomb ascent are excluded.
            anim = "jump";
        } else {
            // limbSwingAmount keeps decaying after the mob stops, which made a
            // stationary mob play "run in place". Decide from actual velocity.
            // Client motionX/motionZ are not reliable for a server-driven mob:
            // the server can slide the entity while the client still has motion 0
            // (idle animation while sliding). limbSwingAmount follows the actual
            // client-side position changes, so use it as the primary signal.
            double speed = Math.sqrt(motionX * motionX + motionZ * motionZ);
            float limb = event.getLimbSwingAmount();
            boolean moving = limb > 0.01F || speed > 0.015D;
            EntityLivingBase chase = getAttackTarget();
            boolean chasing = chase != null && getDistanceToEntity(chase) > 4.0D;
            boolean running = moving && (limb > 0.35F || speed > 0.06D || chasing);
            if (stateBit(STATE_FLYING)) {
                double travel = Math.hypot(posX - prevPosX, posZ - prevPosZ);
                double threshold = "fly_fast".equals(lastMainAnimation) ? .10 : .18;
                anim = preparingFlyingPunch() ? "fly_ready" : chaseFlight() ? "fly_chase"
                    : travel > threshold ? "fly_fast" : "fly_idle";
            } else if (moving) {
                anim = running ? "run" : "walk";
            } else {
                anim = "idle";
            }
        }
        if (!anim.equals(this.lastMainAnimation)) {
            controller.transitionLengthTicks = "fly_brace".equals(anim) ? 3 : "fly_ready".equals(anim) ? 1.6
                    : "fly_chase".equals(anim) ? 1.25 : stateBit(STATE_FLYING) ? 2.5 : 5;
            this.lastMainAnimation = anim;
            controller.markNeedsReload();
            controller.setAnimation(new AnimationBuilder().loop(anim));
        }
        return PlayState.CONTINUE;
    }

    private String lastActionAnimation;
    private int lastActionRemaining;

    private String lastMainAnimation;

    private <E extends IAnimatable> PlayState actionPredicate(AnimationEvent<E> event) {
        AnimationController<?> controller = event.getController();
        String action = getCurrentAction();
        if ("dash_front".equals(action) && flyingPose()) action = "air_dash";
        if (stateBit(STATE_ACTION) && action != null) {
            // Let the hands reach the muzzle just before the wave spawns, even if
            // the client first saw the windup several ticks after its start.
            boolean thrust = ("ki_galick".equals(action) || "ki_masenko".equals(action)
                    || "ki_burning".equals(action)) && castTimerTicks() <= 2;
            if (thrust) action += "_release";
            // Do NOT call setAnimation() every frame. GeckoLib 3 treats a repeated
            // playOnce while currentAnimation is null as a reload request, so the
            // action clip would stay on its first frame (ki_kame looked wrong /
            // frozen). Set it once per action change instead.
            // A second hit may restart the same clip without an intervening idle packet.
            int remaining = dataWatcher.getWatchableObjectInt(DW_ACTION);
            // A miss opens the punish window immediately. Play out the current
            // swing before blending to the six-tick recovery. A hit still interrupts.
            if ("recover".equals(action) && remaining > 6 && !"grab".equals(lastActionAnimation) && strikeClip(lastActionAnimation)
                    && controller.getCurrentAnimation() != null) return PlayState.CONTINUE;
            if (!action.equals(this.lastActionAnimation) || remaining > lastActionRemaining) {
                this.lastActionAnimation = action;
                controller.markNeedsReload();
                // Contacts are authored at the server hit frame; avoid adding a two-tick blend to the tell.
                boolean impact = "grabbed".equals(action) || action.startsWith("hit_") || "stagger".equals(action)
                    || action.startsWith("air_slip_") || "air_recover".equals(action);
                boolean slip = "dodge".equals(action) && remaining <= 6;
                controller.transitionLengthTicks = thrust || impact || slip || performingStrike() || "air_dash".equals(action)
                    || "ki_laser".equals(action) || "guard".equals(action) || "guard_hit".equals(action) ? .35 : 2;
                // Complete the lateral turn within the six-tick escape. Restore normal speed on the next clip.
                controller.setAnimationSpeed(slip ? 1.45D : 1.0D);
                controller.setAnimation("ki_focus".equals(action) ? new AnimationBuilder().loop(action)
                    : new AnimationBuilder().playOnce(action));
            }
            lastActionRemaining = remaining;
            return PlayState.CONTINUE;
        }
        this.lastActionAnimation = null;
        // CN: 动作结束后立刻停止控制器，避免 ki_spiritbomb 这种 loop 动作
        //     停留在最后一帧，把手臂/头部姿态永久留在模型上。
        // EN: Stop the controller immediately after the action; otherwise a looping
        //     clip can leave arm/head bones stuck in the last pose.
        return PlayState.STOP;
    }

    @Override
    public void registerControllers(AnimationData data) {
        AnimationController<DbeMobEntity> main = new AnimationController<DbeMobEntity>(this, "main", 5F, this::mainPredicate);
        main.setAnimationSpeed(1.1D);
        data.addAnimationController(main);
        AnimationController<DbeMobEntity> action = new AnimationController<DbeMobEntity>(
            this, "action", 2F, this::actionPredicate);
        action.setAnimationSpeed(1.0D);
        // Blockbench 的 sound keyframe：直接播放动画里写的 DBC 音效 id。
        action.registerSoundListener(event -> {
            if (event != null && event.sound != null && !event.sound.isEmpty()) {
                worldObj.playSoundAtEntity(this, event.sound, 0.7F, 1.0F);
            }
        });
        // Timing belongs to the server, even with no clients tracking this entity.
        data.addAnimationController(action);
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
        return ModVars.MOD_ID + ":textures/entity/" + currentTextureKey() + ".png";
    }

    public static List<MobProfile> allProfiles() {
        return Collections.unmodifiableList(new ArrayList<MobProfile>(MobProfiles.byName().values()));
    }

    /** name -> profile, filled while registering entities. */
    static final class MobProfiles {
        private static final Map<String, MobProfile> MAP = new LinkedHashMap<String, MobProfile>();

        static void put(MobProfile p) { MAP.put(p.registryName, p); }

        static Map<String, MobProfile> byName() { return MAP; }

        private MobProfiles() {}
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
        return visualBit(VISUAL_CHARGE);
    }

    public void setChargeVisualActive(boolean active) {
        setVisualBit(VISUAL_CHARGE, active);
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
        int total = Math.max(1, s.castTicks);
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
