package com.dragonblockentities.client.texture;

import com.dragonblockentities.lib.DbeLog;
import com.dragonblockentities.lib.ModVars;
import cpw.mods.fml.client.FMLClientHandler;
import cpw.mods.fml.common.FMLContainerHolder;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.relauncher.ReflectionHelper;
import java.awt.image.BufferedImage;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.util.ResourceLocation;

/**
 * Give the game the usual DBE resources, in their usual order, through the
 * resource-pack interface. The standalone 1.7.10 port walks the physical ZIP
 * of every FileResourcePack and builds its own copy of every rig and clip.
 * It should only do that for DBE if the legacy NPC Gecko addon needs them.
 * No external Gecko classes are linked, patched or initialized here.
 */
public final class DbeResourcePack implements IResourcePack, FMLContainerHolder, Closeable {
    private final IResourcePack source;

    private DbeResourcePack(IResourcePack source) { this.source = source; }

    public static void isolateIfNeeded() {
        if (!Loader.isModLoaded("geckolib3") || Loader.isModLoaded("npcgecko")
                || Boolean.getBoolean("dbe.legacyAnimationScan")) return;
        FMLClientHandler handler = FMLClientHandler.instance();
        IResourcePack own = handler.getResourcePackFor(ModVars.MOD_ID);
        if (!(own instanceof FMLContainerHolder)) return;
        try {
            if (DbeResourcePack.class.getClassLoader().getResource(
                    "com/goodbird/npcgecko/api/AbstractGeckoAPI.class") != null) return;
            List<IResourcePack> packs = ReflectionHelper.getPrivateValue(
                    FMLClientHandler.class, handler, "resourcePackList");
            for (int i = 0; i < packs.size(); i++) {
                if (packs.get(i) != own) continue;
                packs.set(i, new DbeResourcePack(own));
                DbeLog.info("Using isolated DBE animation resources alongside standalone GeckoLib");
                return;
            }
        } catch (RuntimeException unavailable) {
            // A replacement pack manager can leave the default discovery in
            // place. Resource lookup and the internal runtime still work.
            DbeLog.warn("Keeping standard DBE resource discovery", unavailable);
        }
    }

    public ModContainer getFMLContainer() { return ((FMLContainerHolder)source).getFMLContainer(); }
    public InputStream getInputStream(ResourceLocation key) throws IOException { return source.getInputStream(key); }
    public boolean resourceExists(ResourceLocation key) { return source.resourceExists(key); }
    public Set<String> getResourceDomains() { return source.getResourceDomains(); }
    public IMetadataSection getPackMetadata(IMetadataSerializer serializer, String key) throws IOException {
        return source.getPackMetadata(serializer, key);
    }
    public BufferedImage getPackImage() throws IOException { return source.getPackImage(); }
    public String getPackName() { return source.getPackName(); }
    public void close() throws IOException { if (source instanceof Closeable) ((Closeable)source).close(); }
}
