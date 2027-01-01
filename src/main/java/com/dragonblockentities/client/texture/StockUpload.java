package com.dragonblockentities.client.texture;

import java.io.IOException;
import java.io.InputStream;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

/** The stock decoder is used only when the active resource matches the packaged index. */
public final class StockUpload {
    private StockUpload() {}

    public static boolean indexed(String path) { return TexturePage.indexed(path); }

    public static boolean load(SimpleTexture target, ResourceLocation textureLocation,
                               IResourceManager resources) {
        TexturePage page = stock(resources, textureLocation);
        if (page == null) return false;
        target.deleteGlTexture();
        int id = target.getGlTextureId();
        TextureUtil.allocateTexture(id, page.width, page.height);
        TextureUtil.uploadTexture(id, page.pixels, page.width, page.height);
        return true;
    }

    private static TexturePage stock(IResourceManager resources, ResourceLocation textureLocation) {
        String path = textureLocation.getResourcePath();
        if (!TexturePage.indexed(path)) return null;
        try {
            IResource active = resources.getResource(textureLocation);
            try (InputStream stream = active.getInputStream()) {
                return active.hasMetadata() ? null : TexturePage.read(path, stream);
            }
        } catch (IOException unavailable) {
            // SimpleTexture owns metadata, replacements, and missing-resource handling.
            return null;
        }
    }
}
