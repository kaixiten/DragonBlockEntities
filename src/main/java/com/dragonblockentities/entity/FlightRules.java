package com.dragonblockentities.entity;

/** Self-propelled flight, independent of aura colour, action locks and DBC's legacy AI.
 * Match a complete appearance key: unrelated fighters can share the same skeleton. */
public final class FlightRules {
    private FlightRules() {}

    public static boolean canFly(String key) {
        if (key == null) return false;
        switch (key) {
            // Master Roshi, including both full-power looks and his tournament disguise
            case "dbc_dbmasterroshi":
            case "dbc_dbmasterroshi2":
            case "dbc_dbmasterroshi3":
            case "dbc_roshi_super":
            case "dbc_jackiechun":
            case "dbc_jackiechun2":
            case "dbc_jackiechun3":
            // Early appearances only. The 23rd tournament, Z, GT and Daima use separate keys.
            case "legacy_gokukid1":
            case "legacy_gokukid2":
            case "dmz_saga_kid_goku_2":
            case "dmz_saga_kid_krillin":
            case "dmz_saga_kid_krillin_1":
            case "legacy_yamcha1":
            case "dmzdev_story_kid_gohan_tail":
            // Earth martial artists and tournament opponents
            case "dmz_saga_yajirobe":
            case "dmz_saga_mr_satan":
            case "dmz_saga_chichi":
            case "dbc_grandpagohan":
            case "dmz_saga_nam":
            case "dbc_kingchappa":
            case "dbc_pamput":
            case "dbc_bacterian":
            case "dbc_bora":
            case "dbc_upa":
            case "dbc_mercenarytao":
            case "dbc_mercenarytao3":
            case "dmz_saga_tao_pai_pai_cyborg":
            // Civilians and the Pilaf gang on foot
            case "dmzdev_saga_bulma":
            case "dbc_launch":
            case "dbc_launch2":
            case "dbc_mai":
            case "dbc_shu":
            case "dmz_saga_oolong":
            case "dmz_saga_oolong_transformed":
            // Red Ribbon Army infantry and non-flying androids
            case "dmz_saga_general_red":
            case "dmz_saga_general_blue_1":
            case "dbchd_generalblue":
            case "dbchd_generalblue2":
            case "dbc_generalwhite":
            case "dbc_generalwhite2":
            case "dbc_colonelsilver":
            case "dbc_colonelviolet":
            case "dbc_officerblack":
            case "dbc_officerblack2":
            case "dmz_saga_ninja_murasaki":
            case "dbc_android8":
            case "dbc_majormetallitron1":
            case "dbc_majormetallitron2":
            case "dbc_majormetallitron3":
            // Ground monsters, bandits and other non-flying encounters
            case "dbc_bearthief":
            case "dbc_tigerbandit":
            case "dbc_buyon":
            case "dbc_mummy":
            case "dbc_manwolf":
            case "dbc_drum":
            case "dmz_saga_ogre_red":
            case "dmz_saga_ogre_blue":
            case "mix_ex_oozaru":
            case "dmz_saga_hirudegarn_incomplete2":
            // Off-world non-combatants
            case "legacy_monaka":
            case "dbc_cheelai":
            case "dbc_cheelai2":
            case "dbc_lemo":
                return false;
            default:
                return true;
        }
    }
}
