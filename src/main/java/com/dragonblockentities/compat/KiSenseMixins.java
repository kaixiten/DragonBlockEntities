package com.dragonblockentities.compat;

import com.gtnewhorizon.gtnhmixins.ILateMixinLoader;
import com.gtnewhorizon.gtnhmixins.LateMixin;
import cpw.mods.fml.common.FMLCommonHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** UniMixins discovers this only when installed. Ordinary Forge can still load DBE. */
@LateMixin
public final class KiSenseMixins implements ILateMixinLoader {
    @Override public String getMixinConfig() { return "mixins.dbe.sense.json"; }

    @Override public List<String> getMixins(Set<String> mods) {
        List<String> mixins = new ArrayList<>(4);
        mixins.add("WideHit");
        if (FMLCommonHandler.instance().getSide().isClient()) {
            mixins.add("LargeHealth");
            if (mods.contains("customnpcs")) mixins.add("NpcAuraPass");
        }
        if (mods.contains("customnpcs")) mixins.add("GuardedNpcHit");
        return mixins;
    }
}
