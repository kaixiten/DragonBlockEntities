package com.dragonblockentities.client;

import com.dragonblockentities.client.texture.StockUpload;
import java.io.IOException;

import com.dragonblockentities.lib.ModVars;

import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

/** One upload path for stock skins, aura frames and expression sheets. */
class StockTexture extends SimpleTexture {
    // These loaders replace SimpleTexture's upload to provide extra material maps.
    private static final boolean SPECIAL_UPLOAD =
            StockTexture.class.getResource("/shadersmod/client/Shaders.class") != null
            || StockTexture.class.getResource("/optifine/OptiFineClassTransformer.class") != null;

    StockTexture(ResourceLocation key) {
        super(key);
    }

    static void bind(TextureManager textures, ResourceLocation key) {
        if (!SPECIAL_UPLOAD && ModVars.MOD_ID.equals(key.getResourceDomain()) && textures.getTexture(key) == null) {
            String path = key.getResourcePath();
            if (path.startsWith("textures/entity/")) {
                textures.loadTexture(key, new SkinTexture(key));
            } else if (StockUpload.indexed(path)) {
                textures.loadTexture(key, new StockTexture(key));
            }
        }
        textures.bindTexture(key);
    }

    @Override
    public void loadTexture(IResourceManager resources) throws IOException {
        if (!StockUpload.load(this, textureLocation, resources)) super.loadTexture(resources);
    }
}
