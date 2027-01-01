package com.dragonblockentities.model;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;

import com.dragonblockentities.roster.LookCatalog;
import com.dragonblockentities.lib.ModVars;
import net.minecraft.util.ResourceLocation;

/**
 * Where the mod looks for model / skin names.
 *
 * <p>Two sources are merged:</p>
 * <ol>
 *   <li>{@code assets/dragonblockentities/models.txt} and {@code skins.txt} - plain lists shipped in
 *       the jar, checked against the public roster at build time;</li>
 *   <li>the live folders in the game directory ({@code models/}, {@code textures/}, {@code animations/}),
 *       so a new {@code .geo.json} + {@code .animation.json} can be tested without repacking
 *       anything.</li>
 * </ol>
 */
public final class ModelAssets {

    private ModelAssets() {}

    // A single bounded cache for all render and gallery paths. Cache only
    // file existence. Texture/model contents remain owned by the resource loader.
    private static final int MAX_OVERRIDE_KEYS = 1024;
    private static final long OVERRIDE_WINDOW_NS = 500_000_000L;
    private static final Map<String, Boolean> GEOMETRY_OVERRIDES = new HashMap<>();
    private static final Map<String, Boolean> ANIMATION_OVERRIDES = new HashMap<>();
    private static long windowStart = System.nanoTime();

    /** Called by the client after resource reload and when leaving a world. */
    public static synchronized void clearOverrideCache() {
        GEOMETRY_OVERRIDES.clear();
        ANIMATION_OVERRIDES.clear();
        windowStart = System.nanoTime();
    }

    private static synchronized boolean overrideExists(String key, boolean animation) {
        long elapsed = System.nanoTime() - windowStart;
        if (elapsed < 0 || elapsed >= OVERRIDE_WINDOW_NS) clearOverrideCache();
        Map<String, Boolean> entries = animation ? ANIMATION_OVERRIDES : GEOMETRY_OVERRIDES;
        Boolean result = entries.get(key);
        if (result != null) return result;
        try {
            File file = animation ? new File("animations", key + ".animation.json")
                                  : new File("models", key + ".geo.json");
            boolean found = file.exists();
            // Preserve hot entries on overflow. One-off sandbox names bypass the cache.
            if (entries.size() < MAX_OVERRIDE_KEYS && key != null && key.length() <= 256)
                entries.put(key, found);
            return found;
        } catch (SecurityException denied) {
            return false;
        }
    }

    // Only the roster and the two classpath lists are fixed for the life of the mod.
    // Keep commands independent of the client-side render paths below.
    private static final class Catalog {
        static final SortedSet<String> MODELS = packagedKeys("models.txt");
        static final SortedSet<String> SKINS = packagedKeys("skins.txt");
    }

    private static SortedSet<String> packagedKeys(String file) {
        SortedSet<String> keys = new TreeSet<>();
        for (String key : LookCatalog.keys()) if (LookCatalog.isVariant(key)) keys.add(key);
        String path = "/assets/" + ModVars.MOD_ID + "/" + file;
        try (InputStream stream = ModelAssets.class.getResourceAsStream(path)) {
            if (stream != null) {
                BufferedReader lines = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                for (String line; (line = lines.readLine()) != null;) {
                    String key = line.trim();
                    if (!key.isEmpty() && !key.startsWith("#")) keys.add(key);
                }
            }
        } catch (IOException | SecurityException unavailable) {
            // Keep roster variants available if the optional text list is unavailable.
        }
        return Collections.unmodifiableSortedSet(keys);
    }

    private static List<String> withLocalKeys(SortedSet<String> packaged, String folder, String suffix) {
        List<String> keys = new ArrayList<>(packaged);
        try {
            String[] names = new File(folder).list();
            if (names == null) return keys;
            for (String name : names) {
                if (!name.endsWith(suffix)) continue;
                String key = name.substring(0, name.length() - suffix.length());
                if (!packaged.contains(key)) keys.add(key);
            }
        } catch (SecurityException denied) {
            return keys;
        }
        if (keys.size() != packaged.size()) Collections.sort(keys);
        return keys;
    }

    public static List<String> modelKeys() {
        return withLocalKeys(Catalog.MODELS, "models", ".geo.json");
    }

    public static List<String> skinKeys() {
        return withLocalKeys(Catalog.SKINS, "textures", ".png");
    }

    public static boolean hasModel(String key) {
        return key != null && (Catalog.MODELS.contains(key) || modelKeys().contains(key));
    }

    // Immutable identifiers only. Never retain model contents, arbitrary custom
    // names or the outcome of a dynamic override lookup in the stock tables.
    private static final class Locations {
        static final Locations GEOMETRY = new Locations("geo/", ".geo.json");
        static final Locations ANIMATIONS = new Locations("animations/", ".animation.json");
        static final Locations SKINS = new Locations("textures/entity/", ".png");

        static {
            for (String key : LookCatalog.keys()) {
                GEOMETRY.add(LookCatalog.get(key).geometry);
                ANIMATIONS.add(animationKey(key));
                SKINS.add(key);
            }
        }

        private final Map<String, ResourceLocation> byKey = new HashMap<>();
        private final String folder, suffix;

        private Locations(String folder, String suffix) {
            this.folder = folder;
            this.suffix = suffix;
        }

        private void add(String key) {
            byKey.computeIfAbsent(key, this::create);
        }

        private ResourceLocation create(String key) {
            return new ResourceLocation(ModVars.MOD_ID, folder + key + suffix);
        }

        ResourceLocation get(String key) {
            ResourceLocation known = byKey.get(key);
            return known == null ? create(key) : known;
        }
    }

    /** True when the key refers to a file in the GeckoLib hot-swap folder (game dir/models). */
    public static boolean isHotSwap(String key) {
        return overrideExists(key, false);
    }

    /** Geometry location: hot-swap folder first, then the mod's own assets. */
    public static ResourceLocation geoLocation(String key) {
        if (isHotSwap(key)) return new ResourceLocation("custom", key + ".geo.json");
        return packagedGeometry(key);
    }

    public static ResourceLocation packagedGeometry(String key) {
        LookCatalog.Look look = LookCatalog.get(key);
        return Locations.GEOMETRY.get(look == null ? key : look.geometry);
    }

    /** Animation location: hot-swap folder first, then the mod's own assets. */
    public static ResourceLocation animationLocation(String key) {
        if (overrideExists(key, true)) {
            return new ResourceLocation("custom", key + ".animation.json");
        }
        return packagedAnimation(key);
    }

    public static ResourceLocation packagedAnimation(String key) {
        return Locations.ANIMATIONS.get(animationKey(key));
    }

    private static String animationKey(String key) {
        if ("bardock_xv".equals(key) || "bardock_xv_ssj".equals(key)) return "bardock_xv";
        return LookCatalog.get(key) != null ? "selected" : key;
    }

    /** Textures owned by other mods are used verbatim ("modid:path/x.png"). */
    public static String resolveSkinPath(String skinKey) {
        LookCatalog.Look look = LookCatalog.get(skinKey);
        if (look != null && look.externalSkin != null) return look.externalSkin;
        return skinKey.indexOf(':') >= 0 ? skinKey : ModVars.MOD_ID + ":textures/entity/" + skinKey + ".png";
    }

    public static ResourceLocation skin(String skinKey) {
        LookCatalog.Look look = LookCatalog.get(skinKey);
        if (look != null && look.externalSkin != null) skinKey = look.externalSkin;
        int split = skinKey.indexOf(':');
        if (split < 0) return Locations.SKINS.get(skinKey);
        return new ResourceLocation(skinKey.substring(0, split), skinKey.substring(split + 1));
    }
}
