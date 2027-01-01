package com.dragonblockentities.internal.gecko.file;

import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.molang.MolangRegistrar;
import com.dragonblockentities.internal.gecko.util.json.JsonAnimationUtils;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Each named clip is compiled on demand. Playback policy lives in the controller's copy. */
public final class AnimationFile {
    private final Map<String, Clip> clips;

    public AnimationFile(InputStream input) {
        this(new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8)));
    }

    /** Custom files and resource packs retain the original, permissive Gson format. */
    public AnimationFile(Reader input) {
        JsonObject root = new JsonParser().parse(input).getAsJsonObject();
        JsonObject animations = root.getAsJsonObject("animations");
        if (animations == null) throw new JsonParseException("Missing animations");
        clips = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : animations.entrySet())
            clips.put(entry.getKey(), new Clip(entry.getValue()));
    }

    AnimationFile(Map<String, Clip> entries) {
        clips = entries;
    }

    static final class Clip {
        private String source;
        private JsonElement raw;
        private Animation animation;

        Clip(String source) { this.source = source; }
        Clip(JsonElement raw) { this.raw = raw; }

        Animation get(String name) {
            if (raw == null && source == null) return animation;
            try {
                if (source != null) raw = new JsonParser().parse(source);
                animation = JsonAnimationUtils.deserializeJsonToAnimation(
                        new AbstractMap.SimpleImmutableEntry<>(name, raw), MolangRegistrar.getParser());
            } catch (RuntimeException invalid) {
                com.dragonblockentities.lib.DbeLog.warn("Invalid animation " + name, invalid);
            } finally {
                // Drop both success and failure inputs. Reload permits a fresh try.
                source = null;
                raw = null;
            }
            return animation;
        }
    }

    public Animation getAnimation(String name) {
        Clip clip = clips.get(name);
        return clip == null ? null : clip.get(name);
    }

    public Collection<Animation> getAllAnimations() {
        List<Animation> result = new ArrayList<>(clips.size());
        for (String name : clips.keySet()) {
            Animation clip = getAnimation(name);
            if (clip != null) result.add(clip);
        }
        return Collections.unmodifiableList(result);
    }
}
