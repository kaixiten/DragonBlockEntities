package com.dragonblockentities.compat;

import com.dragonblockentities.lib.DbeLog;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.FMLCommonHandler;
import noppes.npcs.entity.EntityCustomNpc;

import noppes.npcs.api.entity.ICustomNpc;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.scripted.NpcAPI;
import noppes.npcs.scripted.event.NpcEvent;

/**
 * CustomNPC+ side of the integration (only ever loaded when CustomNPC+ is installed).
 *
 * Native NPC models and combat use the CNPC model data. Only legacy scripts with arbitrary
 * external geometry use the optional npcgecko bridge.
 */
public final class CnpcEvents {

    private static boolean registered = false;

    /** Called reflectively by {@link CnpcIntegration}. */
    public static synchronized void register() {
        if (registered) return;
        registered = true;
        CnpcIntegration.install(new CnpcHooks());
        CnpcCombat.register();
        if (FMLCommonHandler.instance().getSide().isClient()) CnpcClient.register();
        if (GeckoBridge.isAvailable()) NpcAPI.EVENT_BUS.register(new CnpcEvents());
        try {
            NpcAPI.Instance().addGlobalObject("DragonBlockEntities", new CnpcScriptApi());
        } catch (RuntimeException | LinkageError t) {
            DbeLog.warn("Could not register NPC+ script API", t);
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
        if (!(npc.getMCEntity() instanceof EntityCustomNpc)) return;
        EntityCustomNpc model = (EntityCustomNpc)npc.getMCEntity();
        // Explicit selections always win. Do not replace a named quest NPC's ordinary skin.
        Class<?> type = model.modelData.getEntityClass();
        if (type == null || !type.getName().startsWith("com.goodbird.npcgecko.")) return;
        CnpcPresets.Preset preset = CnpcPresets.match(npc.getName());
        if (preset == null || preset.texture.equals(model.display.texture)) return;
        model.display.texture = preset.texture;
        GeckoBridge.apply(npc, preset.geo, preset.animation, preset.idle);
        npc.updateClient();
    }

    /** Script global: {@code DragonBlockEntities.applyPreset(npc, "goku")} etc. */
    public static final class CnpcScriptApi {

        public String[] list() {
            return com.dragonblockentities.entity.SelectedRoster.keys().toArray(new String[0]);
        }

        /** Scripted steps change the display, leaving quest stats, AI and faction on the CNPC host. */
        public boolean transform(ICustomNpc<EntityNPCInterface> npc,String order) {
            if(npc==null || !(npc.getMCEntity() instanceof EntityCustomNpc)) return false;
            EntityCustomNpc host=(EntityCustomNpc)npc.getMCEntity();
            if(host.worldObj.isRemote || !CnpcModels.startTransformation(host,order)) return false;
            npc.updateClient();
            return true;
        }

        public boolean applyPreset(ICustomNpc<EntityNPCInterface> npc, String registryName) {
            if (npc == null || !(npc.getMCEntity() instanceof EntityCustomNpc)
                    || !CnpcModels.select((EntityCustomNpc)npc.getMCEntity(), registryName)) return false;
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

        /** Persistent expression override for a native DBE appearance. "auto" returns to idle acting. */
        public boolean setExpression(ICustomNpc<EntityNPCInterface> npc, String expression) {
            if (npc == null || !(npc.getMCEntity() instanceof EntityCustomNpc) || expression == null
                    || !expression.matches("auto|talk|closed|smirk|angry|grit|hurt|surprise")) return false;
            EntityCustomNpc model = (EntityCustomNpc)npc.getMCEntity();
            if (!CnpcModels.nativeModel(model)) return false;
            if ("auto".equals(expression)) model.modelData.extra.removeTag("DbeExpression");
            else model.modelData.extra.setString("DbeExpression", expression);
            npc.updateClient();
            return true;
        }

        public boolean npcGeckoAvailable() {
            return GeckoBridge.isAvailable();
        }
    }
}
