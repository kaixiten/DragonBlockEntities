package com.dragonblockentities.testcard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.DbeKiBlast;
import com.dragonblockentities.entity.DbeKiWave;
import com.dragonblockentities.entity.NpcBrain;
import com.dragonblockentities.entity.SkillExecutor;
import com.dragonblockentities.skill.Skill;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;

/**
 * CN: 一次快照 —— 卡片断言的全部事实来源。
 * EN: One snapshot — the single source of truth for card assertions.
 *
 * <p>对齐 GunDam-Extra-NeoForge 的 {@code Facts}：卡片只写 {@code path}，这里负责把世界状态
 * 摊平成点路径可取的嵌套 Map。命名快照由 {@code probe as=xxx} 保存，断言用 {@code from} 回看。</p>
 *
 * <p>注意：所有数值都四舍五入到 3 位小数，避免浮点尾数让断言玄学失败。</p>
 */
public final class Facts {

    private Facts() {
    }

    public static Map<String, Object> empty() {
        return new LinkedHashMap<String, Object>();
    }

    /**
     * CN: 卡片运行期间的**累计**事实。单次 probe 只能抓瞬时状态，蓄力/发射可能正好错过；
     *     所以再维护一份全程累积（见过几次蓄力、放过几个弹幕、动过没有）。
     * EN: Cumulative facts over the whole card. A single probe only catches an instant, so casts
     *     can slip between probes; this records what was ever seen.
     */
    private static final Map<String, Object> CUMULATIVE = new LinkedHashMap<String, Object>();

    /** 上一帧的位置，用来算真实位移（飞行走 super.moveEntity，不经过 motionX/Z）。 */
    private static boolean hasPrevPos = false;
    private static double prevX;
    private static double prevY;
    private static double prevZ;

    public static void resetCumulative() {
        CUMULATIVE.clear();
        hasPrevPos = false;
        CUMULATIVE.put("cast_ticks", Integer.valueOf(0));
        CUMULATIVE.put("busy_ticks", Integer.valueOf(0));
        CUMULATIVE.put("ever_cast", Boolean.FALSE);
        CUMULATIVE.put("ever_fired", Boolean.FALSE);
        CUMULATIVE.put("max_blasts", Integer.valueOf(0));
        CUMULATIVE.put("max_waves", Integer.valueOf(0));
        CUMULATIVE.put("states_seen", new ArrayList<Object>());
        CUMULATIVE.put("ever_moved", Boolean.FALSE);
        CUMULATIVE.put("max_speed_h", Double.valueOf(0.0D));
        CUMULATIVE.put("action_locked_ticks", Integer.valueOf(0));
        CUMULATIVE.put("melee_ticks", Integer.valueOf(0));
        CUMULATIVE.put("fly_ticks", Integer.valueOf(0));
        CUMULATIVE.put("ever_power_up", Boolean.FALSE);
        CUMULATIVE.put("power_up_ticks", Integer.valueOf(0));
        CUMULATIVE.put("max_damage_multiplier", Double.valueOf(1.0D));
        // 按位置差算的真实位移（飞行不写 motion，只能看位置）
        CUMULATIVE.put("total_distance", Double.valueOf(0.0D));
        CUMULATIVE.put("max_step_h", Double.valueOf(0.0D));
        CUMULATIVE.put("max_step_y", Double.valueOf(0.0D));
        // 玩家掉血记录（证明近战/气功真的结算了伤害）
        CUMULATIVE.put("player_hp_lost", Double.valueOf(0.0D));
        CUMULATIVE.put("ever_damaged_player", Boolean.FALSE);
        CUMULATIVE.put("hit_events", Integer.valueOf(0));
        // 前冲（dash_front）记录
        CUMULATIVE.put("ever_dash", Boolean.FALSE);
        CUMULATIVE.put("dash_ticks", Integer.valueOf(0));
        CUMULATIVE.put("max_dash_step", Double.valueOf(0.0D));
        // 弹幕速度峰值（决定拉伸尾长 = 速度 × STRETCH_PER_SPEED）
        CUMULATIVE.put("max_blast_speed", Double.valueOf(0.0D));
        // 拉伸尾长峰值（证明高速时确实拉成光带）
        CUMULATIVE.put("max_tail_length", Double.valueOf(0.0D));
    }

    /** 每 tick 调用一次，累计当前帧的事实。 */
    @SuppressWarnings("unchecked")
    public static void accumulate(Map<String, Object> snapshot) {
        if (CUMULATIVE.isEmpty()) {
            resetCumulative();
        }
        Object casting = get(snapshot, "mob.casting");
        Object busy = get(snapshot, "mob.skill.busy");
        Object blasts = get(snapshot, "projectiles.blast_count");
        Object waves = get(snapshot, "projectiles.wave_count");
        Object state = get(snapshot, "mob.state");
        Object speedH = get(snapshot, "mob.speed_h");
        Object moved = get(snapshot, "mob.moved");
        Object locked = get(snapshot, "mob.action_locked");
        Object powerUp = get(snapshot, "mob.skill.power_up_ticks");
        Object dmgMul = get(snapshot, "mob.skill.damage_multiplier");

        // 爆气：powerUpTicks > 0 或伤害倍率 > 1 任一成立即记一次
        int pu = intOf(powerUp);
        double dm = doubleOf(dmgMul);
        if (pu > 0 || dm > 1.0D) {
            CUMULATIVE.put("ever_power_up", Boolean.TRUE);
        }
        if (pu > intOf(CUMULATIVE.get("power_up_ticks"))) {
            CUMULATIVE.put("power_up_ticks", Integer.valueOf(pu));
        }
        if (dm > doubleOf(CUMULATIVE.get("max_damage_multiplier"))) {
            CUMULATIVE.put("max_damage_multiplier", Double.valueOf(r3(dm)));
        }

        if (Boolean.TRUE.equals(casting)) {
            CUMULATIVE.put("cast_ticks", Integer.valueOf(intOf(CUMULATIVE.get("cast_ticks")) + 1));
            CUMULATIVE.put("ever_cast", Boolean.TRUE);
        }
        if (Boolean.TRUE.equals(busy)) {
            CUMULATIVE.put("busy_ticks", Integer.valueOf(intOf(CUMULATIVE.get("busy_ticks")) + 1));
        }
        if (Boolean.TRUE.equals(locked)) {
            CUMULATIVE.put("action_locked_ticks",
                Integer.valueOf(intOf(CUMULATIVE.get("action_locked_ticks")) + 1));
        }
        int b = intOf(blasts);
        if (b > 0) {
            CUMULATIVE.put("ever_fired", Boolean.TRUE);
            CUMULATIVE.put("max_blasts", Integer.valueOf(Math.max(intOf(CUMULATIVE.get("max_blasts")), b)));
        }
        int w = intOf(waves);
        if (w > 0) {
            CUMULATIVE.put("ever_fired", Boolean.TRUE);
            CUMULATIVE.put("max_waves", Integer.valueOf(Math.max(intOf(CUMULATIVE.get("max_waves")), w)));
        }
        if (state != null) {
            List<Object> seen = (List<Object>) CUMULATIVE.get("states_seen");
            String s = String.valueOf(state);
            if (!seen.contains(s)) {
                seen.add(s);
            }
            if ("MELEE".equals(s)) {
                CUMULATIVE.put("melee_ticks", Integer.valueOf(intOf(CUMULATIVE.get("melee_ticks")) + 1));
            }
            if ("FLY".equals(s)) {
                CUMULATIVE.put("fly_ticks", Integer.valueOf(intOf(CUMULATIVE.get("fly_ticks")) + 1));
            }
        }
        double sh = doubleOf(speedH);
        if (sh > doubleOf(CUMULATIVE.get("max_speed_h"))) {
            CUMULATIVE.put("max_speed_h", Double.valueOf(r3(sh)));
        }
        if (doubleOf(moved) > 0.001D) {
            CUMULATIVE.put("ever_moved", Boolean.TRUE);
        }

        // CN: 真实位移要按**位置差**算，不能只看 motion ——
        //     飞行走的是 super.moveEntity(stepX, stepY, stepZ)，完全不写 motionX/motionZ，
        //     所以飞行时 motion 恒为 0（F-001 第一版就因为这个误判成"悬停卡死"）。
        //     这里用相邻两帧的位置差，累计总路程和水平峰值。
        // EN: Real displacement must come from position deltas: flight uses super.moveEntity() and
        //     never touches motionX/Z, so motion reads 0 while flying (this is what made the first
        //     F-001 wrongly report a frozen mob).
        // CN: 必须先确认这一帧怪物还在！subject 丢失（被清掉/换卡）时 mob.* 全是 null，
        //     此时坐标会被当成 0，位置差算出来就是几百上千格（D-001 第一版就量到 521 格/tick）。
        //     怪物不在就重置基准点，跳过这一帧。
        // EN: Only accumulate while the mob actually exists — with mob.* null the coordinates read
        //     as 0 and the delta becomes hundreds of blocks (the first D-001 measured 521/tick).
        boolean mobPresent = Boolean.TRUE.equals(get(snapshot, "mob.found"));
        if (!mobPresent) {
            hasPrevPos = false;
            return;
        }
        double px = doubleOf(get(snapshot, "mob.x"));
        double py = doubleOf(get(snapshot, "mob.y"));
        double pz = doubleOf(get(snapshot, "mob.z"));
        if (hasPrevPos) {
            double ddx = px - prevX;
            double ddy = py - prevY;
            double ddz = pz - prevZ;
            double stepH = Math.sqrt(ddx * ddx + ddz * ddz);
            double stepAll = Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
            if (stepAll > 1.0E-4D) {
                CUMULATIVE.put("ever_moved", Boolean.TRUE);
                CUMULATIVE.put("total_distance",
                    Double.valueOf(r3(doubleOf(CUMULATIVE.get("total_distance")) + stepAll)));
            }
            if (stepH > doubleOf(CUMULATIVE.get("max_step_h"))) {
                CUMULATIVE.put("max_step_h", Double.valueOf(r3(stepH)));
            }
            if (Math.abs(ddy) > doubleOf(CUMULATIVE.get("max_step_y"))) {
                CUMULATIVE.put("max_step_y", Double.valueOf(r3(Math.abs(ddy))));
            }
        }
        prevX = px;
        prevY = py;
        prevZ = pz;
        hasPrevPos = true;

        // ---- 玩家掉血（证明伤害真的结算了）----
        // CN: 用**服务端**那份玩家的血量 —— 服务端才是伤害结算的权威，
        //     客户端血量靠 S06PacketUpdateHealth 同步，会比服务端晚一 tick，
        //     而 runner 每 tick 都补血，客户端那份很容易被补血覆盖掉。
        // EN: Read the SERVER player — damage is settled there; the client copy lags by a tick and
        //     the per-tick refill can mask it.
        Object hp = get(snapshot, "server_player.health");
        Object hpMax = get(snapshot, "server_player.max_health");
        double curHp = doubleOf(hp);
        double maxHp = doubleOf(hpMax);
        if (maxHp > 0.0D) {
            double lost = maxHp - curHp;
            if (lost > 0.01D) {
                CUMULATIVE.put("player_hp_lost",
                    Double.valueOf(r3(doubleOf(CUMULATIVE.get("player_hp_lost")) + lost)));
                CUMULATIVE.put("ever_damaged_player", Boolean.TRUE);
                CUMULATIVE.put("hit_events",
                    Integer.valueOf(intOf(CUMULATIVE.get("hit_events")) + 1));
            }
        }

        // ---- 前冲（dash_front）----
        Object curAction = get(snapshot, "mob.current_action");
        if ("dash_front".equals(curAction)) {
            CUMULATIVE.put("ever_dash", Boolean.TRUE);
            CUMULATIVE.put("dash_ticks", Integer.valueOf(intOf(CUMULATIVE.get("dash_ticks")) + 1));
        }

        // ---- 弹幕速度峰值（拉伸尾长取决于它）----
        Object speeds = get(snapshot, "projectiles.blast_speeds");
        if (speeds instanceof java.util.List) {
            for (Object o : (java.util.List<?>) speeds) {
                double sp = doubleOf(o);
                if (sp > doubleOf(CUMULATIVE.get("max_blast_speed"))) {
                    CUMULATIVE.put("max_blast_speed", Double.valueOf(r3(sp)));
                }
            }
        }
        // ---- 拉伸尾长峰值 ----
        Object tails = get(snapshot, "projectiles.blast_tail_lengths");
        if (tails instanceof java.util.List) {
            for (Object o : (java.util.List<?>) tails) {
                double tl = doubleOf(o);
                if (tl > doubleOf(CUMULATIVE.get("max_tail_length"))) {
                    CUMULATIVE.put("max_tail_length", Double.valueOf(r3(tl)));
                }
            }
        }
    }

    public static Map<String, Object> cumulative() {
        return new LinkedHashMap<String, Object>(CUMULATIVE);
    }

    private static int intOf(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    private static double doubleOf(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : 0.0D;
    }

    /** 按实体 id 去重计数（客户端/服务端是同一只实体的两份副本）。 */
    private static int countDistinct(List<net.minecraft.world.World> worlds, Class<?> type) {
        java.util.Set<Integer> ids = new java.util.HashSet<Integer>();
        for (net.minecraft.world.World w : worlds) {
            for (Object o : w.loadedEntityList) {
                if (type.isInstance(o)) {
                    ids.add(Integer.valueOf(((Entity) o).getEntityId()));
                }
            }
        }
        return ids.size();
    }

    private static double r3(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return 0.0D;
        }
        return Math.round(v * 1000.0D) / 1000.0D;
    }

    /**
     * 采集快照。
     *
     * @param mob  目标怪物，可为 null（没生成时）
     * @param mobs 场景内所有本 mod 怪物
     */
    public static Map<String, Object> collect(Minecraft mc, DbeMobEntity mob, List<DbeMobEntity> mobs,
                                              EntityPlayer serverPlayer) {
        Map<String, Object> root = new LinkedHashMap<String, Object>();

        // ---------------- world ----------------
        Map<String, Object> world = new LinkedHashMap<String, Object>();
        world.put("game_time", mc.theWorld == null ? 0L : mc.theWorld.getWorldTime());
        world.put("loaded", mc.theWorld != null);
        root.put("world", world);

        // ---------------- player ----------------
        Map<String, Object> player = new LinkedHashMap<String, Object>();
        if (mc.thePlayer != null) {
            player.put("found", Boolean.TRUE);
            player.put("x", r3(mc.thePlayer.posX));
            player.put("y", r3(mc.thePlayer.posY));
            player.put("z", r3(mc.thePlayer.posZ));
            player.put("yaw", r3(mc.thePlayer.rotationYaw));
            player.put("pitch", r3(mc.thePlayer.rotationPitch));
            player.put("on_ground", mc.thePlayer.onGround);
            player.put("health", r3(mc.thePlayer.getHealth()));
            player.put("max_health", r3(mc.thePlayer.getMaxHealth()));
            player.put("creative", mc.thePlayer.capabilities.isCreativeMode);
        } else {
            player.put("found", Boolean.FALSE);
        }
        root.put("player", player);

        // ---------------- server_player（服务端那份，伤害结算的权威） ----------------
        Map<String, Object> sp = new LinkedHashMap<String, Object>();
        if (serverPlayer != null) {
            sp.put("found", Boolean.TRUE);
            sp.put("health", r3(serverPlayer.getHealth()));
            sp.put("max_health", r3(serverPlayer.getMaxHealth()));
            sp.put("creative", serverPlayer.capabilities.isCreativeMode);
            sp.put("on_ground", serverPlayer.onGround);
        } else {
            sp.put("found", Boolean.FALSE);
        }
        root.put("server_player", sp);

        // ---------------- mob ----------------
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        if (mob == null) {
            m.put("found", Boolean.FALSE);
            root.put("mob", m);
        } else {
            m.put("found", Boolean.TRUE);
            m.put("id", mob.getEntityId());
            m.put("class", mob.getClass().getSimpleName());
            m.put("registry", mob.getProfile().registryName);
            m.put("x", r3(mob.posX));
            m.put("y", r3(mob.posY));
            m.put("z", r3(mob.posZ));
            m.put("on_ground", mob.onGround);
            m.put("dead", mob.isDead);
            m.put("health", r3(mob.getHealth()));
            m.put("max_health", r3(mob.getMaxHealth()));
            m.put("anger", mob.angerLevel);
            m.put("width", r3(mob.width));
            m.put("height", r3(mob.height));

            // 速度：水平/竖直分开，断言"不动"时看 speed_h
            double speedH = Math.sqrt(mob.motionX * mob.motionX + mob.motionZ * mob.motionZ);
            m.put("motion_x", r3(mob.motionX));
            m.put("motion_y", r3(mob.motionY));
            m.put("motion_z", r3(mob.motionZ));
            m.put("speed_h", r3(speedH));
            m.put("moved", r3(Math.sqrt(mob.motionX * mob.motionX + mob.motionY * mob.motionY
                + mob.motionZ * mob.motionZ)));

            // AI 状态机
            NpcBrain brain = mob.brain();
            m.put("state", brain.state().name());
            m.put("ai_move_speed", r3(mob.getAIMoveSpeed()));
            m.put("attr_move_speed", r3(mob.getEntityAttribute(SharedMonsterAttributes.movementSpeed)
                .getAttributeValue()));
            m.put("attack_damage", r3(mob.getEntityAttribute(SharedMonsterAttributes.attackDamage)
                .getAttributeValue()));

            // 飞行
            m.put("can_use_flight", mob.canUseFlight());
            m.put("flight_ready", mob.flightReady());

            // 施法/动作
            m.put("casting", mob.isCasting());
            m.put("casting_skill", mob.getCastingSkill());
            m.put("action_locked", mob.isActionLocked());
            m.put("action_ticks", mob.actionTicks());
            m.put("current_action", mob.getCurrentAction() == null ? "" : mob.getCurrentAction());
            m.put("charge_visual", mob.isChargeVisualActive());
            m.put("skill_suppressed", mob.isSkillSuppressed());

            // 目标
            EntityLivingBase target = mob.getAttackTarget();
            m.put("has_target", target != null);
            if (target != null) {
                m.put("target_id", target.getEntityId());
                m.put("target_alive", target.isEntityAlive());
                m.put("target_dist", r3(mob.getDistanceToEntity(target)));
                m.put("target_visible", mob.canEntityBeSeen(target));
                m.put("target_dx", r3(target.posX - mob.posX));
                m.put("target_dy", r3(target.posY - mob.posY));
                m.put("target_dz", r3(target.posZ - mob.posZ));
            }

            // 技能执行器
            SkillExecutor ex = mob.skillExecutor();
            Map<String, Object> sk = new LinkedHashMap<String, Object>();
            sk.put("busy", ex.isBusy());
            sk.put("wave_active", ex.isWaveActive());
            sk.put("current_cast", ex.currentCast() == null ? "" : ex.currentCast().name);
            sk.put("power_up_ticks", ex.powerUpTicks());
            sk.put("damage_multiplier", r3(ex.damageMultiplier()));
            m.put("skill", sk);

            root.put("mob", m);
        }

        // ---------------- mobs（场景内全部） ----------------
        Map<String, Object> all = new LinkedHashMap<String, Object>();
        all.put("count", mobs == null ? 0 : mobs.size());
        List<Object> states = new ArrayList<Object>();
        if (mobs != null) {
            for (DbeMobEntity e : mobs) {
                states.add(e.brain().state().name());
            }
        }
        all.put("states", states);
        root.put("mobs", all);

        // ---------------- projectiles ----------------
        // CN: 弹幕也扫服务端世界（服务端才是权威，客户端只是显示副本）。
        // EN: Scan the server world too — the server is authoritative.
        Map<String, Object> proj = new LinkedHashMap<String, Object>();
        int blasts = 0;
        int waves = 0;
        List<Object> blastSpeeds = new ArrayList<Object>();
        java.util.List<net.minecraft.world.World> worlds = new ArrayList<net.minecraft.world.World>();
        if (mc.theWorld != null) {
            worlds.add(mc.theWorld);
        }
        net.minecraft.server.MinecraftServer server = net.minecraft.server.MinecraftServer.getServer();
        if (server != null && server.worldServers != null) {
            for (net.minecraft.world.WorldServer w : server.worldServers) {
                if (w != null && mc.theWorld != null && w.provider != null && mc.theWorld.provider != null
                        && w.provider.dimensionId == mc.theWorld.provider.dimensionId) {
                    worlds.add(w);
                }
            }
        }
        for (net.minecraft.world.World w : worlds) {
            for (Object o : w.loadedEntityList) {
                if (o instanceof DbeKiBlast) {
                    blasts++;
                    DbeKiBlast b = (DbeKiBlast) o;
                    blastSpeeds.add(r3(Math.sqrt(b.motionX * b.motionX + b.motionY * b.motionY
                        + b.motionZ * b.motionZ)));
                } else if (o instanceof DbeKiWave) {
                    waves++;
                }
            }
        }
        // 两边都扫会重复计数，按实体去重
        proj.put("blast_count", Integer.valueOf(countDistinct(worlds, DbeKiBlast.class)));
        proj.put("wave_count", Integer.valueOf(countDistinct(worlds, DbeKiWave.class)));
        proj.put("blast_speeds", blastSpeeds);
        // 拉伸尾长（= 速度 × STRETCH_PER_SPEED），用来断言"高速必须拉成光带"
        java.util.List<Object> tailLengths = new ArrayList<Object>();
        for (Object speedObj : blastSpeeds) {
            tailLengths.add(Double.valueOf(r3(
                com.dragonblockentities.client.DbeKiBlastRenderer.tailLengthFor(
                    doubleOf(speedObj)))));
        }
        proj.put("blast_tail_lengths", tailLengths);
        root.put("projectiles", proj);

        // ---------------- test（测试自身的状态） ----------------
        Map<String, Object> test = new LinkedHashMap<String, Object>();
        test.put("mob_count", mobs == null ? 0 : mobs.size());
        root.put("test", test);

        // ---------------- cumulative（卡片全程累计） ----------------
        root.put("cumulative", cumulative());

        return root;
    }

    /**
     * CN: 按点路径取值（支持 Map 嵌套与列表下标）。
     * EN: Read a value by dotted path (nested maps + list indices).
     */
    public static Object get(Map<String, Object> root, String path) {
        if (root == null || path == null || path.isEmpty()) {
            return null;
        }
        Object cur = root;
        for (String seg : path.split("\\.")) {
            if (cur == null) {
                return null;
            }
            if (cur instanceof Map) {
                cur = ((Map<?, ?>) cur).get(seg);
            } else if (cur instanceof List) {
                try {
                    int idx = Integer.parseInt(seg);
                    List<?> list = (List<?>) cur;
                    cur = idx >= 0 && idx < list.size() ? list.get(idx) : null;
                } catch (NumberFormatException e) {
                    return null;
                }
            } else {
                return null;
            }
        }
        return cur;
    }

    /** 点路径是否"存在"（用于 exists / missing 断言）。 */
    public static boolean exists(Map<String, Object> root, String path) {
        if (root == null || path == null || path.isEmpty()) {
            return false;
        }
        Object cur = root;
        for (String seg : path.split("\\.")) {
            if (cur == null) {
                return false;
            }
            if (cur instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) cur;
                if (!map.containsKey(seg)) {
                    return false;
                }
                cur = map.get(seg);
            } else if (cur instanceof List) {
                try {
                    int idx = Integer.parseInt(seg);
                    List<?> list = (List<?>) cur;
                    if (idx < 0 || idx >= list.size()) {
                        return false;
                    }
                    cur = list.get(idx);
                } catch (NumberFormatException e) {
                    return false;
                }
            } else {
                return false;
            }
        }
        return true;
    }
}
