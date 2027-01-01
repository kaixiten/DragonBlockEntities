package com.dragonblockentities.client;

import com.dragonblockentities.client.texture.DbeResourcePack;
import com.dragonblockentities.entity.DbeEntities;
import com.dragonblockentities.entity.DbeTestEntity;

import com.dragonblockentities.entity.DbeKiBlast;
import com.dragonblockentities.entity.DbeKiWave;
import com.dragonblockentities.entity.DbeKiImpact;
import com.dragonblockentities.entity.DbeKiIntake;

import cpw.mods.fml.client.registry.RenderingRegistry;

/** Binds every roster entry to a GeckoLib renderer on the client. */
public final class DbeRenderers {

    public static void register() {
        DbeResourcePack.isolateIfNeeded();
        RenderingRegistry.registerEntityRenderingHandler(com.dragonblockentities.entity.SelectedFighter.class,
            new DbeGeoRenderer(com.dragonblockentities.entity.roster.DbeGoku.PROFILE));
        RenderingRegistry.registerEntityRenderingHandler(DbeTestEntity.class, new DbeGeoRenderer(DbeTestEntity.FALLBACK));
        for (DbeEntities.Entry e : DbeEntities.entries()) {
            RenderingRegistry.registerEntityRenderingHandler(e.entityClass, new DbeGeoRenderer(e.profile));
        }
        RenderingRegistry.registerEntityRenderingHandler(com.dragonblockentities.entity.DbeHammer.class, new HammerRenderer());
        RenderingRegistry.registerEntityRenderingHandler(DbeKiBlast.class, new DbeKiBlastRenderer());
        RenderingRegistry.registerEntityRenderingHandler(DbeKiWave.class, new DbeKiWaveRenderer());
        RenderingRegistry.registerEntityRenderingHandler(DbeKiImpact.class, new DbeKiImpactRenderer());
        RenderingRegistry.registerEntityRenderingHandler(DbeKiIntake.class, new DbeKiIntakeRenderer());
    }
}
