package com.dragonblockentities.client;

import com.dragonblockentities.entity.AuraStyle;
import cpw.mods.fml.common.Loader;
import java.lang.reflect.Method;
import net.minecraft.entity.player.EntityPlayer;

/** Optional NPC+DBC client bridge. Form-bound auras work without an equipped aura. */
final class CustomFlightAura {
    private static final CustomFlightAura BRIDGE = find();
    private final Method data, currentForm, aura, formDisplay, formColor, auraDisplay, type, type2D;

    private CustomFlightAura() throws ReflectiveOperationException {
        String prefix = "kamkeel.npcdbc.data.";
        Class<?> dbc = Class.forName(prefix + "dbcdata.DBCData");
        data = dbc.getMethod("get", EntityPlayer.class);
        currentForm = dbc.getMethod("getForm");
        aura = dbc.getMethod("getAura");
        formDisplay = Class.forName(prefix + "form.Form").getMethod("getDisplay");
        formColor = Class.forName(prefix + "form.FormDisplay").getMethod("getColor", String.class);
        auraDisplay = Class.forName(prefix + "aura.Aura").getMethod("getDisplay");
        Class<?> display = Class.forName(prefix + "aura.AuraDisplay");
        type = display.getMethod("getType");
        type2D = display.getMethod("getType2D");
    }

    private static CustomFlightAura find() {
        if (!Loader.isModLoaded("npcdbc")) return null;
        try { return new CustomFlightAura(); }
        catch (ReflectiveOperationException | LinkageError | SecurityException ignored) { return null; }
    }

    static AuraStyle instinct(EntityPlayer player) {
        if (BRIDGE == null) return null;
        try { return BRIDGE.resolve(player); }
        catch (ReflectiveOperationException | LinkageError ignored) { return null; }
    }

    private AuraStyle resolve(EntityPlayer player) throws ReflectiveOperationException {
        Object state = data.invoke(null, player);
        if (state == null) return null;
        // NPC+DBC selects the effective form (including fusion/overrides) before
        // falling back to the equipped aura. This also works before state 7 syncs.
        Object active = aura.invoke(state);
        if (active == null) return null;
        Object display = auraDisplay.invoke(active);
        Object flat = type2D.invoke(display);
        if (!"ui".equals(type.invoke(display)) && !"ui".equals(flat) && !"mui".equals(flat)) return null;
        Object form = currentForm.invoke(state);
        if (form != null) {
            // Some black-haired Sign forms reuse the "mui" particle set. Do
            // not key off localized names or world-specific form/aura IDs.
            int hair = (Integer)formColor.invoke(formDisplay.invoke(form), "hair");
            if (hair >= 0 && Math.max((hair >> 16) & 255, Math.max((hair >> 8) & 255, hair & 255)) < 128)
                return AuraStyle.SIGN;
        }
        return AuraStyle.ULTRA_INSTINCT;
    }
}
