package com.dragonblockentities.roster;

/** Stable identity and wire tokens. The combat module resolves the tokens to game enums and skills. */
public final class FighterDefinition {
    static final String TABLE = "fighter-rules.tsv";
    public final int line;
    public final String key, fighterId, partyId, bank, role, trait, evasion, extraSkills;
    public final boolean giant, voiced;

    FighterDefinition(String[] row, int line) {
        this.line = line;
        key = row[0];
        fighterId = row[1];
        partyId = "-".equals(row[2]) ? fighterId : row[2];
        bank = row[3];
        role = row[4];
        trait = row[5];
        evasion = row[6];
        giant = RosterTable.flag(row[7], "giant", "normal");
        voiced = RosterTable.flag(row[8], "on", "off");
        extraSkills = row[9];
    }

    public String source() { return TABLE + ":" + line + " [" + key + "]"; }
}
