package com.dragonblockentities.proxy;

import com.dragonblockentities.client.DbeRenderers;
import com.dragonblockentities.client.RigData;
import com.dragonblockentities.client.SelfTest;
import com.dragonblockentities.client.ThrowOrbit;
import com.dragonblockentities.client.DbeSpiritMoteRenderer;
import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

/** Client side of the mod. */
public class ClientProxy extends CommonProxy {

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        super.preInit(event);
        DbeRenderers.register();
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
        // warm the rig map so the first render frame does not stall
        com.dragonblockentities.lib.DbeLog.info("rig entries: " + RigData.size());
        SelfTest.maybeInstall();
        // 卡片测试运行器：/dbecard 命令 + DBE_CARDS 自动模式
        com.dragonblockentities.testcard.CardRunner.install();
        com.dragonblockentities.testcard.CardRunner.bootstrapAuto(
            net.minecraft.client.Minecraft.getMinecraft());
        MinecraftForge.EVENT_BUS.register(new DbeSpiritMoteRenderer());
        ThrowOrbit orbit = new ThrowOrbit();
        MinecraftForge.EVENT_BUS.register(orbit);
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(orbit);
    }
}
