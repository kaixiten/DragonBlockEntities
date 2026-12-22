package com.dragonblockentities.testcard;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CN: 卡片库 —— 从 classpath 内置模板释放到 {@code run/dbe-cards/}，运行时读磁盘上的 yml。
 * EN: Card library — releases built-in templates into {@code run/dbe-cards/} and reads yml from disk.
 *
 * <p>改卡片不需要重新构建（对齐参考项目）：直接编辑 {@code run/dbe-cards/*.yml}，
 * 用 {@code /dbecard reload} 重新载入即可。</p>
 */
public final class CardLibrary {

    private CardLibrary() {
    }

    /** 内置卡片 id（与 src/main/resources/dbe_cards/ 下的文件名一致）。 */
    private static final String[] BUILTIN = {
        "S-001", "M-001", "F-001", "R-001", "R-002", "A-001", "P-001", "D-001", "H-001", "K-001"
    };

    private static final Map<String, Card> CARDS = new LinkedHashMap<String, Card>();

    public static File cardDir(File mcDataDir) {
        return new File(mcDataDir, "dbe-cards");
    }

    /**
     * 释放内置模板。
     *
     * @param overwrite true = 用内置版本覆盖磁盘上的同名卡片（自动模式下用，保证跑的是内置断言）
     */
    public static void release(File mcDataDir, boolean overwrite) {
        File dir = cardDir(mcDataDir);
        if (!dir.exists() && !dir.mkdirs()) {
            System.out.println("[dbe-card] 无法创建 " + dir.getAbsolutePath());
            return;
        }
        for (String id : BUILTIN) {
            File target = new File(dir, id + ".yml");
            if (target.exists() && !overwrite) {
                continue;
            }
            InputStream in = CardLibrary.class.getResourceAsStream("/dbe_cards/" + id + ".yml");
            if (in == null) {
                continue;
            }
            try {
                byte[] buf = new byte[8192];
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                int n;
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
                Files.write(target.toPath(), bos.toByteArray());
                System.out.println("[dbe-card] 释放卡片 " + id);
            } catch (Throwable t) {
                System.out.println("[dbe-card] 释放 " + id + " 失败: " + t);
            } finally {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 释放内置模板（不覆盖已有文件，保留用户的本地修改）。 */
    public static void release(File mcDataDir) {
        release(mcDataDir, false);
    }

    /** 重新扫描目录并解析全部卡片。 */
    public static void reload(File mcDataDir) {
        CARDS.clear();
        File dir = cardDir(mcDataDir);
        File[] files = dir.listFiles();
        if (files == null) {
            System.out.println("[dbe-card] 卡片目录不存在: " + dir.getAbsolutePath());
            return;
        }
        for (File f : files) {
            String fn = f.getName();
            if (!fn.endsWith(".yml") && !fn.endsWith(".yaml")) {
                continue;
            }
            try {
                String text = new String(Files.readAllBytes(f.toPath()), Charset.forName("UTF-8"));
                Card card = parse(text);
                CARDS.put(card.id, card);
            } catch (Throwable t) {
                System.out.println("[dbe-card] 解析 " + fn + " 失败: " + t);
            }
        }
        System.out.println("[dbe-card] 已载入 " + CARDS.size() + " 张卡片: " + CARDS.keySet());
    }

    public static List<Card> all() {
        return new ArrayList<Card>(CARDS.values());
    }

    public static Card byId(String id) {
        return CARDS.get(id);
    }

    public static List<String> ids() {
        return new ArrayList<String>(CARDS.keySet());
    }

    // ------------------------------------------------------------------ parsing

    @SuppressWarnings("unchecked")
    private static Card parse(String text) {
        Map<String, Object> root = Yaml.parseObject(text);
        String id = str(root.get("id"));
        if (id.isEmpty()) {
            throw new IllegalArgumentException("卡片缺少 id");
        }
        String name = str(root.get("name"));

        List<String> tags = new ArrayList<String>();
        Object tagsRaw = root.get("tags");
        if (tagsRaw instanceof List) {
            for (Object o : (List<Object>) tagsRaw) {
                tags.add(str(o));
            }
        }

        List<String> setup = new ArrayList<String>();
        Map<String, Object> setupMap = Yaml.castMap(root.get("setup"));
        Object cmds = setupMap.get("commands");
        if (cmds instanceof List) {
            for (Object o : (List<Object>) cmds) {
                setup.add(str(o));
            }
        }

        List<Card.Step> actions = parseSteps(root.get("actions"));
        List<Card.Step> asserts = parseSteps(root.get("assert"));
        List<Card.Step> cleanup = parseSteps(root.get("cleanup"));

        return new Card(id, name, tags, setup, actions, asserts, cleanup);
    }

    /**
     * 步骤列表解析。支持两种写法：
     * <ul>
     *   <li>流式：{@code - {wait: {ticks: 20}}}</li>
     *   <li>块式：{@code - wait:\n    ticks: 20}</li>
     * </ul>
     * 流式单键写法（{@code {wait: 20}}）等价于 {@code {wait: {ms: 20}}}。
     */
    @SuppressWarnings("unchecked")
    private static List<Card.Step> parseSteps(Object raw) {
        List<Card.Step> out = new ArrayList<Card.Step>();
        if (!(raw instanceof List)) {
            return out;
        }
        for (Object item : (List<Object>) raw) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<String, Object> map = (Map<String, Object>) item;

            // CN: 断言项是「整个 map 就是一个 assert」—— {from, path, op, value} 是它的参数，
            //     不能按 key 拆成 4 个 step（第一版就是这么写的，结果断言全被当成未知步骤，
            //     卡片还会假通过）。
            // EN: An assert item is "the whole map is one assert" — from/path/op/value are its
            //     arguments, not four separate steps.
            if (map.containsKey("path") || map.containsKey("op")) {
                out.add(new Card.Step("assert", new LinkedHashMap<String, Object>(map)));
                continue;
            }

            for (Map.Entry<String, Object> e : map.entrySet()) {
                String type = e.getKey();
                Object v = e.getValue();
                Map<String, Object> args;
                if (v instanceof Map) {
                    args = new LinkedHashMap<String, Object>((Map<String, Object>) v);
                } else {
                    // 单值简写：{wait: 20} -> {ms: 20}；{screenshot: "x"} -> {name: "x"}
                    args = new LinkedHashMap<String, Object>();
                    if (v != null) {
                        if ("wait".equals(type)) {
                            args.put("ms", v);
                        } else if ("screenshot".equals(type)) {
                            args.put("name", v);
                        } else if ("note".equals(type)) {
                            args.put("text", v);
                        } else if ("command".equals(type)) {
                            args.put("cmd", v);
                        } else {
                            args.put("value", v);
                        }
                    }
                }
                out.add(new Card.Step(type, args));
            }
        }
        return out;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
