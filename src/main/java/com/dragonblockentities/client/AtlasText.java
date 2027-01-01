package com.dragonblockentities.client;

import com.dragonblockentities.DbeText;
import com.dragonblockentities.entity.PartyMessages;
import net.minecraft.client.Minecraft;
import net.minecraft.util.StatCollector;

import static com.dragonblockentities.DbeText.text;
import static com.dragonblockentities.DbeText.tr;

/** Presentation of catalog tokens, localized separately from combat and story data. */
public final class AtlasText {
    private AtlasText() {}
    private static int revision;
    public static void resourceReloaded() { revision++; }
    public static int revision() { return revision; }

    private static String language() {
        Minecraft mc = Minecraft.getMinecraft();
        return mc != null && mc.gameSettings != null && mc.gameSettings.language != null
                ? mc.gameSettings.language : "en_US";
    }
    static boolean chinese() { return "zh_CN".equals(language()); }
    static boolean spanish() { return language().startsWith("es_"); }

    public static String compact(String value) {
        if (chinese()) return value;
        return value.replace(tr("dbe.form.super_saiyan_blue"),"SSB")
                .replace(tr("dbe.form.super_saiyan_god"),"SSG")
                .replace(tr("dbe.form.super_saiyan"),"SSJ")
                .replace(tr("dbe.form.ultra_instinct"),"UI")
                .replace("Dragon Ball ","DB ");
    }

    // Period, costume, form and variant number are independent selectors.
    static String translated(String phrase) {
        String key = DbeText.key(phrase);
        if (!phrase.equals(key)) return tr(key);
        StringBuilder out = new StringBuilder();
        for (String token : phrase.split(" ")) {
            if (token.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            if (token.startsWith("款") && token.length() > 1 && Character.isDigit(token.charAt(1)))
                out.append(tr("dbe.ui.style",token.substring(1)));
            else out.append(text(token));
        }
        return out.toString();
    }

    static String partyMessage(String message) {
        return PartyMessages.feedback(message).getUnformattedText();
    }

    static String title(String id) { return DbeText.look(id); }

    static String storyTitle(String title,String fighter) {
        // Preserve matching story titles in Chinese packs. DBE supplies its
        // own fallback for imported chapters and untranslated regional variants.
        if (chinese() && title.startsWith("dbc.") && StatCollector.canTranslate(title))
            return tr(title);
        String localized = text(title);
        return localized.isEmpty() || localized.startsWith("dbc.")
                ? tr("dbe.recruit.battle",text(fighter)) : localized;
    }

    static String lockedForms(String lines) {
        StringBuilder result = new StringBuilder();
        for (String line : lines.split("\n")) {
            if (line.isEmpty()) continue;
            String[] parts = line.split(" · 通关",2);
            result.append("\n§e").append(parts.length == 2
                    ? tr("dbe.recruit.locked",text(parts[0]),text(parts[1])) : text(line));
        }
        return result.toString();
    }

    static String reference(String source) {
        int split = source.lastIndexOf(" × ");
        return split < 0 ? text(source) : text(source.substring(0,split)) + source.substring(split);
    }

    // The right-hand command and the left-hand activity have different grammar.
    static String activity(String state) {
        if ("跟随".equals(state)) return tr("dbe.party.following");
        if ("待命".equals(state)) return tr("dbe.party.waiting");
        return text(state);
    }
}
