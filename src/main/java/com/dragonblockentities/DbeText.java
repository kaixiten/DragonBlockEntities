package com.dragonblockentities;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.StatCollector;

/**
 * Only stable identifiers live in this map. Actual text always comes from
 * Minecraft's active language, including any resource pack overrides. Never
 * feed a translated value into a story gate, combat rule or saved identifier.
 */
public final class DbeText {
    private DbeText() {}

    private static final String FIGHTER = "dbe.fighter.";
    private static final Map<String,String> FIGHTER_NAMES = new HashMap<>();
    private static final Map<String,String> KEYS = new HashMap<>();
    static {
        try (InputStream stream = DbeText.class.getResourceAsStream("/assets/dragonblockentities/display-keys.tsv")) {
            if (stream == null) throw new IOException("Missing display-keys.tsv");
            BufferedReader in = new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8));
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                int i = line.indexOf('\t');
                if (i <= 0) throw new IllegalArgumentException("Invalid DBE display key " + line);
                String name = line.substring(0, i), key = line.substring(i + 1);
                if (KEYS.put(name, key) != null) throw new IllegalArgumentException("Duplicate DBE display key " + name);
                if (key.startsWith(FIGHTER) && FIGHTER_NAMES.put(key.substring(FIGHTER.length()), name) != null)
                    throw new IllegalArgumentException("Duplicate DBE fighter ID " + key);
            }
        } catch (IOException ex) {
            System.err.println("[DBE] Cannot read display keys: " + ex);
        }
    }

    /** Canonical legacy token for saves and messages. Never read the active language here. */
    public static String fighterName(String id) { return FIGHTER_NAMES.get(id); }

    public static String key(String canonical) { return KEYS.getOrDefault(canonical,canonical); }

    public static String tr(String key) { return StatCollector.translateToLocal(key); }

    public static String tr(String key,Object... args) {
        return StatCollector.translateToLocalFormatted(key,args);
    }

    public static String text(String canonical) {
        String id = KEYS.get(canonical);
        return id == null ? canonical : tr(id);
    }

    public static String look(String id) {
        String key = "dbe.look." + id;
        return StatCollector.canTranslate(key) ? tr(key) : id;
    }

    // For network chat, keep the component untranslated all the way to the recipient.
    public static IChatComponent component(String canonical) {
        String key = KEYS.get(canonical);
        return key == null ? new ChatComponentText(canonical) : new ChatComponentTranslation(key);
    }

    public static IChatComponent fighter(String id) {
        return new ChatComponentTranslation("dbe.look." + id);
    }
}
