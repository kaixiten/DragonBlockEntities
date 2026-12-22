package com.dragonblockentities.testcard;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;

/**
 * CN: 客户端命令 {@code /dbecard} 的实现（1.7.10 没有 brigadier，直接拦截聊天输入）。
 * EN: Client command {@code /dbecard} (1.7.10 has no brigadier; intercept chat input).
 *
 * <p>对齐参考项目的 {@code /gcard}：
 * {@code list} / {@code run <id|all>} / {@code dry <id>} / {@code facts} / {@code stop} / {@code reload}。</p>
 */
public final class ClientCommandHelper {

    private ClientCommandHelper() {
    }

    /** 聊天前缀，命中就当命令处理。 */
    public static final String PREFIX = "/dbecard";

    /** 返回 true 表示这条输入已被本命令消费。 */
    public static boolean intercept(Minecraft mc, String message) {
        if (message == null) {
            return false;
        }
        String trimmed = message.trim();
        if (!trimmed.toLowerCase(java.util.Locale.ROOT).startsWith(PREFIX)) {
            return false;
        }
        String rest = trimmed.substring(PREFIX.length()).trim();
        String[] parts = rest.isEmpty() ? new String[0] : rest.split("\\s+");
        String sub = parts.length == 0 ? "list" : parts[0].toLowerCase(java.util.Locale.ROOT);

        if ("list".equals(sub)) {
            CardLibrary.release(mc.mcDataDir);
            CardLibrary.reload(mc.mcDataDir);
            List<Card> all = CardLibrary.all();
            say(mc, "卡片 " + all.size() + " 张：");
            for (Card c : all) {
                say(mc, "  " + c.id + "  " + c.name);
            }
            return true;
        }
        if ("reload".equals(sub)) {
            CardLibrary.release(mc.mcDataDir);
            CardLibrary.reload(mc.mcDataDir);
            say(mc, "已重新载入 " + CardLibrary.ids());
            return true;
        }
        if ("run".equals(sub) || "dry".equals(sub)) {
            if (parts.length < 2) {
                say(mc, "用法: /dbecard run <id|all> [dryRun]");
                return true;
            }
            String target = parts[1];
            boolean dryRun = "dry".equals(sub) || (parts.length >= 3 && "dryRun".equalsIgnoreCase(parts[2]));
            List<Card> selection = new ArrayList<Card>();
            if ("all".equalsIgnoreCase(target)) {
                selection.addAll(CardLibrary.all());
            } else {
                Card found = CardLibrary.byId(target);
                if (found == null) {
                    say(mc, "找不到卡片 '" + target + "'，用 /dbecard list 看列表");
                    return true;
                }
                selection.add(found);
            }
            if (selection.isEmpty()) {
                say(mc, "没有卡片可跑");
                return true;
            }
            if (dryRun) {
                for (Card c : selection) {
                    say(mc, c.id + " : " + c.name);
                    say(mc, "  setup: " + c.setupCommands);
                    for (Card.Step s : c.actions) {
                        say(mc, "  action  " + s);
                    }
                    for (Card.Step s : c.asserts) {
                        say(mc, "  assert  " + s);
                    }
                    for (Card.Step s : c.cleanup) {
                        say(mc, "  cleanup " + s);
                    }
                }
                return true;
            }
            if (CardRunner.isActive()) {
                say(mc, "已经有卡片在跑（" + CardRunner.currentCardId() + "），先 /dbecard stop");
                return true;
            }
            CardRunner.startCards(selection);
            say(mc, "开始跑 " + selection.size() + " 张卡");
            return true;
        }
        if ("stop".equals(sub)) {
            CardRunner.abort();
            say(mc, "已中止");
            return true;
        }
        if ("facts".equals(sub)) {
            Map<String, Object> f = CardRunner.lastFacts();
            if (f.isEmpty()) {
                say(mc, "还没有快照");
                return true;
            }
            say(mc, "最近快照：");
            dump(mc, f, "");
            return true;
        }
        say(mc, "用法: /dbecard list | run <id|all> [dryRun] | dry <id> | facts | stop | reload");
        return true;
    }

    @SuppressWarnings("unchecked")
    private static void dump(Minecraft mc, Object v, String prefix) {
        if (v instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                String key = prefix.isEmpty() ? String.valueOf(e.getKey()) : prefix + "." + e.getKey();
                Object val = e.getValue();
                if (val instanceof Map) {
                    dump(mc, val, key);
                } else {
                    say(mc, "  " + key + " = " + val);
                }
            }
        }
    }

    private static void say(Minecraft mc, String text) {
        System.out.println("[dbe-card] " + text);
        if (mc != null && mc.thePlayer != null) {
            IChatComponent c = new ChatComponentText("[cards] " + text);
            mc.thePlayer.addChatMessage(c);
        }
    }

    /** CN: 以玩家身份执行一条命令（卡片 command side=client 用）。 */
    public static void run(Minecraft mc, String cmd) {
        if (mc == null || mc.thePlayer == null || cmd == null || cmd.trim().isEmpty()) {
            return;
        }
        try {
            mc.thePlayer.sendChatMessage(cmd.startsWith("/") ? cmd : "/" + cmd);
            System.out.println("[dbe-card] client cmd: " + cmd);
        } catch (Throwable t) {
            System.out.println("[dbe-card] 客户端命令失败 '" + cmd + "': " + t);
        }
    }
}
