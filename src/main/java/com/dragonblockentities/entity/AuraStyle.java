package com.dragonblockentities.entity;

/** Visual form only. IDs are stored in bits 4..6 of the existing state byte. */
public enum AuraStyle {
    BASE(0, -1, -1),
    SUPER_SAIYAN(1, 0xFFAE12, 0xFFF989),
    GOD(2, 0xFF2347, 0xFFB537),
    BLUE(3, 0x0873FF, 0x32FFFA),
    SIGN(4, 0x4535E6, 0x52ACFF),
    ULTRA_INSTINCT(5, 0x636DFF, 0xDCFAFF),
    FRIEZA_GOLD(6, 0xFFD700, 0xF9D421),
    FRIEZA_BLACK(7, 0x6B00D7, 0xAC79FF);

    private static final AuraStyle[] STYLES = values();

    /** Explicit Earth team costumes. BASE also includes forms such as Orange Piccolo,
     * Kaioken and Great Ape, so neither the style nor a name prefix identifies a normal look. */
    public static boolean whiteBase(String key) {
        switch (key) {
            // Android 17 and 18. Super 17 is a separate fusion.
            case "android17":
            case "android18":
            case "dmz_saga_a18_gt":
            case "mix_ex_android18":
            // Piccolo
            case "piccolo":
            case "legacy_piccolo2":
            case "legacy_piccoloinjury":
            case "dmz_saga_majunia":
            // Krillin
            case "krillin":
            case "dmz_saga_kid_krillin":
            case "dmz_saga_kid_krillin_1":
            case "dmz_saga_krillin_1":
            case "dmzdev_saga_krillin_2":
            // Master Roshi and Jackie Chun
            case "dbc_dbmasterroshi":
            case "dbc_dbmasterroshi3":
            case "dbc_roshi_super":
            case "dbc_jackiechun":
            case "dbc_jackiechun3":
            // Tienshinhan, Yamcha and Chiaotzu
            case "tien":
            case "dmz_saga_young_tien":
            case "dbchd_tien2":
            case "dbchd_tien3":
            case "dbc_tien4":
            case "dbc_tien5":
            case "dbc_tien6":
            case "dbc_tien7":
            case "yamcha":
            case "legacy_yamcha1":
            case "legacy_yamcha3":
            case "dbc_chiaotzu":
            case "dbc_chiaotzu2":
            case "dbc_chiaotzu3":
            case "dbc_chiaotzu4":
            // Other Earth fighters
            case "dmz_saga_yajirobe":
            case "dmzdev_saga_videl":
            case "dmz_saga_pan":
            case "dmz_saga_uub":
            // Gohan
            case "legacy_gohankid1":
            case "legacy_gohankid2":
            case "legacy_gohankid3":
            case "dmzdev_story_kid_gohan_tail":
            case "mix_gh_gohankidarmor":
            case "dmz_saga_gohan_mid_base_1":
            case "dmz_saga_gohan_mid_base_3":
            case "mix_gh_gohanteen":
            case "mix_gh_gohanteenarmor":
            case "legacy_gohanhighschool":
            case "dmzdev_saga_gohan_end_base_1":
            case "dmzdev_saga_gohan_end_base_2":
            case "mix_gh_gohanadult":
            case "legacy_futuregohan":
            case "mix_gh_futuregohan2":
            case "legacy_gtgohan":
            case "legacy_gtgohan2":
            case "legacy_xenogohan":
            case "legacy_xenogohan2":
            case "dmzdev_master_gohan_hd":
            // Goten and Trunks
            case "legacy_goten":
            case "legacy_gtgoten":
            case "trunks":
            case "legacy_trunksfutursuper":
            case "dmzdev_saga_ftrunks_kid_base":
            case "mix_tr_trunksarmor":
            case "mix_tr_trunkskid":
            case "mix_tr_gttrunks":
            // Goku and Vegeta
            case "legacy_gokukid1":
            case "legacy_gokukid2":
            case "dmz_saga_kid_goku_2":
            case "dmz_saga_goku_t23":
            case "dmz_saga_goku_t23_1":
            case "legacy_gtgoku":
            case "legacy_gtgokuchild":
            case "legacy_daimagoku":
            case "legacy_xenogoku":
            case "legacy_xenogoku2":
            case "legacy_gtvegeta":
            case "legacy_gtvegeta2":
            case "legacy_daimavegeta":
            case "legacy_xenovegeta":
            case "legacy_xenovegeta2":
            case "goku":
            case "legacy_goku1":
            case "legacy_gokunoweight":
            case "legacy_gokuarmor":
            case "legacy_gokuyardrat":
            case "legacy_gokusuper":
            case "dmz_saga_goku_early_2":
            case "dmz_saga_goku_end_base":
            case "vegeta":
            case "legacy_vegeta0":
            case "legacy_vegeta0damaged":
            case "legacy_vegeta2":
            case "legacy_vegeta3":
            case "legacy_vegetasuper":
            case "dmz_saga_vegeta_namek":
                return true;
            default:
                return false;
        }
    }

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
