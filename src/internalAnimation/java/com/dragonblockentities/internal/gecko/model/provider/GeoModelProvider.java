package com.dragonblockentities.internal.gecko.model.provider;

import net.minecraft.util.ResourceLocation;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.resource.GeckoLibCache;

public abstract class GeoModelProvider<T> {
    public boolean shouldCrashOnMissing = false;

    public GeoModel getModel(ResourceLocation location) {
        return GeckoLibCache.getInstance().model(location);
    }

    public abstract ResourceLocation getModelLocation(T object);

    public abstract ResourceLocation getTextureLocation(T object);
}
