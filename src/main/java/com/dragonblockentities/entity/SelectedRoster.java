package com.dragonblockentities.entity;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.world.World;
import com.dragonblockentities.lib.ModVars;

/** Stable per-look keys, independent of Forge entity IDs and the order of the gallery. */
public final class SelectedRoster {
    private SelectedRoster() {}

    public static final class Look {
        public final String key, geometry, label;
        public final float[] scale;
        public final float width, height;
        public final boolean variant;
        public final FightingStyle fightingStyle;
        final AuraStyle aura;
        final MobProfile profile;

        Look(String[] v) {
            key = v[0];
            geometry = v[1];
            label = v[2];
            scale = new float[]{Float.parseFloat(v[3])};
            width = Float.parseFloat(v[4]);
            height = Float.parseFloat(v[5]);
            aura = AuraStyle.valueOf(v[8]);
            variant = "variant".equals(v[11]);
            fightingStyle = FightingStyle.valueOf(v[6]);
            if (!variant) {
                profile = null; // original classes retain their stats and special moves
                return;
            }
            int color = Integer.parseInt(v[7]);
            FightingStyle style = fightingStyle;
            int[] extra = label.startsWith("布罗利") ? new int[]{2,32}
                : style == FightingStyle.CONTROL ? new int[]{13,2} : new int[0];
            int[] hues = {0xFFFFFF,0x82BDFF,0x149DFF,0xEC4098,0xFB5747,0xAF64F2,0x70ED66,0xFFCD36,0xFFFFFF};
            profile = style.equip(MobProfile.of(key,key).size(width,height)
                .scale(scale).stats(Double.parseDouble(v[9]),Double.parseDouble(v[10]),3)
                .experience(80).alignment(100).aggressive(true).teleport(true)
                .attacks(new byte[]{3,5,1},new byte[]{(byte)color,(byte)color,(byte)color})
                .aura(hues[color]), color, extra).build();
        }
    }

    private static final Map<String,Look> ALL = read();

    private static Map<String,Look> read() {
        Map<String,Look> rows = new LinkedHashMap<>();
        InputStream stream = SelectedRoster.class.getResourceAsStream("/assets/dragonblockentities/selected.tsv");
        if (stream == null) throw new IllegalStateException("Missing DBE selection table");
        try (BufferedReader in = new BufferedReader(new InputStreamReader(stream,"UTF-8"))) {
            String line;
            while ((line=in.readLine())!=null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] columns = line.split("\t",-1);
                if (columns.length!=13) throw new IllegalArgumentException("Invalid DBE selection row "+line);
                Look look = new Look(columns);
                if (rows.put(look.key,look)!=null) throw new IllegalArgumentException("Duplicate look "+look.key);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot load DBE selection table",ex);
        }
        return Collections.unmodifiableMap(rows);
    }

    // The retained legendary skin now occupies the original Broly class's slot.
    // Keep its old command usable without publishing a duplicate in the roster.
    public static Look get(String key) { return ALL.get("legacy_brolyzlssj".equals(key) ? "broly" : key); }

    static Look restoredLook(String key) {
        if ("mix_bz_restricted".equals(key)) key = "legacy_brolyzssj";
        if ("mix_fit_saga_piccolo_1".equals(key)) key = "piccolo";
        if ("mix_fin_barta".equals(key)) key = "dmzdev_saga_burter_hd";
        if ("dmz_saga_ginyu".equals(key)) key = "mix_fin_ginyu";
        if ("dmz_saga_liu_xing_long".equals(key)) key = "legacy_6stars";
        return get(key);
    }
    public static Set<String> keys() { return ALL.keySet(); }
    public static boolean isVariant(String key) {
        Look look = get(key);
        return look!=null && look.variant;
    }

    public static DbeMobEntity create(String key, World world) {
        Look look = get(key);
        if (look == null) return null;
        if (look.variant) return new SelectedFighter(world,look);
        Entity e = EntityList.createEntityByName(ModVars.MOD_ID+"."+look.key,world);
        return e instanceof DbeMobEntity ? (DbeMobEntity)e : null;
    }

    static void validate() {
        for (DbeEntities.Entry entry : DbeEntities.entries()) {
            Look look = get(entry.profile.registryName);
            if (look==null || look.variant) throw new IllegalStateException("Missing base look "+entry.profile.registryName);
        }
        for (Look look : ALL.values()) if (look.variant) DbeMobEntity.MobProfiles.put(look.profile);
    }
}
