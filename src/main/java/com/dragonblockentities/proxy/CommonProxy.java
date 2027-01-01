package com.dragonblockentities.proxy;

import com.dragonblockentities.Main;
import com.dragonblockentities.entity.DbeEntities;
import com.dragonblockentities.entity.roster.EntityRoster;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;

/** Server/common side of the mod. */
public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        com.dragonblockentities.entity.FighterForms.configure(event.getModConfigurationDirectory());
        EntityRoster.init();
        // 注意：沙盒预览实体(DbeTestEntity) **故意不注册**成 mod 实体。
        // 它只用于客户端预览；一旦注册，服务端生成它时会走 FML 的实体同步包
        // (FMLMessage$EntitySpawnMessage)，在 dev 环境会解码失败并把客户端踢出世界。
        // 预览统一走 spawnSandboxPreview()，客户端实现见 ClientProxy。
        DbeEntities.register(mod());
        com.dragonblockentities.entity.MeleePause.register();
        com.dragonblockentities.entity.Clash.register();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new com.dragonblockentities.entity.CombatActivity());
    }

    /**
     * 沙盒预览实体：只在客户端生成（服务端什么都不做）。
     * 之所以不让服务端生成：未注册的实体不会被同步给客户端，注册了又会踩 FML 同步包的坑。
     */
    public void spawnSandboxPreview(String model, String skin, float scale,
                                    double x, double y, double z, float yaw) {
        // server side: nothing to preview
    }

    public void init(FMLInitializationEvent event) {
        com.dragonblockentities.entity.PartyEvents.install();
        com.dragonblockentities.entity.ExecutionGuard.install();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new com.dragonblockentities.entity.CompanionProtection());
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new com.dragonblockentities.entity.NpcFallProtection());
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new com.dragonblockentities.entity.ThrowControl());
    }

    /** 所有 mod 加载完成（客户端用来换 NPC+ 弹幕渲染器；服务端什么都不做）。 */
    public void loadComplete() {
    }

    public void postInit(FMLPostInitializationEvent event) {
        com.dragonblockentities.compat.CnpcIntegration.init();
    }

    public void serverLoad(FMLServerStartingEvent event) {
        com.dragonblockentities.command.DbeCommands.register(event);
    }

    public Main mod() {
        return Main.instance;
    }
}
