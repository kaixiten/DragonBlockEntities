package com.dragonblockentities.entity;

/** Visual form only. IDs are stored in bits 4..6 of the existing state byte. */
public enum AuraStyle {
    BASE(0, -1, -1),
    SUPER_SAIYAN(1, 0xFFAE12, 0xFFF989),
    GOD(2, 0xFF2347, 0xFFB537),
    BLUE(3, 0x0873FF, 0x32FFFA),
    SIGN(4, 0x4535E6, 0x52ACFF),
    ULTRA_INSTINCT(5, 0x636DFF, 0xDCFAFF);

    private static final AuraStyle[] STYLES = values();
    public final int id, color, accent;

    AuraStyle(int id, int color, int accent) {
        this.id = id;
        this.color = color;
        this.accent = accent;
    }

    static AuraStyle byId(int id) {
        for (AuraStyle style : STYLES) if (style.id == id) return style;
        return BASE;
    }

    static AuraStyle parse(String name) {
        for (AuraStyle style : STYLES) if (style.name().equalsIgnoreCase(name)) return style;
        return BASE;
    }
}
