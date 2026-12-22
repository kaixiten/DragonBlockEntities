package com.dragonblockentities.skill;

/**
 * DBC 气功颜色 1..8 → RGB。客户端的手上聚气点和服务端的弹幕都用它，保证"手上的球"和"打出去的气功"
 * 是同一个颜色。
 */
public final class KiColor {

    private static final int[] RGB = {
        0xFFFFFF, // 1 白
        0x4FC3FF, // 2 蓝
        0xB36BFF, // 3 紫
        0xFF4B4B, // 4 红
        0x4A2E6E, // 5 黑（暗紫，纯黑看不见）
        0x6BFF6B, // 6 绿
        0xFFE94B, // 7 黄
        0xFFA23C  // 8 橙
    };

    private KiColor() {}

    /** 颜色编号（1..8，越界回落到蓝色）→ 0xRRGGBB */
    public static int rgb(int idx) {
        int i = idx - 1;
        if (i < 0 || i >= RGB.length) {
            i = 1;
        }
        return RGB[i];
    }

    /** 兼容旧调用点（客户端渲染器） */
    public static int[] table() {
        return RGB;
    }
}
