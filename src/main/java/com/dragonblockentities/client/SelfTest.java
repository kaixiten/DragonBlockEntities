package com.dragonblockentities.client;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.DbeEntities;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;

/**
 * Automated client side visual QA.
 *
 * <p>Activated by the marker file {@code run/dbe.selftest} (or -Ddbe.selftest=true). It boots a
 * flat superflat world, spawns every registered mob in front of the player one after another,
 * takes a screenshot for each, prints the outcome and quits the client. This is how the model /
 * animation pipeline is verified without a human watching the screen.</p>
 */
public final class SelfTest {

    private static boolean enabled = false;
    private static boolean active = false;

    private int phase = 0;
    private int timer = 0;
    private int index = 0;
    private int shot = 0;
    private int shotCounter = 0;
    private boolean sandboxMode = false;
    private final List<String> sandboxModels = new ArrayList<String>();
    private final List<DbeEntities.Entry> queue = new ArrayList<DbeEntities.Entry>();
    private Entity spawned = null;
    private final List<String> report = new ArrayList<String>();

    public static void maybeInstall() {
        File dir = Minecraft.getMinecraft().mcDataDir;
        File flag = new File(dir, "dbe.selftest");
        if (!flag.exists() && dir.getParentFile() != null) flag = new File(dir.getParentFile(), "dbe.selftest");
        boolean byProp = "true".equalsIgnoreCase(System.getProperty("dbe.selftest"));
        if (!flag.exists() && !byProp) return;
        enabled = true;
        SelfTest instance = new SelfTest();
        FMLCommonHandler.instance().bus().register(instance);
        System.out.println("[dbe-selftest] installed (flag=" + flag.getAbsolutePath() + ")");
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!enabled || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        try {
            // the DBC/JRMCore tutorial screens keep reopening: force them away every tick
            if (mc.theWorld != null && mc.currentScreen != null) { mc.displayGuiScreen(null); return; }
            tick(mc);
        } catch (Throwable t) {
            System.out.println("[dbe-selftest] FAILED: " + t);
            t.printStackTrace();
            finish(mc);
        }
    }

    private void tick(Minecraft mc) {
        switch (phase) {
            case 0: // wait for the client to be ready, then boot a world
                if (mc.theWorld != null) { phase = 1; return; }
                if (mc.currentScreen != null) {
                    System.out.println("[dbe-selftest] booting superflat world");
                    mc.launchIntegratedServer("dbe_selftest", "dbe_selftest", new WorldSettings(0L, WorldSettings.GameType.CREATIVE, false, false, WorldType.FLAT));
                    phase = 1;
                }
                return;
            case 1: // wait for the world + player
                if (mc.theWorld == null || mc.thePlayer == null) return;
                if (mc.currentScreen != null) { mc.displayGuiScreen(null); return; }
                mc.theWorld.setWorldTime(6000L);
                mc.theWorld.getWorldInfo().setRaining(false);
                queue.clear();
                java.util.List<String> previewModels = readModelList(mc);
                if (previewModels != null && !previewModels.isEmpty()) {
                    sandboxMode = true;
                    sandboxModels.clear();
                    sandboxModels.addAll(previewModels);
                    phase = 2;
                    timer = 40;
                    return;
                }
                String filter = readFilter(mc);
                for (DbeEntities.Entry e : DbeEntities.entries()) {
                    if (filter == null || filter.contains(e.profile.registryName)) queue.add(e);
                }
                if (queue.isEmpty()) { System.out.println("[dbe-selftest] roster is empty!"); finish(mc); return; }
                // park the player in a clear spot and aim the camera down the +Z axis
                double px = Math.floor(mc.thePlayer.posX) + 0.5D;
                double pz = Math.floor(mc.thePlayer.posZ) + 0.5D;
                int top = mc.theWorld.getTopSolidOrLiquidBlock((int) px, (int) pz);
                mc.thePlayer.setPositionAndUpdate(px, top + 1, pz);
                mc.thePlayer.rotationYaw = 0.0F;
                mc.thePlayer.rotationPitch = 8.0F;
                mc.thePlayer.motionX = mc.thePlayer.motionY = mc.thePlayer.motionZ = 0.0D;
                phase = 2;
                timer = 40;
                return;
            case 2: // spawn next mob, wait, screenshot
                if (mc.thePlayer == null || mc.theWorld == null) return;
                if (timer-- > 0) return;
                if (spawned != null) {
                    // keep the mob calm and in place so the screenshots show the idle pose
                    if (spawned instanceof DbeMobEntity) {
                        DbeMobEntity m = (DbeMobEntity) spawned;
                        m.angerLevel = 0;
                        m.setAttackTarget(null);
                        m.motionX = m.motionY = m.motionZ = 0.0D;
                    }
                    if (shot == 1 && spawned instanceof DbeMobEntity) {
                        DbeMobEntity m = (DbeMobEntity) spawned;
                        m.skillExecutor().triggerPowerUp();
                        shot = 2;
                        timer = 75; // let the power-up behaviour finish
                        return;
                    }
                    String path = shoot(mc, shotCounter++);
                    report.add(index + " " + spawned.getClass().getSimpleName() + " frame" + shot + " -> " + path);
                    shot++;
                    if (shot < 2) { timer = 25; return; }
                    spawned.setDead();
                    spawned = null;
                    shot = 0;
                    index++;
                    timer = 10;
                    return;
                }
                if (sandboxMode) {
                    if (index >= sandboxModels.size()) { phase = 3; timer = 20; return; }
                    Entity mob = new com.dragonblockentities.entity.DbeTestEntity(mc.theWorld);
                    EntityPlayer p2 = mc.thePlayer;
                    double ddx = -Math.sin(Math.toRadians(p2.rotationYaw)) * 4.5D;
                    double ddz = Math.cos(Math.toRadians(p2.rotationYaw)) * 4.5D;
                    double mmx = p2.posX + ddx, mmz = p2.posZ + ddz;
                    int mmy = mc.theWorld.getTopSolidOrLiquidBlock((int) mmx, (int) mmz);
                    mob.setPosition(mmx, mmy, mmz);
                    mob.rotationYaw = p2.rotationYaw + 180.0F;
                    mc.theWorld.spawnEntityInWorld(mob);
                    ((com.dragonblockentities.entity.DbeTestEntity) mob).setSandbox(sandboxModels.get(index), sandboxModels.get(index), 1.0F);
                    spawned = mob;
                    report.add(index + " sandbox " + sandboxModels.get(index));
                    timer = 30;
                    return;
                }
                DbeEntities.Entry entry = queue.get(index);
                Entity mob = create(entry, mc);
                if (mob == null) { report.add(index + " " + entry.profile.registryName + " -> SPAWN FAILED"); index++; return; }
                EntityPlayer p = mc.thePlayer;
                double dx = -Math.sin(Math.toRadians(p.rotationYaw)) * 4.5D;
                double dz = Math.cos(Math.toRadians(p.rotationYaw)) * 4.5D;
                double mx = p.posX + dx, mz = p.posZ + dz;
                int my = mc.theWorld.getTopSolidOrLiquidBlock((int) mx, (int) mz);
                mob.setPosition(mx, my, mz);
                mob.rotationYaw = p.rotationYaw + 180.0F;
                mc.theWorld.spawnEntityInWorld(mob);
                spawned = mob;
                System.out.println("[dbe-selftest] spawned " + entry.profile.registryName + " at " + mob.posX + "," + mob.posY + "," + mob.posZ);
                timer = 30;
                return;
            case 3:
                if (timer-- > 0) return;
                finish(mc);
                return;
            default:
        }
    }

    private java.util.List<String> readModelList(Minecraft mc) {
        try {
            File f = new File(mc.mcDataDir, "dbe.selftest.models");
            if (!f.exists() && mc.mcDataDir.getParentFile() != null) f = new File(mc.mcDataDir.getParentFile(), "dbe.selftest.models");
            if (!f.exists()) return null;
            String txt = new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").trim();
            if (txt.isEmpty()) return null;
            java.util.List<String> out = new java.util.ArrayList<String>();
            for (String part : txt.split("[,\s]+")) if (!part.isEmpty()) out.add(part);
            return out;
        } catch (Throwable t) { return null; }
    }

    private String readFilter(Minecraft mc) {
        try {
            File f = new File(mc.mcDataDir, "dbe.selftest.mobs");
            if (!f.exists() && mc.mcDataDir.getParentFile() != null) f = new File(mc.mcDataDir.getParentFile(), "dbe.selftest.mobs");
            if (!f.exists()) return null;
            String s = new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").trim();
            return s.isEmpty() ? null : s;
        } catch (Throwable t) { return null; }
    }

    private Entity create(DbeEntities.Entry entry, Minecraft mc) {
        try {
            return entry.entityClass.getConstructor(net.minecraft.world.World.class).newInstance(mc.theWorld);
        } catch (Throwable t) {
            System.out.println("[dbe-selftest] cannot create " + entry.profile.registryName + ": " + t);
            return null;
        }
    }

    private String shoot(Minecraft mc, int i) {
        try {
            IChatComponent res = ScreenShotHelper.saveScreenshot(mc.mcDataDir, "dbe_selftest_" + i, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            return res == null ? "?" : res.getUnformattedText();
        } catch (Throwable t) {
            return "screenshot failed: " + t;
        }
    }

    private void finish(Minecraft mc) {
        System.out.println("[dbe-selftest] ---------- report ----------");
        for (String s : report) System.out.println("[dbe-selftest] " + s);
        System.out.println("[dbe-selftest] DONE");
        try {
            mc.shutdown();
        } catch (Throwable ignored) {
        }
    }
}
