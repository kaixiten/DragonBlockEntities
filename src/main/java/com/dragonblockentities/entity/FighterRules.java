package com.dragonblockentities.entity;

import com.dragonblockentities.DbeText;
import com.dragonblockentities.skill.SkillRegistry;
import com.dragonblockentities.roster.FighterDefinition;
import com.dragonblockentities.roster.LookCatalog;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Explicit combat identity by appearance. Independent of translated labels and registry order. */
final class FighterRules {
    enum Evasion {
        NONE(0), SIGN(20), INSTINCT(35), ANGEL(50);
        final int percent;
        Evasion(int percent) { this.percent = percent; }
    }

    private static final String TABLE = "fighter-rules.tsv";
    private static final int[] NO_SKILLS = new int[0];
    private static final Map<String, FighterRules> RULES = load();
    final String fighterId, partyId;
    final MeleeBank bank;
    final CombatRole role;
    final FighterPowers.Trait trait;
    final Evasion evasion;
    final boolean giant, voiced;
    final int[] extra;

    static FighterRules get(String look) { return RULES.get(look); }

    static FighterRules require(String look) {
        FighterRules rules = get(look);
        if (rules == null) throw new IllegalArgumentException(TABLE + " missing look " + look);
        return rules;
    }

    static FighterRules resolve(FighterDefinition rule) {
        try {
            return new FighterRules(rule);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(rule.source() + " " + error.getMessage(), error);
        }
    }

    private FighterRules(FighterDefinition rule) {
        fighterId = fighter(rule.fighterId);
        partyId = fighter(rule.partyId);
        bank = MeleeBank.valueOf(rule.bank);
        role = CombatRole.valueOf(rule.role);
        trait = FighterPowers.Trait.valueOf(rule.trait);
        evasion = Evasion.valueOf(rule.evasion);
        giant = rule.giant;
        voiced = rule.voiced;
        extra = skills(rule.extraSkills);
    }

    private static String fighter(String id) {
        if (DbeText.fighterName(id) == null) throw new IllegalArgumentException("unknown fighter " + id);
        return id;
    }

    private static int[] skills(String list) {
        if ("-".equals(list)) return NO_SKILLS;
        String[] tokens = list.split(",", -1);
        int[] ids = new int[tokens.length];
        for (int i = 0; i < ids.length; i++) {
            int id = Integer.parseInt(tokens[i]);
            if (SkillRegistry.byId(id) == null) throw new IllegalArgumentException("unknown skill " + id);
            for (int j = 0; j < i; j++) {
                if (ids[j] == id) throw new IllegalArgumentException("duplicate extra skill " + id);
            }
            ids[i] = id;
        }
        return ids;
    }

    private static Map<String, FighterRules> load() {
        Map<String, FighterRules> rows = new LinkedHashMap<>();
        for (String key : LookCatalog.keys()) rows.put(key, resolve(LookCatalog.get(key).fighter));
        return Collections.unmodifiableMap(rows);
    }
}
