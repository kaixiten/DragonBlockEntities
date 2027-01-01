package com.dragonblockentities.proxy;

import com.dragonblockentities.client.ClientFighterEffects;
import com.dragonblockentities.client.DbeRenderers;
import com.dragonblockentities.presentation.FighterEffects;
import com.dragonblockentities.client.HakaiCamera;
import com.dragonblockentities.client.TitanHakai;
import com.dragonblockentities.client.RigData;
import com.dragonblockentities.client.ThrowOrbit;
import com.dragonblockentities.client.DbeSpiritMoteRenderer;
import com.dragonblockentities.internal.gecko.resource.GeckoLibCache;
import com.dragonblockentities.model.ModelAssets;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

/** Client side of the mod. */
public class ClientProxy extends CommonProxy implements IResourceManagerReloadListener {

    @Override
    public void onResourceManagerReload(IResourceManager resources) {
        GeckoLibCache.getInstance().reload(resources);
        com.dragonblockentities.client.AtlasText.resourceReloaded();
        ModelAssets.clearOverrideCache();
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world.isRemote) {
            GeckoLibCache.getInstance().clearOverrides();
            ModelAssets.clearOverrideCache();
        }
    }

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        FighterEffects.install(new ClientFighterEffects());
        super.preInit(event);
        DbeRenderers.register();
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(new com.dragonblockentities.client.FlightTrack());
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(new com.dragonblockentities.client.SkinTexture.Frames());
    }

    /** 沙盒预览：在**客户端世界**生成实体，完全不走网络同步 */
    @Override
    public void spawnSandboxPreview(String model, String skin, float scale,
                                    double x, double y, double z, float yaw) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null) {
            return;
        }
        com.dragonblockentities.entity.DbeTestEntity mob =
            new com.dragonblockentities.entity.DbeTestEntity(mc.theWorld);
        mob.setPosition(x, y, z);
        mob.rotationYaw = yaw;
        mob.setSandbox(model, skin, scale);
        mc.theWorld.spawnEntityInWorld(mob);
    }

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        MinecraftForge.EVENT_BUS.register(this);
        IResourceManager resources = net.minecraft.client.Minecraft.getMinecraft().getResourceManager();
        if (resources instanceof IReloadableResourceManager) {
            ((IReloadableResourceManager) resources).registerReloadListener(this);
        }
        com.dragonblockentities.client.GuiFighterAtlas.register();
        // warm the rig map so the first render frame does not stall
        com.dragonblockentities.lib.DbeLog.info("rig entries: " + RigData.size());
        MinecraftForge.EVENT_BUS.register(new DbeSpiritMoteRenderer());
        com.dragonblockentities.client.PlayerFlightAura.register();
        MinecraftForge.EVENT_BUS.register(new com.dragonblockentities.client.FormEffects());
        com.dragonblockentities.client.CounterHud counter = new com.dragonblockentities.client.CounterHud();
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(counter);
        ThrowOrbit orbit = new ThrowOrbit();
        MinecraftForge.EVENT_BUS.register(orbit);
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(orbit);
        HakaiCamera hakai = new HakaiCamera();
        MinecraftForge.EVENT_BUS.register(hakai);
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(hakai);
        if (cpw.mods.fml.common.Loader.isModLoaded("thetitans")) {
            TitanHakai giants = new TitanHakai();
            MinecraftForge.EVENT_BUS.register(giants);
            cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(giants);
        }
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(new com.dragonblockentities.client.MeleeInput());
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(new com.dragonblockentities.client.DbcPalmFx());
    }
}
