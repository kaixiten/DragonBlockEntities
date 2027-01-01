package com.dragonblockentities.client.hud;

import JinRyuu.JRMCore.JRMCoreHDBC;
import JinRyuu.JRMCore.client.config.jrmc.JGConfigClientSettings;
import com.dragonblockentities.entity.CounterEnergy;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;

/** Cached DBC layout and a single paint batch for all three counter cells. */
public final class CounterDisplay {
    private static final int BLACK = 0x000000, STEEL = 0xa8a49b, EDGE = 0xbcb9b5;
    private static final int[] EMPTY = {0x2b261d, 0x453b32, 0x50453c};
    private static final int[] RISING = {0x395581, 0x567eb0, 0x7096c5};
    private static final int[] AVAILABLE = {0x3659b3, 0x547ff0, 0x87afff};
    private static final int[] LOCKED = {0xba6025, 0xee993e, 0xffca6b};

    private CounterBar layout;
    private String customProfile;
    private boolean custom;
    private int legacyStyle, legacyX, legacyY;

    private CounterBar layout() {
        if (JGConfigClientSettings.CLIENT_hud2) {
            String profile = JGConfigClientSettings.CLIENT_hud2_2;
            if (layout == null || !custom || profile != customProfile) {
                custom = true;
                customProfile = profile;
                layout = CounterBar.custom(profile);
            }
        } else {
            int x = JRMCoreHDBC.DBCgetConfigcwfb() + 10, y = JRMCoreHDBC.DBCgetConfigchfb() + 10;
            int style = JGConfigClientSettings.CLIENT_hud0;
            if (layout == null || custom || legacyStyle != style || legacyX != x || legacyY != y) {
                custom = false;
                legacyStyle = style;
                legacyX = x;
                legacyY = y;
                layout = CounterBar.classic(x, y,
                        JGConfigClientSettings.get_hud_x() + JGConfigClientSettings.get_hud_start_x(),
                        JGConfigClientSettings.get_hud_y() + JGConfigClientSettings.get_hud_start_y());
            }
        }
        return layout;
    }

    public void draw(int value, boolean ready) {
        CounterBar bar = layout();
        int x = bar.x + JGConfigClientSettings.CLIENT_hud0x;
        int y = bar.y + JGConfigClientSettings.CLIENT_hud0y;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDepthMask(false);
            paint(Tessellator.instance, bar, x, y, value, ready);
        } finally {
            GL11.glPopAttrib();
        }
    }

    /** All strips, bevels and cells use one batch. No texture binding or per-frame text layout. */
    private static void paint(Tessellator t, CounterBar bar, int x, int y, int value, boolean ready) {
        int width = bar.width();
        t.startDrawingQuads();
        if (!bar.joined) {
            strip(t, x + 1, y - 3, width + 4, BLACK);
            strip(t, x, y - 2, width + 6, BLACK);
            strip(t, x + 1, y - 2, width + 4, EDGE);
            strip(t, x - 1, y - 1, width + 6, BLACK);
            strip(t, x, y - 1, 1, EDGE);
            strip(t, x + width + 3, y - 1, 1, EDGE);
        }
        for (int row = 0; row < bar.height; row++) {
            int left = x - row, top = y + row;
            int shade = row == 0 ? 2 : row == bar.height - 1 ? 0 : 1;
            if (!bar.joined) strip(t, left - 3, top, 1, BLACK);
            strip(t, left - 2, top, 1, STEEL);
            strip(t, left - 1, top, width + 2, BLACK);
            strip(t, left + width + 1, top, 1, EDGE);
            strip(t, left + width + 2, top, 1, BLACK);
            for (int slot = 0; slot < CounterEnergy.BARS; slot++) {
                int cell = left + slot * (bar.cell + CounterBar.GAP);
                int filled = CounterBar.fill(value, slot, bar.cell);
                int[] color = filled < bar.cell ? RISING : ready ? AVAILABLE : LOCKED;
                if (filled > 0) strip(t, cell, top, filled, color[shade]);
                if (filled < bar.cell) strip(t, cell + filled, top, bar.cell - filled, EMPTY[shade]);
            }
        }
        int left = x - bar.height, bottom = y + bar.height;
        strip(t, left - 3, bottom, width + 6, BLACK);
        strip(t, left - 2, bottom, 1, STEEL);
        strip(t, left + width + 1, bottom, 1, STEEL);
        strip(t, left - 3, bottom + 1, width + 5, BLACK);
        strip(t, left - 2, bottom + 1, width + 3, STEEL);
        strip(t, left - 3, bottom + 2, width + 4, BLACK);
        t.draw();
    }

    private static void strip(Tessellator t, int x, int y, int width, int color) {
        t.setColorOpaque_I(color);
        t.addVertex(x, y + 1, 0);
        t.addVertex(x + width, y + 1, 0);
        t.addVertex(x + width, y, 0);
        t.addVertex(x, y, 0);
    }
}
