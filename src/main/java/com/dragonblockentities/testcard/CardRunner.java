package com.dragonblockentities.testcard;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.DbeEntities;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;

/**
 * CN: 卡片测试运行器 —— 在真实客户端里按顺序执行卡片、采快照、判断言、截图、写报告。
 * EN: Card test runner — executes cards in the real client, snapshots, asserts, screenshots, reports.
 *
 * <p>整体思路照搬 GunDam-Extra-NeoForge 的 {@code CardRunner}：
 * 断言写进 YAML、跑在真客户端（能读客户端状态/截图/改世界）、产物留证。
 * 区别是这里的 Minecraft 是 1.7.10：没有 NeoForge 的事件与 brigadier 命令，
 * 客户端命令走 {@link ClientCommandHelper}，服务端命令走 {@code MinecraftServer} 的控制台。</p>
 *
 * <p>自动模式：环境变量 {@code DBE_CARDS=all}（或 {@code S-001,M-001}）时，
 * 启动后自建超平坦世界、跑完全部选中卡片、写完报告再退出客户端。</p>
 */
public final class CardRunner {

    /** 卡片实体的 NBT 标记，cleanup 按它回收。 */
    public static final String TEST_TAG = "dragonblockentities.card";

    private static final SimpleDateFormat STAMP = new SimpleDateFormat("yyyyMMdd-HHmmss");

    private static boolean installed = false;
    private static boolean autoPending = false;
    private static boolean active = false;
    private static boolean summaryWritten = false;
    private static int phase = 0;
    private static int timer = 0;

    private static List<Card> queue = new ArrayList<Card>();
    private static int queueIndex = 0;
    private static int stepIndex = 0;
    private static int waitTicks = 0;
    private static String stage = "actions";

    private static Card current = null;
    private static Map<String, Object> facts = Facts.empty();
    private static final Map<String, Map<String, Object>> snapshots =
        new LinkedHashMap<String, Map<String, Object>>();
    private static final List<Card.Verdict> verdicts = new ArrayList<Card.Verdict>();
    private static final List<Map<String, Object>> stepRecords = new ArrayList<Map<String, Object>>();
    private static final List<String> screenshots = new ArrayList<String>();
    private static final List<String> notes = new ArrayList<String>();
    private static final List<Map<String, Object>> cardResults = new ArrayList<Map<String, Object>>();
    private static String failedAt = null;
    private static String failure = null;
    private static String runStamp = null;

    /** 当前卡盯的主怪物（第一只非沙盒怪物）。 */
    private static DbeMobEntity subject = null;

    private CardRunner() {
    }

    // ------------------------------------------------------------------ install / bootstrap

    /** 在客户端代理里调用一次。 */
    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        CardRunner runner = new CardRunner();
        FMLCommonHandler.instance().bus().register(runner);
        System.out.println("[dbe-card] runner installed");
    }

    /**
     * 环境变量 DBE_CARDS 存在时进入自动模式。
     * 需要在客户端已经能拿到 mcDataDir 之后调用（ClientProxy.preInit 即可）。
     */
    public static void bootstrapAuto(Minecraft mc) {
        String spec = System.getenv("DBE_CARDS");
        if (spec == null || spec.trim().isEmpty()) {
            return;
        }
        CardLibrary.release(mc.mcDataDir, true);
        CardLibrary.reload(mc.mcDataDir);
        List<Card> selection = new ArrayList<Card>();
        if (spec.trim().equalsIgnoreCase("all")) {
            selection.addAll(CardLibrary.all());
        } else {
            for (String id : spec.split(",")) {
                Card found = CardLibrary.byId(id.trim());
                if (found == null) {
                    System.out.println("[dbe-card] DBE_CARDS 里找不到卡片 '" + id.trim() + "'");
                } else {
                    selection.add(found);
                }
            }
        }
        if (selection.isEmpty()) {
            System.out.println("[dbe-card] DBE_CARDS=" + spec + " 没有匹配到任何卡片，不跑");
            return;
        }
        queue = selection;
        autoPending = true;
        runStamp = STAMP.format(new Date());
        System.out.println("[dbe-card] 自动模式待命：" + selection.size() + " 张卡 " + idsOf(selection));
    }

    private static String idsOf(List<Card> cards) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < cards.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(cards.get(i).id);
        }
        return sb.append(']').toString();
    }

    // ------------------------------------------------------------------ tick

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        // 1.7.10 没有客户端聊天事件，轮询聊天历史拦 /dbecard 命令
        pollChatCommands(mc);
        if (!autoPending && !active) {
            return;
        }
        try {
            // DBC/JRMCore 的教程界面会反复弹出，测试期间一律关掉
            if (mc.theWorld != null && mc.currentScreen != null) {
                mc.displayGuiScreen(null);
            }
            tick(mc);
        } catch (Throwable t) {
            System.out.println("[dbe-card] FAILED: " + t);
            t.printStackTrace();
            fail("runner exception: " + t);
            finishCard(mc);
        }
    }

    /** 轮询聊天输入历史，拦截 /dbecard 命令。 */
    private static int lastSeenChatSize = 0;

    @SuppressWarnings("unchecked")
    private static void pollChatCommands(Minecraft mc) {
        if (mc.ingameGUI == null || mc.ingameGUI.getChatGUI() == null) {
            return;
        }
        List<String> sent;
        try {
            sent = mc.ingameGUI.getChatGUI().getSentMessages();
        } catch (Throwable t) {
            return;
        }
        if (sent == null) {
            return;
        }
        // 世界切换会清空历史，size 变小就重置游标
        if (sent.size() < lastSeenChatSize) {
            lastSeenChatSize = 0;
        }
        for (int i = lastSeenChatSize; i < sent.size(); i++) {
            String msg = sent.get(i);
            if (msg != null && msg.trim().toLowerCase(java.util.Locale.ROOT)
                    .startsWith(ClientCommandHelper.PREFIX)) {
                ClientCommandHelper.intercept(mc, msg);
            }
        }
        lastSeenChatSize = sent.size();
    }

    private void tick(Minecraft mc) {
        // 自动模式：先等客户端准备好，再自建世界
        if (autoPending) {
            if (mc.theWorld != null) {
                autoPending = false;
                startCards(queue);
                return;
            }
            if (phase == 0) {
                if (mc.currentScreen != null) {
                    // CN: 自动模式必须从**干净世界**开始。旧存档里玩家可能死过、
                    //     区块和实体状态都是脏的，会让 spawn 落到奇怪的位置（实测 y=75）
                    //     甚至怪物 spawn 后立刻消失。直接删掉重建。
                    // EN: Auto mode must start from a CLEAN world — a stale save can carry a dead
                    //     player / dirty chunks, which put spawns at odd heights (measured y=75)
                    //     and made spawned mobs vanish immediately.
                    deleteWorldSave(mc, "dbe_cards");
                    System.out.println("[dbe-card] 自建超平坦世界");
                    mc.launchIntegratedServer("dbe_cards", "dbe_cards",
                        new WorldSettings(0L, WorldSettings.GameType.CREATIVE, false, false, WorldType.FLAT));
                    phase = 1;                }
                return;
            }
            return;
        }
        if (!active) {
            return;
        }
        // 等世界和玩家就绪
        if (mc.theWorld == null || mc.thePlayer == null) {
            return;
        }
        // 每 tick 累计一次全程事实（蓄力/发射是瞬时的，probe 会漏）
        if (active && mc.theWorld != null) {
            try {
                // CN: 先采快照（此时玩家可能刚挨打、血是低的），再补血。
                //     反过来就永远量不到掉血，近战/气功的伤害结算也就无法验证。
                // EN: Snapshot first (the player may have just been hit), then refill.
                //     The other order hides all damage and makes hit verification impossible.
                refreshFacts(mc);
                Facts.accumulate(facts);
                if (mc.thePlayer != null && mc.thePlayer.getHealth() < mc.thePlayer.getMaxHealth()) {
                    mc.thePlayer.setHealth(mc.thePlayer.getMaxHealth());
                }
                EntityPlayer sp = serverPlayer(mc);
                if (sp != null && sp.getHealth() < sp.getMaxHealth()) {
                    sp.setHealth(sp.getMaxHealth());
                }
            } catch (Throwable ignored) {
            }
        }
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }
        if (timer > 0) {
            timer--;
            return;
        }
        advance(mc);
    }

    // ------------------------------------------------------------------ card lifecycle

    public static void startCards(List<Card> cards) {
        if (cards.isEmpty()) {
            return;
        }
        queue = new ArrayList<Card>(cards);
        queueIndex = 0;
        cardResults.clear();
        summaryWritten = false;
        if (runStamp == null) {
            runStamp = STAMP.format(new Date());
        }
        startCard();
    }

    private static void startCard() {
        current = queue.get(queueIndex);
        stepIndex = 0;
        stage = "setup";
        verdicts.clear();
        stepRecords.clear();
        screenshots.clear();
        notes.clear();
        snapshots.clear();
        failedAt = null;
        failure = null;
        subject = null;
        facts = Facts.empty();
        Facts.resetCumulative();
        active = true;
        System.out.println("[dbe-card] ===== 开始 " + current.id + " : " + current.name + " =====");
    }

    private static void finishCard(Minecraft mc) {
        // cleanup 阶段失败也要跑（参考项目的坑：测试实体残留会污染后续卡片）
        if (!"cleanup".equals(stage)) {
            stage = "cleanup";
            stepIndex = 0;
            waitTicks = 0;
            return;
        }
        writeCardReport(mc);
        cleanupTestEntities(mc);
        queueIndex++;
        if (queueIndex >= queue.size()) {
            finishAll(mc);
        } else {
            startCard();
        }
    }

    private static void fail(String why) {
        if (failedAt == null) {
            failedAt = stage + "#" + stepIndex;
            failure = why;
        }
        System.out.println("[dbe-card] FAIL " + (current == null ? "?" : current.id) + " @ " + stage + "#" + stepIndex + " : " + why);
    }

    private static void advance(Minecraft mc) {
        if (current == null) {
            active = false;
            return;
        }
        if ("setup".equals(stage)) {
            // setup：把怪物和玩家摆到标准位置 + 执行 setup 命令
            prepareScene(mc);
            for (String cmd : current.setupCommands) {
                runServerCommand(mc, cmd);
            }
            stage = "actions";
            stepIndex = 0;
            waitTicks = 20;
            return;
        }

        List<Card.Step> steps;
        if ("actions".equals(stage)) {
            steps = current.actions;
        } else if ("assert".equals(stage)) {
            steps = current.asserts;
        } else {
            steps = current.cleanup;
        }

        if (stepIndex >= steps.size()) {
            if ("actions".equals(stage)) {
                stage = "assert";
                stepIndex = 0;
                return;
            }
            if ("assert".equals(stage)) {
                stage = "cleanup";
                stepIndex = 0;
                return;
            }
            finishCard(mc);
            return;
        }

        Card.Step step = steps.get(stepIndex);
        int delay;
        try {
            delay = execute(mc, step);
        } catch (Throwable t) {
            System.out.println("[dbe-card] 步骤异常 " + step + " : " + t);
            t.printStackTrace();
            fail("step " + step.type + " threw " + t);
            delay = 0;
        }
        Map<String, Object> rec = new LinkedHashMap<String, Object>();
        rec.put("stage", stage);
        rec.put("index", Integer.valueOf(stepIndex));
        rec.put("type", step.type);
        rec.put("args", step.args);
        stepRecords.add(rec);
        stepIndex++;
        if (delay > 0) {
            waitTicks = delay;
        }
        // 断言失败：立刻跳到 cleanup
        if (failedAt != null && !"cleanup".equals(stage)) {
            stage = "cleanup";
            stepIndex = 0;
        }
    }

    /** 把场景摆成标准形态：玩家站定、怪物生成在正前方指定距离。 */
    private static void prepareScene(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        // CN: 关键 —— 怪物伤害 200、玩家默认 20 血，A-001 这类卡一开打玩家就死，
        //     重生后位置完全变（实测从 513,4,13 跳到 75,81,137，那是 DBC 结构区），
        //     后续卡片的 spawn 落点就全错了。
        //     所以每张卡开头都把玩家血量上限拉到 20000（改属性 baseValue），
        //     配合每 tick 补满，既能被打（可验证伤害）又绝不会死。
        // EN: 200 damage vs 20 HP kills the player in the first card, and respawn lands in a DBC
        //     structure (measured 513,4,13 -> 75,81,137), breaking every later spawn.
        raisePlayerMaxHealth(mc);
        double px = Math.floor(p.posX) + 0.5D;
        double pz = Math.floor(p.posZ) + 0.5D;
        int top = mc.theWorld.getTopSolidOrLiquidBlock((int) px, (int) pz);
        p.setPositionAndUpdate(px, top + 1, pz);
        p.rotationYaw = 0.0F;
        p.rotationPitch = 0.0F;
        p.motionX = p.motionY = p.motionZ = 0.0D;
        // CN: 必须用**生存模式**，而且要改**服务端**那份玩家！
        //     tickAuraEngine 里的 isProtectedPlayer() 会主动清掉创造/无敌玩家的目标
        //     （mod 的设计：创造玩家不锁定不攻击）。第一版只改了客户端 capabilities，
        //     服务端那份仍是超平坦默认的创造模式 → 怪物一锁定就被清，
        //     表现为 CHASE → DISENGAGE、has_target=false（这是根因7，真实 AI 症状）。
        // EN: Must be SURVIVAL on the SERVER player. isProtectedPlayer() drops creative players
        //     as targets; the first version only flipped the client copy, so the server still
        //     saw creative and cleared the target every 40 ticks.
        setSurvivalBothSides(mc);
        // CN: 世界难度必须是 NORMAL 及以上！EntityPlayer.attackEntityFrom() 里
        //     `if (difficultySetting == PEACEFUL) amount = 0.0F; if (amount == 0) return false;`
        //     —— 和平难度下所有伤害都被吞掉，attackEntityFrom 恒返回 false。
        //     超平坦世界默认就是 PEACEFUL，所以第一版 H-001/D-001 一直量不到玩家掉血
        //     （诊断确认 hit=false 但 invuln/creative/disableDamage 全是 false）。
        // EN: Difficulty must be NORMAL+: EntityPlayer.attackEntityFrom() zeroes the amount on
        //     PEACEFUL and returns false, so no damage ever lands. The flat world defaults to
        //     PEACEFUL — that is why H-001/D-001 saw hit=false with every other guard false.
        setDifficultyBothSides(mc, net.minecraft.world.EnumDifficulty.NORMAL);
        cleanupTestEntities(mc);
    }

    /** 把客户端+服务端玩家的血量上限拉高，防止被怪物打死导致重生换位置。 */
    private static void raisePlayerMaxHealth(Minecraft mc) {
        float hp = 20000.0F;
        for (EntityPlayer pl : new EntityPlayer[] { mc.thePlayer, serverPlayer(mc) }) {
            if (pl == null) {
                continue;
            }
            try {
                net.minecraft.entity.ai.attributes.IAttributeInstance inst =
                    pl.getEntityAttribute(net.minecraft.entity.SharedMonsterAttributes.maxHealth);
                if (inst != null) {
                    inst.setBaseValue(hp);
                }
            } catch (Throwable ignored) {
            }
            try {
                pl.setHealth(hp);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 递归删除一个存档目录（只用于自动模式的 dbe_cards 测试世界）。 */
    private static void deleteWorldSave(Minecraft mc, String name) {
        try {
            File dir = new File(new File(mc.mcDataDir, "saves"), name);
            if (dir.exists()) {
                deleteRecursively(dir);
                System.out.println("[dbe-card] 已删除旧测试世界 " + dir.getAbsolutePath());
            }
        } catch (Throwable t) {
            System.out.println("[dbe-card] 删除旧世界失败: " + t);
        }
    }

    private static void deleteRecursively(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                deleteRecursively(k);
            }
        }
        f.delete();
    }

    /** 客户端 + 服务端两份世界都设难度。1.7.10 只有 World.difficultySetting 这个 public 字段。 */
    private static void setDifficultyBothSides(Minecraft mc, net.minecraft.world.EnumDifficulty d) {
        if (mc.theWorld != null) {
            mc.theWorld.difficultySetting = d;
        }
        net.minecraft.world.WorldServer sw = serverWorldFor(mc);
        if (sw != null) {
            sw.difficultySetting = d;
        }
    }

    /** 客户端 + 服务端两份玩家都切成生存模式并补满血。 */
    private static void setSurvivalBothSides(Minecraft mc) {
        if (mc.thePlayer != null) {
            mc.thePlayer.capabilities.isCreativeMode = false;
            mc.thePlayer.capabilities.disableDamage = false;
            mc.thePlayer.setHealth(mc.thePlayer.getMaxHealth());
        }
        EntityPlayer sp = serverPlayer(mc);
        if (sp != null) {
            sp.capabilities.isCreativeMode = false;
            sp.capabilities.disableDamage = false;
            sp.setHealth(sp.getMaxHealth());
        }
    }

    // ------------------------------------------------------------------ step execution

    /** 执行一个步骤，返回需要等待的 tick 数。 */
    private static int execute(Minecraft mc, Card.Step step) {
        String type = step.type;
        if ("wait".equals(type)) {
            if (step.args.containsKey("ticks")) {
                return step.i("ticks", 1);
            }
            // 注意：ms 换算成 tick，20 tick = 1 秒（参考项目的坑：ms 不是 tick）
            int ms = step.i("ms", 50);
            return Math.max(1, (ms + 49) / 50);
        }
        if ("note".equals(type)) {
            String text = step.str("text", "");
            notes.add(text);
            System.out.println("[dbe-card] note: " + text);
            return 0;
        }
        if ("command".equals(type)) {
            String cmd = step.str("cmd", "");
            String side = step.str("side", "server");
            if ("client".equalsIgnoreCase(side)) {
                ClientCommandHelper.run(mc, cmd);
            } else {
                runServerCommand(mc, cmd);
            }
            return 1;
        }
        if ("spawn".equals(type)) {
            return runSpawn(mc, step);
        }
        if ("teleport".equals(type)) {
            return runTeleport(mc, step);
        }
        if ("look".equals(type)) {
            EntityPlayer p = mc.thePlayer;
            if (step.args.containsKey("yaw")) {
                p.rotationYaw = (float) step.d("yaw", p.rotationYaw);
            }
            if (step.args.containsKey("pitch")) {
                p.rotationPitch = (float) step.d("pitch", p.rotationPitch);
            }
            if (step.args.containsKey("dyaw")) {
                p.rotationYaw += (float) step.d("dyaw", 0.0D);
            }
            if (step.args.containsKey("dpitch")) {
                p.rotationPitch += (float) step.d("dpitch", 0.0D);
            }
            return Math.max(1, step.i("settle", 2));
        }
        if ("settarget".equals(type)) {
            // CN: 把怪物的攻击目标设成服务端玩家（ai:false 生成的怪没有目标，
            //     没有目标 cast() 的 badTarget 检查会直接取消施法）。
            // EN: Point the mob at the server-side player (needed after ai:false, otherwise
            //     cast()'s badTarget check cancels the cast).
            DbeMobEntity m = findServerSide(mc, subject);
            EntityPlayer sp = serverPlayer(mc);
            if (m == null || sp == null) {
                fail("settarget 找不到怪物或服务端玩家");
                return 0;
            }
            m.setAttackTarget(sp);
            m.angerLevel = step.i("anger", 800);
            System.out.println("[dbe-card] settarget -> " + sp.getCommandSenderName()
                + " anger=" + m.angerLevel);
            return 1;
        }
        if ("anger".equals(type)) {
            DbeMobEntity m = subject;
            if (m != null) {
                m.angerLevel = step.i("value", 800);
                System.out.println("[dbe-card] anger -> " + m.angerLevel);
            }
            return 1;
        }
        if ("face".equals(type)) {
            DbeMobEntity m = subject;
            if (m != null) {
                m.rotationYaw = (float) step.d("yaw", m.rotationYaw);
                m.renderYawOffset = m.rotationYaw;
            }
            return 1;
        }
        if ("freeze".equals(type)) {
            // CN: 冻结/解冻怪物 AI（不追击、不出拳、不抽技能），但施法照常。
            //     用于「强制放某个技能并看清效果」—— AI 正常跑会追过来打断施法。
            // EN: Freeze/unfreeze the AI (no chase / melee / skill draws) while casting still works.
            DbeMobEntity m = findServerSide(mc, subject);
            if (m == null) {
                fail("freeze 没有目标怪物");
                return 0;
            }
            boolean on = step.bool("on", true);
            m.setAiFrozenForTest(on);
            System.out.println("[dbe-card] freeze " + (on ? "ON" : "OFF"));
            return 1;
        }
        if ("screenshot".equals(type)) {
            String name = step.str("name", "card");
            String path = shoot(mc, name);
            screenshots.add(path);
            System.out.println("[dbe-card] screenshot -> " + path);
            return 2;
        }
        if ("castskill".equals(type)) {
            // CN: 强制怪物放指定技能 —— AI 是按权重随机抽的，不指定的话同一张卡每次抽到的
            //     技能都不一样（K-001 第一版抽到气功波，max_blast_speed 就永远是 0）。
            //     技能 id 见 SkillRegistry：1 连发 2 龟波 3 大弹 4 气元斩 5 光束 6 旋波 9 元气弹。
            // EN: Force a specific skill — the AI picks by weighted random, so an unspecified card
            //     fires a different skill each run.
            DbeMobEntity m = findServerSide(mc, subject);
            if (m == null) {
                fail("castskill 没有目标怪物");
                return 0;
            }
            int id = step.i("skill", 3);
            com.dragonblockentities.skill.Skill sk =
                com.dragonblockentities.skill.SkillRegistry.byId(id);
            if (sk == null) {
                fail("castskill 找不到技能 id=" + id);
                return 0;
            }
            m.skillExecutor().cast(sk);
            System.out.println("[dbe-card] castskill " + id + " (" + sk.name + ")");
            return 1;
        }
        if ("probe".equals(type)) {
            refreshFacts(mc);
            String as = step.str("as", "");
            if (!as.isEmpty()) {
                snapshots.put(as, new LinkedHashMap<String, Object>(facts));
                System.out.println("[dbe-card] probe as=" + as + " state="
                    + Facts.get(facts, "mob.state") + " speed_h=" + Facts.get(facts, "mob.speed_h")
                    + " ai_move_speed=" + Facts.get(facts, "mob.ai_move_speed"));
            }
            return 0;
        }
        if ("assert".equals(type)) {
            return runAssert(mc, step);
        }
        if ("cleanup".equals(type)) {
            cleanupTestEntities(mc);
            return 1;
        }
        if ("stop".equals(type)) {
            abort();
            return 0;
        }
        System.out.println("[dbe-card] 未知步骤类型: " + type);
        return 0;
    }

    private static int runSpawn(Minecraft mc, Card.Step step) {
        String name = step.str("entity", "");
        double dist = step.d("dist", 4.0D);
        double dy = step.d("dy", 0.0D);
        boolean ai = step.bool("ai", true);

        DbeEntities.Entry entry = null;
        for (DbeEntities.Entry e : DbeEntities.entries()) {
            if (e.profile.registryName.equals(name)) {
                entry = e;
                break;
            }
        }
        if (entry == null) {
            fail("spawn 找不到实体 '" + name + "'");
            return 0;
        }
        EntityPlayer p = mc.thePlayer;
        // 视线方向（yaw=0 时朝 -Z）
        double dx = -Math.sin(Math.toRadians(p.rotationYaw)) * dist;
        double dz = Math.cos(Math.toRadians(p.rotationYaw)) * dist;
        double mx = p.posX + dx;
        double mz = p.posZ + dz;

        // CN: 必须在**服务端世界**生成！第一版在 mc.theWorld（客户端）里 spawn，
        //     得到的是纯客户端实体：服务端不存在 → brain/技能系统根本不跑、
        //     setAttackTarget 也是白设，4 张卡全量到 state=IDLE。
        // EN: Must spawn in the SERVER world. The first version spawned in the client world, so
        //     the server had no such entity and neither brain nor skills ever ran.
        net.minecraft.world.WorldServer serverWorld = serverWorldFor(mc);
        if (serverWorld == null) {
            fail("spawn 找不到服务端世界");
            return 0;
        }
        int ground = serverWorld.getTopSolidOrLiquidBlock((int) mx, (int) mz);
        double my = ground + dy;

        Entity mob;
        try {
            mob = entry.entityClass.getConstructor(net.minecraft.world.World.class)
                .newInstance(serverWorld);
        } catch (Throwable t) {
            fail("spawn 构造失败: " + t);
            return 0;
        }
        mob.setPosition(mx, my, mz);
        // 面向玩家
        mob.rotationYaw = p.rotationYaw + 180.0F;
        if (mob instanceof net.minecraft.entity.EntityLivingBase) {
            ((net.minecraft.entity.EntityLivingBase) mob).renderYawOffset = mob.rotationYaw;
        }
        serverWorld.spawnEntityInWorld(mob);
        if (mob instanceof DbeMobEntity) {
            DbeMobEntity m = (DbeMobEntity) mob;
            m.getEntityData().setBoolean(TEST_TAG, true);
            subject = m;
            if (ai) {
                // CN: 目标是服务端那份玩家实体，不是客户端的 mc.thePlayer。
                // EN: The target must be the server-side player entity.
                EntityPlayer sp = serverPlayer(mc);
                m.setAttackTarget(sp != null ? sp : p);
                m.angerLevel = 800;
            } else {
                m.setAttackTarget(null);
                m.angerLevel = 0;
            }
            // CN: 生成后立刻确认服务端真的存在这只怪。上一张卡把玩家打死后玩家会重生到别处，
            //     下一张卡 spawn 时可能拿不到玩家/世界不一致，导致怪根本没进世界（mobs.count=0）。
            // EN: Verify the mob really landed in the server world right after spawning.
            DbeMobEntity verify = findServerSide(mc, m);
            if (verify == null) {
                fail("spawn 后服务端找不到该实体（玩家可能刚重生或世界未就绪）");
                return 0;
            }
            subject = verify;
            System.out.println("[dbe-card] spawned " + name + " at " + r2(mx) + "," + r2(my) + "," + r2(mz)
                + " dist=" + dist + " ai=" + ai);
        }
        return Math.max(1, step.i("settle", 5));
    }

    private static int runTeleport(Minecraft mc, Card.Step step) {
        DbeMobEntity m = subject;
        if (m == null) {
            fail("teleport 没有目标怪物");
            return 0;
        }
        // CN: 位移必须作用在**服务端**实体上，客户端那份只是显示副本。
        // EN: Teleport must hit the server-side entity; the client copy is display only.
        DbeMobEntity serverSide = findServerSide(mc, m);
        if (serverSide != null) {
            m = serverSide;
        }
        double x = m.posX;
        double y = m.posY;
        double z = m.posZ;
        if (step.args.containsKey("x")) {
            x = step.d("x", x);
        }
        if (step.args.containsKey("y")) {
            y = step.d("y", y);
        }
        if (step.args.containsKey("z")) {
            z = step.d("z", z);
        }
        // 相对偏移
        x += step.d("dx", 0.0D);
        y += step.d("dy", 0.0D);
        z += step.d("dz", 0.0D);
        m.setPosition(x, y, z);
        m.motionX = m.motionY = m.motionZ = 0.0D;
        System.out.println("[dbe-card] teleport mob -> " + r2(x) + "," + r2(y) + "," + r2(z));
        return Math.max(1, step.i("settle", 3));
    }

    private static int runAssert(Minecraft mc, Card.Step step) {
        String path = step.str("path", "");
        if (path.isEmpty()) {
            fail("assert 缺少 path");
            return 0;
        }
        String from = step.str("from", "");
        Map<String, Object> src;
        if (from.isEmpty()) {
            refreshFacts(mc);
            src = facts;
        } else {
            src = snapshots.get(from);
            if (src == null) {
                fail("assert 引用了不存在的快照 '" + from + "'（已有 " + snapshots.keySet() + "）");
                return 0;
            }
        }
        String op = step.str("op", "eq");
        Object expected = step.args.get("value");
        Object actual = Facts.get(src, path);
        boolean ok = compare(op, actual, expected);
        String detail = ok ? "" : ("expected " + op + " " + expected + " but was " + actual);
        verdicts.add(new Card.Verdict(path, op, expected, actual, ok, detail));
        System.out.println("[dbe-card] " + (ok ? "PASS" : "FAIL") + "  " + path + " " + op + " "
            + expected + "  (actual=" + actual + ")");
        if (!ok) {
            fail("assert " + path + " " + op + " " + expected + " (actual=" + actual + ")");
        }
        return 0;
    }

    private static boolean compare(String op, Object actual, Object expected) {
        if ("exists".equals(op)) {
            return actual != null;
        }
        if ("missing".equals(op)) {
            return actual == null;
        }
        if ("truthy".equals(op)) {
            return truthy(actual);
        }
        if ("falsy".equals(op)) {
            return !truthy(actual);
        }
        if (actual == null) {
            return false;
        }
        if ("contains".equals(op)) {
            return String.valueOf(actual).contains(String.valueOf(expected));
        }
        double a = toDouble(actual);
        double e = toDouble(expected);
        if (!Double.isNaN(a) && !Double.isNaN(e)) {
            if ("eq".equals(op)) {
                return Math.abs(a - e) < 1.0E-6D;
            }
            if ("ne".equals(op)) {
                return Math.abs(a - e) >= 1.0E-6D;
            }
            if ("gt".equals(op)) {
                return a > e;
            }
            if ("gte".equals(op)) {
                return a >= e;
            }
            if ("lt".equals(op)) {
                return a < e;
            }
            if ("lte".equals(op)) {
                return a <= e;
            }
        }
        // 非数值：按字符串比
        String as = String.valueOf(actual);
        String es = String.valueOf(expected);
        if ("eq".equals(op)) {
            return as.equalsIgnoreCase(es);
        }
        if ("ne".equals(op)) {
            return !as.equalsIgnoreCase(es);
        }
        return false;
    }

    private static boolean truthy(Object o) {
        if (o == null) {
            return false;
        }
        if (o instanceof Boolean) {
            return ((Boolean) o).booleanValue();
        }
        if (o instanceof Number) {
            return ((Number) o).doubleValue() != 0.0D;
        }
        String s = String.valueOf(o);
        return !s.isEmpty() && !"false".equalsIgnoreCase(s) && !"0".equals(s);
    }

    private static double toDouble(Object o) {
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        }
        if (o instanceof Boolean) {
            return ((Boolean) o).booleanValue() ? 1.0D : 0.0D;
        }
        try {
            return Double.parseDouble(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    // ------------------------------------------------------------------ helpers

    private static void refreshFacts(Minecraft mc) {
        // CN: 事实一律从**服务端世界**取（brain/技能/目标都只在服务端有效）。
        // EN: Facts always come from the SERVER world — brain/skills/target only exist there.
        net.minecraft.world.WorldServer sw = serverWorldFor(mc);
        List<DbeMobEntity> mobs = new ArrayList<DbeMobEntity>();
        if (sw != null) {
            for (Object o : sw.loadedEntityList) {
                if (o instanceof DbeMobEntity) {
                    mobs.add((DbeMobEntity) o);
                }
            }
        }
        if (subject == null || subject.isDead) {
            subject = mobs.isEmpty() ? null : mobs.get(0);
        }
        DbeMobEntity serverSide = findServerSide(mc, subject);
        DbeMobEntity target = serverSide != null ? serverSide : subject;
        facts = Facts.collect(mc, target, mobs, serverPlayer(mc));
    }

    /** 在服务端世界（集成服务器的 ServerWorld）里找对应的实体。 */
    private static DbeMobEntity findServerSide(Minecraft mc, DbeMobEntity clientSide) {
        if (clientSide == null) {
            return null;
        }
        net.minecraft.world.WorldServer w = serverWorldFor(mc);
        if (w == null) {
            return null;
        }
        Entity e = w.getEntityByID(clientSide.getEntityId());
        return e instanceof DbeMobEntity ? (DbeMobEntity) e : null;
    }

    /** 当前客户端所在维度的服务端世界。 */
    private static net.minecraft.world.WorldServer serverWorldFor(Minecraft mc) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.worldServers == null || mc.theWorld == null) {
            return null;
        }
        for (net.minecraft.world.WorldServer w : server.worldServers) {
            if (w != null && w.provider != null && mc.theWorld.provider != null
                    && w.provider.dimensionId == mc.theWorld.provider.dimensionId) {
                return w;
            }
        }
        return null;
    }

    /** 服务端那份玩家实体。 */
    private static EntityPlayer serverPlayer(Minecraft mc) {
        net.minecraft.world.WorldServer w = serverWorldFor(mc);
        if (w == null || mc.thePlayer == null) {
            return null;
        }
        Entity e = w.getEntityByID(mc.thePlayer.getEntityId());
        return e instanceof EntityPlayer ? (EntityPlayer) e : null;
    }

    private static void runServerCommand(Minecraft mc, String cmd) {
        if (cmd == null || cmd.trim().isEmpty()) {
            return;
        }
        try {
            MinecraftServer server = MinecraftServer.getServer();
            if (server == null) {
                System.out.println("[dbe-card] 没有服务端，命令跳过: " + cmd);
                return;
            }
            server.getCommandManager().executeCommand(server, cmd);
            System.out.println("[dbe-card] server cmd: " + cmd);
        } catch (Throwable t) {
            System.out.println("[dbe-card] 命令失败 '" + cmd + "': " + t);
        }
    }

    private static void cleanupTestEntities(Minecraft mc) {
        // CN: 服务端和客户端两边都要清，否则残留实体会污染下一张卡。
        // EN: Clean both sides, or leftovers pollute the next card.
        net.minecraft.world.WorldServer sw = serverWorldFor(mc);
        int removed = 0;
        for (net.minecraft.world.World w : new net.minecraft.world.World[] { sw, mc.theWorld }) {
            if (w == null) {
                continue;
            }
            List<Entity> kill = new ArrayList<Entity>();
            for (Object o : w.loadedEntityList) {
                if (o instanceof DbeMobEntity) {
                    DbeMobEntity m = (DbeMobEntity) o;
                    if (m.getEntityData().getBoolean(TEST_TAG) || m == subject) {
                        kill.add(m);
                    }
                }
            }
            for (Entity e : kill) {
                e.setDead();
                removed++;
            }
        }
        subject = null;
        if (removed > 0) {
            System.out.println("[dbe-card] cleanup 移除 " + removed + " 只测试实体");
        }
    }

    private static String shoot(Minecraft mc, String name) {
        try {
            // CN: 1.7.10 的 ScreenShotHelper.saveScreenshot 会自己补 .png，
            //     传带扩展名的名字反而落成没扩展名的文件（之前 card-xxx 全都缺 .png）。
            // EN: 1.7.10 appends .png itself; passing an extension yields a file without one.
            String clean = name.endsWith(".png") ? name.substring(0, name.length() - 4) : name;
            IChatComponent res = ScreenShotHelper.saveScreenshot(mc.mcDataDir, "card-" + clean,
                mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            return res == null ? "?" : res.getUnformattedText();
        } catch (Throwable t) {
            return "screenshot failed: " + t;
        }
    }

    private static double r2(double v) {
        return Math.round(v * 100.0D) / 100.0D;
    }

    // ------------------------------------------------------------------ reporting

    private static File resultDir(Minecraft mc) {
        File dir = new File(new File(mc.mcDataDir, "dbe-cards"), "results");
        if (!dir.exists() && !dir.mkdirs()) {
            System.out.println("[dbe-card] 无法创建 " + dir.getAbsolutePath());
        }
        return dir;
    }

    private static void writeCardReport(Minecraft mc) {
        Map<String, Object> report = new LinkedHashMap<String, Object>();
        // CN: 一条断言都没跑就 PASS 是假通过（第一版断言被解析成未知步骤就是这样）。
        //     没有断言的卡片直接判失败，逼着人把断言补上。
        // EN: A card with zero executed assertions must not pass — that is exactly how the
        //     first version "passed" while its asserts were being parsed as unknown steps.
        if (verdicts.isEmpty() && failedAt == null) {
            fail("卡片没有任何断言被执行（assert 段为空或解析失败）");
        }
        boolean ok = failedAt == null;
        report.put("id", current.id);
        report.put("name", current.name);
        report.put("ok", Boolean.valueOf(ok));
        report.put("failedAt", failedAt);
        report.put("failure", failure);
        List<Object> vs = new ArrayList<Object>();
        for (Card.Verdict v : verdicts) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("path", v.path);
            m.put("op", v.op);
            m.put("expected", v.expected);
            m.put("actual", v.actual);
            m.put("ok", Boolean.valueOf(v.ok));
            vs.add(m);
        }
        report.put("asserts", vs);
        report.put("steps", stepRecords);
        report.put("screenshots", screenshots);
        report.put("notes", notes);
        report.put("facts", facts);
        cardResults.add(report);

        File out = new File(resultDir(mc), current.id + "-" + runStamp + ".json");
        writeJson(out, report);
        System.out.println("[dbe-card] ----- " + current.id + " " + (ok ? "PASS" : "FAIL")
            + (ok ? "" : " @ " + failedAt + " : " + failure) + " -> " + out.getName());
    }

    private static void finishAll(Minecraft mc) {
        active = false;
        if (!summaryWritten) {
            summaryWritten = true;
            Map<String, Object> summary = new LinkedHashMap<String, Object>();
            int pass = 0;
            int failCount = 0;
            List<Object> ids = new ArrayList<Object>();
            for (Map<String, Object> r : cardResults) {
                boolean ok = Boolean.TRUE.equals(r.get("ok"));
                if (ok) {
                    pass++;
                } else {
                    failCount++;
                }
                Map<String, Object> brief = new LinkedHashMap<String, Object>();
                brief.put("id", r.get("id"));
                brief.put("ok", r.get("ok"));
                brief.put("failedAt", r.get("failedAt"));
                brief.put("failure", r.get("failure"));
                ids.add(brief);
            }
            summary.put("total", Integer.valueOf(cardResults.size()));
            summary.put("passed", Integer.valueOf(pass));
            summary.put("failed", Integer.valueOf(failCount));
            summary.put("cards", ids);
            File out = new File(resultDir(mc), "summary-" + runStamp + ".json");
            writeJson(out, summary);
            System.out.println("[dbe-card] ============ 汇总: " + pass + " 通过 / " + failCount
                + " 失败 / 共 " + cardResults.size() + " -> " + out.getName());
        }
        System.out.println("[dbe-card] DONE");
        try {
            mc.shutdown();
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ public control API

    public static boolean isActive() {
        return active || autoPending;
    }

    public static String currentCardId() {
        return current == null ? "-" : current.id;
    }

    public static int failures() {
        int n = 0;
        for (Map<String, Object> r : cardResults) {
            if (!Boolean.TRUE.equals(r.get("ok"))) {
                n++;
            }
        }
        return n;
    }

    public static void abort() {
        active = false;
        autoPending = false;
        System.out.println("[dbe-card] 已中止");
    }

    public static Map<String, Object> lastFacts() {
        return facts;
    }

    public static List<String> noteLines() {
        return notes;
    }

    // ------------------------------------------------------------------ json (手写，1.7.10 没有 JSON 库)

    private static void writeJson(File file, Object value) {
        StringBuilder sb = new StringBuilder();
        appendJson(sb, value, 0);
        try {
            Files.write(file.toPath(), sb.toString().getBytes(Charset.forName("UTF-8")));
        } catch (Throwable t) {
            System.out.println("[dbe-card] 写报告失败 " + file + ": " + t);
        }
    }

    @SuppressWarnings("unchecked")
    private static void appendJson(StringBuilder sb, Object v, int indent) {
        if (v == null) {
            sb.append("null");
            return;
        }
        if (v instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) v;
            if (map.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append("{\n");
            int i = 0;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                pad(sb, indent + 1);
                appendString(sb, String.valueOf(e.getKey()));
                sb.append(": ");
                appendJson(sb, e.getValue(), indent + 1);
                if (++i < map.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            pad(sb, indent);
            sb.append('}');
            return;
        }
        if (v instanceof List) {
            List<?> list = (List<?>) v;
            if (list.isEmpty()) {
                sb.append("[]");
                return;
            }
            sb.append("[\n");
            for (int i = 0; i < list.size(); i++) {
                pad(sb, indent + 1);
                appendJson(sb, list.get(i), indent + 1);
                if (i + 1 < list.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            pad(sb, indent);
            sb.append(']');
            return;
        }
        if (v instanceof Number || v instanceof Boolean) {
            sb.append(v);
            return;
        }
        appendString(sb, String.valueOf(v));
    }

    private static void pad(StringBuilder sb, int indent) {
        for (int i = 0; i < indent; i++) {
            sb.append("  ");
        }
    }

    private static void appendString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", Integer.valueOf(c)));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }
}
