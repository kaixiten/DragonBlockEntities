package com.dragonblockentities.lib;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * CN: 统一日志出口。原来 DbeMobEntity / SkillExecutor 里有 12 处 System.out.println，
 *     近战每次出拳、远程每次蓄力/发射都刷一行 —— 正式服上既是性能开销也会把日志撑爆。
 *     现在分成两档：
 *     <ul>
 *       <li>{@link #warn}：真的说明有问题的（未知动画名、未知 keyframe、卡死复位）—— 始终打</li>
 *       <li>{@link #debug}：高频的正常流程（蓄力/发射/出拳/脱困）—— 默认关，
 *           用 {@code -Ddbe.debug=true} 或环境变量 {@code DBE_DEBUG=1} 打开</li>
 *     </ul>
 * EN: Single logging entry point. Replaces 12 System.out.println calls that fired on every
 *     swing / charge / release. Warnings always print; high-frequency traces are off unless
 *     {@code -Ddbe.debug=true} or {@code DBE_DEBUG=1}.
 */
public final class DbeLog {

    private DbeLog() {
    }

    private static final Logger LOGGER = LogManager.getLogger("dragonblockentities");

    /** 高频调试日志开关：-Ddbe.debug=true 或环境变量 DBE_DEBUG=1。 */
    private static final boolean DEBUG = resolveDebug();

    private static boolean resolveDebug() {
        try {
            if (Boolean.parseBoolean(System.getProperty("dbe.debug"))) {
                return true;
            }
        } catch (SecurityException ignored) {
        }
        try {
            String env = System.getenv("DBE_DEBUG");
            return env != null && !env.isEmpty() && !"0".equals(env) && !"false".equalsIgnoreCase(env);
        } catch (SecurityException ignored) {
        }
        return false;
    }

    public static boolean isDebug() {
        return DEBUG;
    }

    /** CN: 始终打印的警告（说明配置或状态有问题）。 */
    public static void warn(String msg) {
        LOGGER.warn(msg);
    }

    public static void warn(String msg, Throwable t) {
        LOGGER.warn(msg, t);
    }

    /** CN: 低频的关键节点（初始化、注册等），始终打印。 */
    public static void info(String msg) {
        LOGGER.info(msg);
    }

    /** CN: 高频调试信息，默认关闭。 */
    public static void debug(String msg) {
        if (DEBUG) {
            LOGGER.info(msg);
        }
    }

    /** CN: 调试信息（带参数格式化，省掉 String.format 的开销——关闭时完全不构造字符串）。 */
    public static void debug(String format, Object... args) {
        if (DEBUG) {
            LOGGER.info(format(format, args));
        }
    }

    private static String format(String format, Object... args) {
        if (args == null || args.length == 0) {
            return format;
        }
        StringBuilder sb = new StringBuilder();
        int argIndex = 0;
        for (int i = 0; i < format.length(); i++) {
            char c = format.charAt(i);
            if (c == '{' && i + 1 < format.length() && format.charAt(i + 1) == '}'
                    && argIndex < args.length) {
                sb.append(args[argIndex++]);
                i++;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
