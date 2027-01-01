package com.dragonblockentities.internal.gecko.resource;

import com.dragonblockentities.internal.gecko.file.AnimationFile;
import com.dragonblockentities.internal.gecko.file.AnimationLibrary;
import com.dragonblockentities.internal.gecko.file.GeoModelLoader;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.molang.MolangRegistrar;
import com.dragonblockentities.lib.DbeLog;
import com.dragonblockentities.lib.ModVars;
import com.dragonblockentities.model.ModelAssets;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

/**
 * Client-thread cache. Keep the standard resource manager in charge of pack
 * precedence. Never enumerate another mod's files, worlds or entity list.
 */
public final class GeckoLibCache {
    private static final GeckoLibCache INSTANCE = new GeckoLibCache();
    private final Map<ResourceLocation, GeoModel> models = new HashMap<>();
    private final Map<ResourceLocation, AnimationFile> animations = new HashMap<>();
    private final AnimationLibrary library = new AnimationLibrary();
    private IResourceManager resources;

    private GeckoLibCache() {}
    public static GeckoLibCache getInstance() { return INSTANCE; }

    public void reload(IResourceManager manager) {
        resources = manager;
        models.clear();
        animations.clear();
        library.clear();
        MolangRegistrar.getParser().clear();
        // Warm the atlas's initial entry and the shared variant idle at pack
        // reload, off the first visible frame. All other rigs and clips stay lazy.
        if (manager != null) {
            model(ModelAssets.packagedGeometry("goku"));
            warmIdle(ModelAssets.packagedAnimation("goku"));
            warmIdle(new ResourceLocation(ModVars.MOD_ID, "animations/selected.animation.json"));
        }
    }

    private void warmIdle(ResourceLocation location) {
        AnimationFile bank = animation(location);
        if (bank != null) bank.getAnimation("idle");
    }

    public void clearOverrides() {
        models.keySet().removeIf(GeckoLibCache::custom);
        animations.keySet().removeIf(GeckoLibCache::custom);
    }

    private static boolean custom(ResourceLocation key) {
        return "custom".equals(key.getResourceDomain());
    }

    private InputStream open(ResourceLocation key, boolean animation) throws IOException {
        if (custom(key)) {
            // The command accepts model names. Never resolve an absolute path
            // or a symlink out of the two hot-swap folders.
            Path directory = Paths.get(animation ? "animations" : "models").toRealPath();
            String name = key.getResourcePath();
            if (!name.endsWith(animation ? ".animation.json" : ".geo.json"))
                throw new IOException("Invalid model extension");
            Path file = directory.resolve(name).normalize();
            if (!file.startsWith(directory) || !file.toRealPath().startsWith(directory))
                throw new IOException("Outside the model directory");
            return Files.newInputStream(file);
        }
        if (resources == null) resources = Minecraft.getMinecraft().getResourceManager();
        return resources.getResource(key).getInputStream();
    }

    private interface Decoder<T> {
        T decode(InputStream stream) throws IOException;
    }

    /** A bad pack override can fall back to our JAR, even if the pack manager
     *  would otherwise select the same broken file again. Never use arbitrary
     *  resource names for a raw class path lookup. */
    private <T> T load(ResourceLocation key, boolean bank, Decoder<T> decode) {
        try (InputStream in = open(key, bank)) {
            return decode.decode(in);
        } catch (IOException | RuntimeException problem) {
            DbeLog.warn("Unable to load " + (bank ? "animation bank " : "model ") + key, problem);
        }
        String path = key.getResourcePath();
        if (!ModVars.MOD_ID.equals(key.getResourceDomain()) || !path.startsWith(bank ? "animations/" : "geo/")
                || path.contains("..") || path.contains("\\") || !path.endsWith(bank ? ".animation.json" : ".geo.json"))
            return null;
        try (InputStream bytes = GeckoLibCache.class.getResourceAsStream("/assets/" + ModVars.MOD_ID + "/" + path)) {
            if (bytes == null) return null;
            return decode.decode(bytes);
        } catch (IOException | RuntimeException invalid) {
            DbeLog.warn("Invalid bundled DBE resource " + key, invalid);
            return null;
        }
    }

    private static String overrideName(ResourceLocation key, String suffix) {
        String path = key.getResourcePath();
        if (!custom(key) || !path.endsWith(suffix) || path.length() <= suffix.length()
                || path.contains("..") || path.contains("/") || path.contains("\\") || path.contains(":")) return null;
        return path.substring(0, path.length() - suffix.length());
    }

    public GeoModel model(ResourceLocation key) {
        GeoModel result = models.get(key);
        if (result != null || models.containsKey(key)) return result;
        result = load(key, false, in -> GeoModelLoader.read(
                new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), key.getResourceDomain()));
        if (result == null) {
            String name = overrideName(key, ".geo.json");
            if (name != null) result = model(ModelAssets.packagedGeometry(name));
        }
        models.put(key, result);
        return result;
    }

    public AnimationFile animation(ResourceLocation key) {
        AnimationFile result = animations.get(key);
        if (result != null || animations.containsKey(key)) return result;
        result = load(key, true, in -> ModVars.MOD_ID.equals(key.getResourceDomain())
                ? library.read(key.getResourcePath(), in) : new AnimationFile(in));
        if (result == null) {
            String name = overrideName(key, ".animation.json");
            if (name != null) result = animation(ModelAssets.packagedAnimation(name));
        }
        animations.put(key, result);
        return result;
    }
}
