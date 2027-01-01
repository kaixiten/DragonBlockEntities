package com.dragonblockentities.client;

import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

/**
 * DBE skins only. Keep the texture manager's normal resource object so other
 * renderers can bind the same key. Release only idle GL storage. A bare
 * TextureManager.deleteTexture in 1.7.10 leaves an invalid ID in its map.
 */
public final class SkinTexture extends StockTexture {
    private static final long BUDGET = 384L << 20;
    private static final LinkedHashMap<SkinTexture, Boolean> resident =
        new LinkedHashMap<>(64, .75f, true);
    private static long frame, bytes;
    private long lastUse, size;
    private boolean cold;

    SkinTexture(ResourceLocation key) {
        super(key);
    }

    @Override
    public void loadTexture(IResourceManager resources) throws IOException {
        // F3+T visits every key ever seen, including skins evicted long ago.
        // Cold keys will pick up the current resource pack when next drawn.
        if (cold) return;
        super.loadTexture(resources);
        int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        size = 4L * w * h;
        bytes += size;
        lastUse = frame;
        resident.put(this, Boolean.TRUE);
    }

    @Override
    public int getGlTextureId() {
        if (cold) {
            cold = false;
            if (!Minecraft.getMinecraft().getTextureManager().loadTexture(textureLocation, this)) {
                return TextureUtil.missingTexture.getGlTextureId();
            }
        }
        if (lastUse != frame && size > 0) {
            lastUse = frame;
            resident.get(this);
        }
        return super.getGlTextureId();
    }

    @Override
    public void deleteGlTexture() {
        if (resident.remove(this) != null) {
            bytes -= size;
            size = 0;
        }
        super.deleteGlTexture();
    }

    public static final class Frames {
        @SubscribeEvent public void onFrame(TickEvent.RenderTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            frame++;
            if (bytes <= BUDGET) return;
            // A crowd can exceed the soft limit. Never churn visible actors or
            // adjacent frames. Spread cleanup across frames after a scene change.
            Iterator<SkinTexture> it = resident.keySet().iterator();
            for (int i = 0; i < 4 && bytes > BUDGET && it.hasNext(); i++) {
                SkinTexture texture = it.next();
                if (frame - texture.lastUse <= 12) break;
                it.remove();
                bytes -= texture.size;
                texture.size = 0;
                texture.cold = true;
                texture.deleteGlTexture();
            }
        }
    }
}
