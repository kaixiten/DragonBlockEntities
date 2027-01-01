package com.dragonblockentities.client;

import com.dragonblockentities.client.hud.CounterDisplay;
import com.dragonblockentities.entity.CounterMeter;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;

/** One short bar under stamina. A filled cell is one counter, amber means locked. */
public final class CounterHud {
    private EntityPlayer owner;
    private CounterMeter meter;
    private final CounterDisplay display = new CounterDisplay();

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        EntityPlayer p = Minecraft.getMinecraft().thePlayer;
        if (p != owner || meter != null && p != null && meter.dimension != p.dimension) {
            owner = p;
            meter = null;
        }
        CounterMeter next = CounterMeter.poll();
        if (next != null && p != null && next.playerId == p.getEntityId() && next.dimension == p.dimension)
            meter = next.value < 0 ? null : next;
    }

    // DBC draws at the end of render tick, after Forge's overlay event.
    @SubscribeEvent(priority = EventPriority.LOW)
    public void draw(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || meter == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (owner == null || owner != mc.thePlayer || !owner.isEntityAlive() || meter.dimension != owner.dimension
                || meter.playerId != owner.getEntityId() || !mc.inGameHasFocus || mc.currentScreen != null
                || mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo
                || mc.gameSettings.keyBindPlayerList.getIsKeyPressed()) return;
        display.draw(meter.value, meter.ready);
    }
}
