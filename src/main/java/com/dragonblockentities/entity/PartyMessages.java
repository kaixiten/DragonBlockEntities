package com.dragonblockentities.entity;

import com.dragonblockentities.roster.LookCatalog;
import com.dragonblockentities.DbeText;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

/** Read the same canonical feedback on either side of the existing party channel.
 * No server language leaks into GUI notices, chat, or saved companion names. */
public final class PartyMessages {
    private PartyMessages() {}

    private static final Pattern ORDERS = Pattern.compile("已执行 (\\d+) 人(?:，另有 (\\d+) 人未能执行，请单独召回)?");
    private static final String[][] RESULTS = {
        {" 已收回","dbe.party.withdrawn"}, {" 已召唤","dbe.party.summoned"},
        {" 已召回","dbe.party.recalled"}, {" 原地待命","dbe.party.stayed"},
        {" 开始跟随","dbe.party.followed"}, {" 已离队","dbe.party.dismissed"},
        {" 已获救","dbe.party.rescued"}
    };

    /** Names from older senders must match the whole label, never a prefix. */
    private static IChatComponent name(String label) {
        LookCatalog.Look selected = LookCatalog.get(label);
        if (selected != null) return DbeText.fighter(selected.key);
        for (String id : LookCatalog.keys()) {
            if (label.equals(LookCatalog.get(id).label)) return DbeText.fighter(id);
        }
        return new ChatComponentText(label);
    }

    private static IChatComponent line(String message) {
        Matcher m = ORDERS.matcher(message);
        if (m.matches()) {
            if (m.group(2) == null) return new ChatComponentTranslation("dbe.party.accepted", m.group(1));
            return new ChatComponentTranslation("dbe.party.partial", m.group(1),m.group(2));
        }
        int split = message.indexOf('　');
        if (split > 0) {
            return name(message.substring(0,split)).appendText("  ")
                .appendSibling(DbeText.component(message.substring(split+1)));
        }
        for (String[] result : RESULTS) {
            if (message.endsWith(result[0])) {
                String who = message.substring(0,message.length()-result[0].length());
                return new ChatComponentTranslation(result[1],name(who));
            }
        }
        if (message.startsWith("command.dbeally.") || message.startsWith("dbe.party."))
            return new ChatComponentTranslation(message);
        return DbeText.component(message);
    }

    public static IChatComponent feedback(String message) {
        int split = message.indexOf('\n');
        if (split < 0) return line(message);
        IChatComponent result = new ChatComponentText("");
        for (String s : message.split("\n")) {
            if (!result.getSiblings().isEmpty()) result.appendText("\n");
            result.appendSibling(line(s));
        }
        return result;
    }
}
