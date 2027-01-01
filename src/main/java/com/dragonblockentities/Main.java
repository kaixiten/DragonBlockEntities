package com.dragonblockentities;

import com.dragonblockentities.lib.ModVars;
import com.dragonblockentities.proxy.CommonProxy;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Mod.EventHandler;
import cpw.mods.fml.common.Mod.Instance;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;

/**
 * Dragon Block Entities - Dragon Ball mobs with GeckoLib (Bedrock) animations and skills.
 *
 * <p>Content is renovated from "Ninjin Entities" (Hedaox, GPL-3). The render/animation layer is
 * an internal adaptation of GeckoLib-Unofficial for 1.7.10; the combat/stat layer is Dragon Block C.</p>
 */
@Mod(
    modid = ModVars.MOD_ID,
    name = ModVars.MOD_NAME,
    version = ModVars.MOD_VERSION,
    // Custom Mealery reads EnumRarity via the 1.7.10 Gson adapter. Let it
    // finish before Avaritia adds COSMIC without a matching enum field.
    dependencies = "required-after:jinryuudragonblockc;after:customnpcs;after:custommealery;before:Avaritia")
public class Main {

    @Instance(ModVars.MOD_ID)
    public static Main instance;

    @SidedProxy(
        clientSide = "com.dragonblockentities.proxy.ClientProxy",
        serverSide = "com.dragonblockentities.proxy.ServerProxy")
    public static CommonProxy proxy;


    @EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }

    @EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    @EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }

    @EventHandler
    public void serverLoad(FMLServerStartingEvent event) {
        proxy.serverLoad(event);
    }
}
