package com.dragonblockentities.compat;

import java.util.HashMap;
import java.util.Map;

import com.dragonblockentities.lib.ModVars;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.Loader;

import noppes.npcs.api.entity.ICustomNpc;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.scripted.NpcAPI;
import noppes.npcs.scripted.event.NpcEvent;

/**
 * CustomNPC+ side of the integration (only ever loaded when CustomNPC+ is installed).
 *
 * <p>When an NPC is named after a character we know, we point its model / animation file / idle
 * animation at our assets through the npcgecko addon (if present) and set its skin to our texture.
 * The NPC itself only has to use CustomNPC+'s "CustomNPC GeoModel" model type once.</p>
 */
public final class CnpcEvents {

    private static final Map<String, String> APPLIED = new HashMap<String, String>();
    private static boolean registered = false;

    /** Called reflectively by {@link CnpcIntegration}. */
    public static synchronized void register() {
        if (registered) return;
        registered = true;
        NpcAPI.EVENT_BUS.register(new CnpcEvents());
        try {
            NpcAPI.Instance().addGlobalObject("DragonBlockEntities", new CnpcScriptApi());
        } catch (Throwable t) {
            System.err.println("[" + ModVars.MOD_ID + "] could not register script API: " + t);
        }
        com.dragonblockentities.lib.DbeLog.info("CustomNPC+ integration active (npcgecko="
            + GeckoBridge.isAvailable() + ")");
    }

    @SubscribeEvent
    public void onNpcInit(NpcEvent.InitEvent event) {
        apply(event.getNpc());
    }

    @SubscribeEvent
    public void onNpcUpdate(NpcEvent.UpdateEvent event) {
        apply(event.getNpc());
    }

    private void apply(ICustomNpc<EntityNPCInterface> npc) {
        if (npc == null) return;
        String name = npc.getName();
        CnpcPresets.Preset preset = CnpcPresets.match(name);
        if (preset == null) return;

        String uuid = npc.getMCEntity().getUniqueID().toString();
        if (preset.registryName.equals(APPLIED.get(uuid))) return;
        APPLIED.put(uuid, preset.registryName);

        try {
            npc.getMCEntity().display.texture = preset.texture;
            npc.updateClient();
        } catch (Throwable t) {
            System.err.println("[" + ModVars.MOD_ID + "] could not set NPC texture: " + t);
        }
        GeckoBridge.apply(npc, preset.geo, preset.animation, preset.idle);
    }

    /** Script global: {@code DragonBlockEntities.applyPreset(npc, "goku2")} etc. */
    public static final class CnpcScriptApi {

        public String[] list() {
            java.util.List<CnpcPresets.Preset> presets = CnpcPresets.list();
            String[] out = new String[presets.size()];
            for (int i = 0; i < out.length; i++) out[i] = presets.get(i).registryName;
            return out;
        }

        public boolean applyPreset(ICustomNpc<EntityNPCInterface> npc, String registryName) {
            CnpcPresets.Preset p = CnpcPresets.byRegistryName(registryName);
            if (p == null || npc == null) return false;
            npc.getMCEntity().display.texture = p.texture;
            GeckoBridge.apply(npc, p.geo, p.animation, p.idle);
            npc.updateClient();
            return true;
        }

        public boolean applyByName(ICustomNpc<EntityNPCInterface> npc) {
            CnpcPresets.Preset p = CnpcPresets.match(npc == null ? null : npc.getName());
            if (p == null) return false;
            return applyPreset(npc, p.registryName);
        }

        public boolean setModel(ICustomNpc<EntityNPCInterface> npc, String geo) {
            if (npc == null) return false;
            GeckoBridge.apply(npc, geo, "", "");
            return true;
        }

        public boolean setTexture(ICustomNpc<EntityNPCInterface> npc, String texture) {
            if (npc == null) return false;
            npc.getMCEntity().display.texture = texture;
            npc.updateClient();
            return true;
        }

        public boolean npcGeckoAvailable() {
            return GeckoBridge.isAvailable();
        }
    }
}
