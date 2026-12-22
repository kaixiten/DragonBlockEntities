package com.dragonblockentities.testcard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CN: 极简 YAML 子集解析器，够跑测试卡片就行（1.7.10 没有 YAML 依赖）。
 * EN: Minimal YAML subset parser, enough for test cards (1.7.10 has no YAML dependency).
 *
 * <p>支持：块级 map / 块级 list（{@code - item}）、流式 map（{@code {a: 1, b: 2}}）、
 * 流式 list（{@code [a, b]}）、标量（数字/布尔/带引号字符串）、{@code #} 行注释。
 * 不支持：锚点、多行字符串、嵌套流式结构里的引号转义等高级特性。</p>
 */
public final class Yaml {

    private Yaml() {
    }

    private static final class Line {
        final int indent;
        final String text;
        final int number;

        Line(int indent, String text, int number) {
            this.indent = indent;
            this.text = text;
            this.number = number;
        }
    }

    private static final class Block {
        final Object value;
        final int next;

        Block(Object value, int next) {
            this.value = value;
            this.next = next;
        }
    }

    /** 解析整份文本为一个 Map（卡片根节点）。 */
    public static Map<String, Object> parseObject(String text) {
        List<Line> lines = tokenize(text);
        if (lines.isEmpty()) {
            return new LinkedHashMap<String, Object>();
        }
        Block block = parseBlock(lines, 0, lines.get(0).indent);
        if (!(block.value instanceof Map)) {
            throw new IllegalArgumentException("YAML 根节点必须是 map");
        }
        return castMap(block.value);
    }

    private static List<Line> tokenize(String text) {
        List<Line> out = new ArrayList<Line>();
        String[] raw = text.split("\n", -1);
        for (int i = 0; i < raw.length; i++) {
            String line = raw[i];
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            String stripped = stripComment(line);
            String trimmed = stripped.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int indent = 0;
            while (indent < stripped.length() && stripped.charAt(indent) == ' ') {
                indent++;
            }
            out.add(new Line(indent, trimmed, i + 1));
        }
        return out;
    }

    /** 去掉行尾注释；注意不能切掉引号里的 #。 */
    private static String stripComment(String s) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (c == '#' && !inSingle && !inDouble) {
                // 只有前面是空白或行首时才算注释
                if (i == 0 || s.charAt(i - 1) == ' ' || s.charAt(i - 1) == '\t') {
                    return s.substring(0, i);
                }
            }
        }
        return s;
    }

    private static Block parseBlock(List<Line> lines, int index, int indent) {
        if (index >= lines.size()) {
            return new Block(new LinkedHashMap<String, Object>(), index);
        }
        if (lines.get(index).text.startsWith("- ") || lines.get(index).text.equals("-")) {
            return parseList(lines, index, indent);
        }
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        int next = parseMapInto(map, lines, index, indent);
        return new Block(map, next);
    }

    private static Block parseList(List<Line> lines, int index, int indent) {
        List<Object> list = new ArrayList<Object>();
        int i = index;
        while (i < lines.size()) {
            Line line = lines.get(i);
            if (line.indent < indent) {
                break;
            }
            if (line.indent > indent || !(line.text.startsWith("- ") || line.text.equals("-"))) {
                break;
            }
            String rest = line.text.equals("-") ? "" : line.text.substring(2).trim();
            if (rest.isEmpty()) {
                // 下一行缩进更深的是一个块
                int child = i + 1;
                if (child < lines.size() && lines.get(child).indent > indent) {
                    Block block = parseBlock(lines, child, lines.get(child).indent);
                    list.add(block.value);
                    i = block.next;
                    continue;
                }
                list.add(null);
                i++;
                continue;
            }
            // "- key: value" —— 列表项本身是个 map
            if (findColon(rest) >= 0 && !isFlowStart(rest)) {
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                int next = parseEntry(item, rest, lines, i + 1, line.indent + 2);
                list.add(item);
                i = next;
                continue;
            }
            list.add(scalarOrFlow(rest));
            i++;
        }
        return new Block(list, i);
    }

    private static int parseMapInto(Map<String, Object> map, List<Line> lines, int index, int indent) {
        int i = index;
        while (i < lines.size()) {
            Line line = lines.get(i);
            if (line.indent < indent) {
                break;
            }
            if (line.indent > indent) {
                // 缩进异常，跳过以免死循环
                i++;
                continue;
            }
            if (line.text.startsWith("- ")) {
                break;
            }
            i = parseEntry(map, line.text, lines, i + 1, indent);
        }
        return i;
    }

    private static int parseEntry(Map<String, Object> map, String text, List<Line> lines, int next, int indent) {
        int colon = findColon(text);
        if (colon < 0) {
            return next;
        }
        String key = unquote(text.substring(0, colon).trim());
        String rest = text.substring(colon + 1).trim();
        if (!rest.isEmpty()) {
            map.put(key, scalarOrFlow(rest));
            return next;
        }
        // 值为空：看下一行是否更深缩进
        if (next < lines.size() && lines.get(next).indent > indent) {
            Block block = parseBlock(lines, next, lines.get(next).indent);
            map.put(key, block.value);
            return block.next;
        }
        // 同级但以 "- " 开头也算它的值（紧凑写法）
        if (next < lines.size() && lines.get(next).indent == indent
                && (lines.get(next).text.startsWith("- ") || lines.get(next).text.equals("-"))) {
            Block block = parseList(lines, next, indent);
            map.put(key, block.value);
            return block.next;
        }
        map.put(key, null);
        return next;
    }

    private static boolean isFlowStart(String s) {
        return s.startsWith("{") || s.startsWith("[");
    }

    private static Object scalarOrFlow(String s) {
        if (s.startsWith("{")) {
            return parseFlowMap(s);
        }
        if (s.startsWith("[")) {
            return parseFlowList(s);
        }
        return scalar(s);
    }

    private static Object scalar(String s) {
        String t = s.trim();
        if (t.equals("true")) {
            return Boolean.TRUE;
        }
        if (t.equals("false")) {
            return Boolean.FALSE;
        }
        if (t.equals("null") || t.equals("~")) {
            return null;
        }
        if (t.length() >= 2 && (t.charAt(0) == '"' || t.charAt(0) == '\'')) {
            return unquote(t);
        }
        try {
            if (t.indexOf('.') >= 0 || t.indexOf('e') >= 0 || t.indexOf('E') >= 0) {
                return Double.valueOf(t);
            }
            return Integer.valueOf(t);
        } catch (NumberFormatException ignored) {
            return t;
        }
    }

    private static Map<String, Object> parseFlowMap(String s) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        String body = s.substring(1, s.lastIndexOf('}') < 0 ? s.length() : s.lastIndexOf('}'));
        for (String part : splitTopLevel(body)) {
            int colon = findColon(part);
            if (colon < 0) {
                continue;
            }
            map.put(unquote(part.substring(0, colon).trim()), scalarOrFlow(part.substring(colon + 1).trim()));
        }
        return map;
    }

    private static List<Object> parseFlowList(String s) {
        List<Object> list = new ArrayList<Object>();
        String body = s.substring(1, s.lastIndexOf(']') < 0 ? s.length() : s.lastIndexOf(']'));
        for (String part : splitTopLevel(body)) {
            if (!part.trim().isEmpty()) {
                list.add(scalarOrFlow(part.trim()));
            }
        }
        return list;
    }

    /** 按顶层逗号切分，忽略花括号/方括号/引号内部的逗号。 */
    private static List<String> splitTopLevel(String s) {
        List<String> out = new ArrayList<String>();
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (!inSingle && !inDouble) {
                if (c == '{' || c == '[') {
                    depth++;
                } else if (c == '}' || c == ']') {
                    depth--;
                } else if (c == ',' && depth == 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                    continue;
                }
            }
            cur.append(c);
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    /** 找到作为键值分隔的冒号（不在引号/流式结构内，且后面跟空白或行尾）。 */
    private static int findColon(String s) {
        boolean inSingle = false;
        boolean inDouble = false;
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (!inSingle && !inDouble) {
                if (c == '{' || c == '[') {
                    depth++;
                } else if (c == '}' || c == ']') {
                    depth--;
                } else if (c == ':' && depth == 0) {
                    if (i + 1 >= s.length() || s.charAt(i + 1) == ' ') {
                        return i;
                    }
                }
            }
        }
        return -1;
    }

    private static String unquote(String s) {
        String t = s.trim();
        if (t.length() >= 2) {
            char first = t.charAt(0);
            char last = t.charAt(t.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return t.substring(1, t.length() - 1);
            }
        }
        return t;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> castMap(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : new LinkedHashMap<String, Object>();
    }

    @SuppressWarnings("unchecked")
    public static List<Object> castList(Object value) {
        return value instanceof List ? (List<Object>) value : new ArrayList<Object>();
    }
}
