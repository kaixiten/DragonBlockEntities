package com.dragonblockentities.entity;

import com.dragonblockentities.roster.LookCatalog;
import com.dragonblockentities.roster.LegacyLookMapping;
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

        Look(LookCatalog.Look data) {
            key = data.key;
            geometry = data.geometry;
            label = data.label;
            scale = new float[]{data.scale};
            width = data.width;
            height = data.height;
            aura = AuraStyle.valueOf(data.aura);
            variant = data.variant;
            fightingStyle = FightingStyle.valueOf(data.style);
            if (!variant) {
                profile = null; // original classes retain their stats and special moves
                return;
            }
            int color = data.color;
            FightingStyle style = fightingStyle;
            int[] extra = label.startsWith("布罗利") ? new int[]{2,32}
                : style == FightingStyle.CONTROL ? new int[]{13,2} : new int[0];
            int[] hues = {0xFFFFFF,0x82BDFF,0x149DFF,0xEC4098,0xFB5747,0xAF64F2,0x70ED66,0xFFCD36,0xFFFFFF};
            profile = style.equip(MobProfile.of(key,key).size(width,height)
                .scale(scale).stats(data.health,data.baseAttack,3)
                .experience(80).alignment(100).aggressive(true).teleport(true)
                .attacks(new byte[]{3,5,1},new byte[]{(byte)color,(byte)color,(byte)color})
                .aura(hues[color]), color, extra).build();
        }
    }

    private static final Map<String,Look> ALL = read();

    private static Map<String,Look> read() {
        Map<String,Look> rows = new LinkedHashMap<>();
        for (String key : LookCatalog.keys()) rows.put(key, new Look(LookCatalog.get(key)));
        return Collections.unmodifiableMap(rows);
    }

    public static Look get(String key) { return ALL.get(LegacyLookMapping.command(key)); }

    static Look restoredLook(String key) { return ALL.get(LegacyLookMapping.saved(key)); }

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
