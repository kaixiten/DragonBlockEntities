package com.dragonblockentities.compat;

import com.dragonblockentities.model.ModelAssets;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.dragonblockentities.entity.DbeEntities;
import com.dragonblockentities.entity.MobProfile;

/**
 * Maps a CustomNPC+ NPC to one of our mob profiles, so a server owner who names an NPC "Goku"
 * automatically gets Goku's geo model, animation set and skin on it (via the npcgecko addon).
 *
 * <p>Matching is deliberately forgiving: the NPC name (or its tag) is normalised and compared
 * against the registry names of the roster, longest match first.</p>
 */
public final class CnpcPresets {

    private CnpcPresets() {}

    public static final class Preset {
        public final String registryName;
        public final String geo;
        public final String animation;
        public final String texture;
        public final String idle = "idle";

        Preset(MobProfile p) {
            this.registryName = p.registryName;
            this.geo = "dragonblockentities:geo/" + p.modelKey + ".geo.json";
            this.animation = ModelAssets.packagedAnimation(p.modelKey).toString();
            this.texture = ModelAssets.resolveSkinPath(p.textureKey);
        }
    }

    private static List<Preset> all() {
        List<Preset> out = new ArrayList<Preset>();
        for (DbeEntities.Entry e : DbeEntities.entries()) out.add(new Preset(e.profile));
        return out;
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Returns the best matching preset for an NPC name, or null. */
    public static Preset match(String npcName) {
        String n = normalize(npcName);
        if (n.isEmpty()) return null;
        Preset best = null;
        int bestLen = 0;
        for (Preset p : all()) {
            String key = normalize(p.registryName);
            if (key.isEmpty()) continue;
            // Keep legacy fuzzy matches. New short keys such as gas must not match Pegasus.
            boolean legacy = "goku".equals(key) || "piccolo".equals(key) || "vegeta".equals(key);
            if (n.equals(key) || legacy && n.contains(key)) {
                if (key.length() > bestLen) { best = p; bestLen = key.length(); }
            }
        }
        return best;
    }

    /** Preset for an exact registry name. */
    public static Preset byRegistryName(String registryName) {
        for (Preset p : all()) if (p.registryName.equals(registryName)) return p;
        return null;
    }

    /** All presets, for script/console listing. */
    public static List<Preset> list() {
        return all();
    }
}
