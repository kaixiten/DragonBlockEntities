package com.dragonblockentities.roster;

import java.util.Map;
import java.util.Set;

/** Immutable appearance data. Can be queried without Forge, a Minecraft world, skills or a renderer. */
public final class LookCatalog {
    private LookCatalog() {}

    public static final class Look {
        public final String key, geometry, label, fighterId, aura, style, externalSkin;
        public final FighterDefinition fighter;
        public final float scale, width, height;
        public final double health, baseAttack;
        public final int color, outerTint, coreTint;
        public final boolean variant;

        Look(String[] row, FighterDefinition fighter, int[] tint) {
            key = row[0];
            geometry = row[1];
            label = row[2];
            // Six skins remain in Dragon Block C. The public roster owns only their paths.
            externalSkin = row[12].startsWith("jinryuudragonbc:npcs/") ? row[12] : null;
            if (fighter == null || !fighter.key.equals(key))
                throw new IllegalArgumentException("missing fighter-rules.tsv entry");
            this.fighter = fighter;
            fighterId = fighter.fighterId;
            scale = Float.parseFloat(row[3]);
            width = Float.parseFloat(row[4]);
            height = Float.parseFloat(row[5]);
            style = row[6];
            color = Integer.parseInt(row[7]);
            aura = row[8];
            health = Double.parseDouble(row[9]);
            baseAttack = Double.parseDouble(row[10]);
            variant = RosterTable.flag(row[11], "variant", "base");
            if (geometry.isEmpty() || label.isEmpty() || !positive(width) || !positive(height)
                    || !positive(scale) || !positive(health) || baseAttack < 0 || !Double.isFinite(baseAttack))
                throw new IllegalArgumentException("invalid appearance or stats");
            if (tint != null && !variant) throw new IllegalArgumentException("native fighter has an aura override");
            outerTint = tint == null ? -1 : tint[0];
            coreTint = tint == null ? -1 : tint[1];
        }

        private static boolean positive(double value) { return Double.isFinite(value) && value > 0; }
        public boolean giant() { return fighter.giant; }
        public boolean voicedBy(String actor) { return fighter.voiced && fighterId.equals(actor); }
    }

    private static final Map<String, Look> ALL = load();

    private static Map<String, Look> load() {
        Map<String, FighterDefinition> fighters = RosterTable.load(FighterDefinition.TABLE, 10, FighterDefinition::new);
        Map<String, int[]> tints = RosterTable.load("variant_auras.tsv", 3, (row, line) -> {
            if (!row[1].matches("[0-9a-fA-F]{6}") || !row[2].matches("[0-9a-fA-F]{6}"))
                throw new IllegalArgumentException("expected two RGB values");
            return new int[]{Integer.parseInt(row[1], 16), Integer.parseInt(row[2], 16)};
        });
        Map<String, Look> looks = RosterTable.load("selected.tsv", 13,
                (row, line) -> new Look(row, fighters.get(row[0]), tints.get(row[0])));
        for (String key : fighters.keySet())
            if (!looks.containsKey(key)) throw new IllegalArgumentException("Unknown fighter-rules.tsv key " + key);
        for (String key : tints.keySet())
            if (!looks.containsKey(key)) throw new IllegalArgumentException("Unknown variant_auras.tsv key " + key);
        return looks;
    }

    public static Look get(String key) { return ALL.get(LegacyLookMapping.command(key)); }
    public static Set<String> keys() { return ALL.keySet(); }
    public static boolean isVariant(String key) {
        Look look = get(key);
        return look != null && look.variant;
    }
}
