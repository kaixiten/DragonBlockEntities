package com.dragonblockentities.testcard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CN: 一张测试卡片（YAML 解析后的形态）。
 * EN: One test card, as parsed from YAML.
 *
 * <p>结构对齐 GunDam-Extra-NeoForge 的 testcard 方案：
 * {@code setup.commands} → {@code actions[]} → {@code assert[]} → {@code cleanup[]}。
 * 失败时 cleanup 依然会跑（runner 另有兜底清理）。</p>
 */
public final class Card {

    public final String id;
    public final String name;
    public final List<String> tags;
    /** setup 阶段以服务端控制台身份执行的命令。 */
    public final List<String> setupCommands;
    public final List<Step> actions;
    public final List<Step> asserts;
    public final List<Step> cleanup;

    public Card(String id, String name, List<String> tags, List<String> setupCommands,
                List<Step> actions, List<Step> asserts, List<Step> cleanup) {
        this.id = id;
        this.name = name;
        this.tags = tags;
        this.setupCommands = setupCommands;
        this.actions = actions;
        this.asserts = asserts;
        this.cleanup = cleanup;
    }

    /** 一个步骤：type + 原始参数表。 */
    public static final class Step {
        public final String type;
        public final Map<String, Object> args;

        public Step(String type, Map<String, Object> args) {
            this.type = type;
            this.args = args == null ? new LinkedHashMap<String, Object>() : args;
        }

        public String str(String key, String fallback) {
            Object v = args.get(key);
            return v == null ? fallback : String.valueOf(v);
        }

        public int i(String key, int fallback) {
            Object v = args.get(key);
            if (v instanceof Number) {
                return ((Number) v).intValue();
            }
            if (v == null) {
                return fallback;
            }
            try {
                return Integer.parseInt(String.valueOf(v).trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        public double d(String key, double fallback) {
            Object v = args.get(key);
            if (v instanceof Number) {
                return ((Number) v).doubleValue();
            }
            if (v == null) {
                return fallback;
            }
            try {
                return Double.parseDouble(String.valueOf(v).trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        public boolean bool(String key, boolean fallback) {
            Object v = args.get(key);
            if (v instanceof Boolean) {
                return ((Boolean) v).booleanValue();
            }
            if (v == null) {
                return fallback;
            }
            return Boolean.parseBoolean(String.valueOf(v).trim());
        }

        @Override
        public String toString() {
            return type + args;
        }
    }

    /** CN: 卡片里一条断言的结论。 EN: Verdict of one assertion. */
    public static final class Verdict {
        public final String path;
        public final String op;
        public final Object expected;
        public final Object actual;
        public final boolean ok;
        public final String detail;

        public Verdict(String path, String op, Object expected, Object actual, boolean ok, String detail) {
            this.path = path;
            this.op = op;
            this.expected = expected;
            this.actual = actual;
            this.ok = ok;
            this.detail = detail;
        }
    }

    public static List<Step> emptySteps() {
        return new ArrayList<Step>();
    }
}
