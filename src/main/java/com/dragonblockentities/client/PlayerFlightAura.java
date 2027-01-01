package com.dragonblockentities.client;

import JinRyuu.DragonBC.common.DBCKiTech;
import JinRyuu.DragonBC.common.Npcs.EntityAura2;
import JinRyuu.JRMCore.JRMCoreH;
import JinRyuu.JRMCore.JRMCoreHDBC;
import JinRyuu.JRMCore.entity.EntityCusPar;
import JinRyuu.JRMCore.server.config.dbc.JGConfigUltraInstinct;
import com.dragonblockentities.entity.AuraStyle;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;

/** Reuse the NPC flight mantle for the player who is actually rushing.
 * DBC renders a separate standing aura entity, sometimes in each render pass. */
public final class PlayerFlightAura {
    private final Minecraft mc = Minecraft.getMinecraft();
    private final Map<EntityAura2,Integer> shells = new WeakHashMap<>();
    private final Map<String,EntityPlayer> rushing = new HashMap<>();
    private final Map<EntityPlayer,Colors> colors = new WeakHashMap<>();
    private final Map<EntityCusPar,Float> hiddenFlames = new IdentityHashMap<>();
    private static final Field SWOOP = swoopField();
    private static final Field FLAME_ALPHA = flameAlpha();

    public static void register() {
        PlayerFlightAura handler = new PlayerFlightAura();
        FMLCommonHandler.instance().bus().register(handler);
        MinecraftForge.EVENT_BUS.register(handler);
    }

    private static Field swoopField() {
        try {
            Field field = DBCKiTech.class.getDeclaredField("dodge_forwDash_STE");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | SecurityException ignored) { return null; }
    }

    // JRMCore exposes the current particle opacity via getdata28() but has no setter.
    private static Field flameAlpha() {
        try {
            Field field = EntityCusPar.class.getDeclaredField("data28");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | SecurityException ignored) { return null; }
    }

    private static int index(EntityPlayer player) {
        String[] names = JRMCoreH.plyrs;
        if (names != null) for (int i=0; i<names.length; i++)
            if (player.getCommandSenderName().equals(names[i])) return i;
        return -1;
    }

    private static String data(String[] list, int index) {
        return list == null || index < 0 || index >= list.length || list[index] == null ? "" : list[index];
    }

    private static int number(String data, int part, int fallback) {
        int start = part == 0 ? 0 : data.indexOf(';')+1;
        if (part != 0 && start == 0) return fallback;
        int end = data.indexOf(';',start);
        try { return Integer.parseInt(data.substring(start,end < 0 ? data.length() : end)); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static boolean status(int id, String record) {
        return !record.isEmpty() && JRMCoreH.StusEfcts(id, record);
    }

    private boolean sprinting(EntityPlayer p) {
        if (p.onGround || p.isRiding() || !p.isEntityAlive() || p.isPlayerSleeping()) return false;
        // Turbo, dynamic flight and even very fast motion are not swoops.
        // DBC clears the Fn key after initiating a swoop. Use its accepted
        // state, not the input key, and ignore delayed server echoes locally.
        if (p == mc.thePlayer) {
            if (!DBCKiTech.dodge_forwHold) return false;
            try { if (SWOOP != null) return SWOOP.getBoolean(null); }
            catch (IllegalAccessException ignored) { /* fall back to the synced flag */ }
        }
        return status(7, data(JRMCoreH.dat19, index(p)));
    }

    // Only the attached standing flame sprites emitted by EntityAura2. A
    // projectile trail, skill particle or another actor must never be masked.
    private static boolean standingFlame(EntityCusPar f) {
        if (!f.getdata35() || f.getdata34() != -1 || f.getdata32() != 32 || f.getdata4() != 2) return false;
        return f.getId_min() == 8 && f.getId_max() == 3 && "jinryuumodscore:bens_particles.png".equals(f.getdata3())
            || f.getId_min() == 32 && f.getId_max() == 8 && "jinryuudragonbc:bens_particles.png".equals(f.getdata3());
    }

    private void maskFlames() {
        if (FLAME_ALPHA == null || rushing.isEmpty()) return;
        for (Object obj : mc.theWorld.loadedEntityList) {
            if (!(obj instanceof EntityCusPar)) continue;
            EntityCusPar f = (EntityCusPar)obj;
            if (!(f.getEnt() instanceof EntityPlayer) || f.isDead || !standingFlame(f)) continue;
            EntityPlayer p = (EntityPlayer)f.getEnt();
            if (rushing.get(p.getCommandSenderName()) != p || f.getdata28() <= 0) continue;
            try {
                hiddenFlames.put(f, f.getdata28());
                FLAME_ALPHA.setFloat(f, 0);
            } catch (IllegalAccessException ignored) { return; }
        }
    }

    @SubscribeEvent
    public void join(EntityJoinWorldEvent e) {
        if (!e.world.isRemote || !(e.entity instanceof EntityAura2)) return;
        EntityAura2 aura = (EntityAura2)e.entity;
        String owner = aura.getmot();
        if (owner == null || owner.isEmpty()) return;
        EntityPlayer player = e.world.getPlayerEntityByName(owner);
        if (player == null) return;
        Colors c = colors.computeIfAbsent(player, ignored -> new Colors());
        c.tint = aura.getCol();
        c.core = aura.getColL2();
        c.sampled = player.ticksExisted;
        if (sprinting(player)) e.setCanceled(true);
        else {
            // Entity.equals compares numeric IDs. Replace the key as well as the
            // value if an old shell's ID has been reused by the client.
            shells.remove(aura);
            shells.put(aura, -1);
        }
    }

    private void restore() {
        for (Map.Entry<EntityCusPar,Float> entry : hiddenFlames.entrySet()) {
            try { FLAME_ALPHA.setFloat(entry.getKey(), entry.getValue()); }
            catch (IllegalAccessException ignored) { break; }
        }
        hiddenFlames.clear();
        for (Map.Entry<EntityAura2,Integer> entry : shells.entrySet()) {
            if (entry.getValue() < 0) continue;
            entry.getKey().setRendPass(entry.getValue());
            entry.setValue(-1);
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void renderTick(TickEvent.RenderTickEvent e) {
        restore();
        rushing.clear();
        if (mc.theWorld == null || mc.thePlayer == null) {
            shells.clear();
            colors.clear();
            return;
        }
        if (e.phase != TickEvent.Phase.START) return;
        for (Object actor : mc.theWorld.playerEntities) {
            EntityPlayer p = (EntityPlayer)actor;
            if (sprinting(p)) rushing.put(p.getCommandSenderName(), p);
        }
        maskFlames();
        // Cover the short lifetime of layers spawned before the dash. Never
        // change DBC power, auras belonging to NPCs, or general particle settings.
        Iterator<Map.Entry<EntityAura2,Integer>> it = shells.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<EntityAura2,Integer> entry = it.next();
            EntityAura2 aura = entry.getKey();
            if (aura.isDead || aura.worldObj != mc.theWorld) { it.remove(); continue; }
            if (!rushing.containsKey(aura.getmot())) continue;
            int pass = aura.shouldRenderInPass(1) ? 1 : aura.shouldRenderInPass(0) ? 0 : -1;
            if (pass >= 0) {
                entry.setValue(pass);
                aura.setRendPass(-1);
            }
        }
    }

    @SubscribeEvent
    public void draw(RenderWorldLastEvent e) {
        if (rushing.isEmpty() || mc.theWorld == null || mc.thePlayer == null) return;
        for (EntityPlayer p : rushing.values()) {
            if (p.isInvisible() || p == mc.renderViewEntity && mc.gameSettings.thirdPersonView == 0
                    || mc.thePlayer.getDistanceSqToEntity(p) > 96*96) continue;
            float f = e.partialTicks;
            double dx = p.posX-p.lastTickPosX, dy = p.posY-p.lastTickPosY, dz = p.posZ-p.lastTickPosZ;
            double flat = Math.hypot(dx,dz);
            float yaw = flat > .01 ? (float)Math.toDegrees(Math.atan2(-dx,dz)) : p.rotationYaw;
            double slope = flat + Math.abs(dy) > .01 ? Math.atan2(dy,flat) : Math.toRadians(-p.rotationPitch);
            double x = p.lastTickPosX + dx*f - RenderManager.renderPosX;
            double y = p.lastTickPosY + dy*f - RenderManager.renderPosY - p.yOffset + p.height*.60;
            double z = p.lastTickPosZ + dz*f - RenderManager.renderPosZ;
            Colors c = colors.computeIfAbsent(p, ignored -> new Colors());
            if (c.tick != p.ticksExisted) c.update(p);
            FlightAura.drawPlayer(x, y, z, yaw, slope, p.ticksExisted+f+(p.getEntityId()&31),
                c.style, c.primary, c.secondary);
        }
    }

    private static final class Colors {
        int tick = -1, sampled = -1, tint = -1, core = -1, primary, secondary;
        AuraStyle style;

        void update(EntityPlayer p) {
            tick = p.ticksExisted;
            int i = index(p);
            String state = data(JRMCoreH.dat19,i);
            boolean local = p == Minecraft.getMinecraft().thePlayer;
            int race = number(data(JRMCoreH.data1,i),0,local ? JRMCoreH.Race : 0);
            int form = number(data(JRMCoreH.data2,i),0,local ? JRMCoreH.State : 0);
            int tier = number(data(JRMCoreH.data2,i),1,local ? JRMCoreH.State2 : 0);
            String palette = data(JRMCoreH.data5,i);
            boolean recent = sampled >= 0 && tick - sampled <= 10;
            primary = recent && tint != -1 ? tint : number(palette,1,0);
            if (primary <= 0) primary = JRMCoreH.Algnmnt_rc(number(palette,0,50));
            secondary = recent && core != -1 ? core : 0xFFFFFF;
            style = CustomFlightAura.instinct(p);
            if (style != null) return;
            style = AuraStyle.BASE;
            if (status(19,state)) {
                boolean[] white = JGConfigUltraInstinct.CONFIG_UI_HAIR_WHITE;
                style = white != null && tier > 0 && tier <= white.length && white[tier-1]
                    ? AuraStyle.ULTRA_INSTINCT : AuraStyle.SIGN;
            } else if (status(5,state) || status(20,state) || status(17,state)
                    || JRMCoreH.lgndb(state,race,form)) {
                // The native aura entity supplies the actual override colour.
            } else if (JRMCoreHDBC.godKiUserBase(race,form)) style = AuraStyle.GOD;
            else if (JRMCoreH.rc_sai(race) && (form == 10 || form == 15)) style = AuraStyle.BLUE;
            else if (JRMCoreH.rc_sai(race) && (form >= 1 && form <= 6 || form == 8 || form == 14))
                style = AuraStyle.SUPER_SAIYAN;
            else if (JRMCoreH.rc_arc(race) && form == 6) style = AuraStyle.FRIEZA_GOLD;
        }
    }
}
