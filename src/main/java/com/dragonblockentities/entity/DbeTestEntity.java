package com.dragonblockentities.entity;

import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

/**
 * Sandbox mob used to preview a model without touching any code.
 *
 * <p>The model key, skin key and scale travel through the data watcher, so the server decides what
 * to show and the client renders exactly that. Spawn it with {@code /dbemodel <modelKey> [skin]
 * [scale]}.</p>
 */
public class DbeTestEntity extends DbeMobEntity {

    /** data watcher slots (30+ is free in 1.7.10) */
    // Sandbox previews are created locally. The inherited cast slots 29 and 30 are already occupied.
    private String model, skin;
    private float scale = 1;

    public static final MobProfile FALLBACK = MobProfile.of("sandbox", "dbetest")
        .size(0.6F, 1.8F)
        .stats(1000.0D, 50.0D, 0.7D)
        .scale(1.0F)
        .build();

    public DbeTestEntity(World world) {
        super(world);
        this.setSize(0.6F, 1.8F);
    }

    @Override
    public MobProfile getProfile() {
        return FALLBACK;
    }

    public void setSandbox(String modelKey, String skinKey, float scale) {
        // the data watcher update must also work on a client-side (single player preview) entity
        this.model = modelKey;
        this.skin = skinKey == null || skinKey.isEmpty() ? modelKey : skinKey;
        this.scale = scale;
        if (!worldObj.isRemote) {
            getEntityAttribute(SharedMonsterAttributes.maxHealth).setBaseValue(getProfile().maxHealth);
            this.setHealth(getMaxHealth());
        }
    }

    @Override
    public String currentModelKey() {
        String v = model;
        return v == null || "none".equals(v) ? getProfile().modelKey : v;
    }

    @Override
    public String currentTextureKey() {
        String v = skin;
        return v == null || "none".equals(v) ? getProfile().textureKey : v;
    }

    @Override
    public float[] currentScale() {
        float s = scale;
        return new float[] { s <= 0.0F ? 1.0F : s };
    }

    @Override
    protected boolean isFlightActive() {
        return false; // sandbox mobs stay on the ground so screenshots are comparable
    }

    @Override
    public void onLivingUpdate() {
        super.onLivingUpdate();
        if (!worldObj.isRemote) {
            // keep the preview calm and in place
            this.angerLevel = 0;
            this.setAttackTarget(null);
        }
    }
}
