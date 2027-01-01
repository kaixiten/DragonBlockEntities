package com.dragonblockentities.internal.gecko.model;

import com.dragonblockentities.internal.gecko.molang.MolangParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.IAnimatableModel;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.event.predicate.AnimationEvent;
import com.dragonblockentities.internal.gecko.core.processor.AnimationProcessor;
import com.dragonblockentities.internal.gecko.file.AnimationFile;
import com.dragonblockentities.internal.gecko.geo.exception.GeoModelException;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.model.provider.GeoModelProvider;
import com.dragonblockentities.internal.gecko.model.provider.IAnimatableModelProvider;
import com.dragonblockentities.internal.gecko.molang.MolangRegistrar;
import com.dragonblockentities.internal.gecko.resource.GeckoLibCache;
import com.dragonblockentities.internal.gecko.util.MolangUtils;

import javax.annotation.Nullable;

@SuppressWarnings({"rawtypes", "unchecked"})
public abstract class AnimatedGeoModel<T extends IAnimatable> extends GeoModelProvider<T>
    implements IAnimatableModel<T>, IAnimatableModelProvider<T> {
    private final AnimationProcessor animationProcessor;
    private GeoModel currentModel;

    protected AnimatedGeoModel() {
        this.animationProcessor = new AnimationProcessor(this);
    }

    protected float partialTick;

    @Override
    public abstract void setLivingAnimations(T entity, Integer uniqueID, @Nullable AnimationEvent predicate);

    @Override
    public AnimationProcessor getAnimationProcessor() {
        return this.animationProcessor;
    }

    @Override
    public Animation getAnimation(String name, IAnimatable animatable) {
        AnimationFile file = GeckoLibCache.getInstance().animation(this.getAnimationFileLocation((T) animatable));
        if (file != null) {
            return file.getAnimation(name);
        }
        return null;
    }

    @Override
    public GeoModel getModel(ResourceLocation location) {
        GeoModel model = super.getModel(location);
        if (model == null && shouldCrashOnMissing) {
            throw new GeoModelException(location, "Could not find model.");
        }
        if (model != currentModel) {
            this.animationProcessor.bind(model == null ? java.util.Collections.emptyList() : model.renderBones());
            this.currentModel = model;
        }
        return model;
    }

    @Override
    public void setMolangQueries(IAnimatable animatable, double currentTick) {
        MolangParser parser = MolangRegistrar.getParser();
        if (!parser.needsWorldQueries()) return;
        Minecraft minecraftInstance = Minecraft.getMinecraft();
        if (minecraftInstance.theWorld == null) return;

        parser.setValue("query.actor_count", minecraftInstance.theWorld.loadedEntityList.size());
        parser.setValue("query.time_of_day", MolangUtils.normalizeTime(minecraftInstance.theWorld.getTotalWorldTime()));
        parser.setValue("query.moon_phase", minecraftInstance.theWorld.getMoonPhase());

        if (animatable instanceof Entity) {
            Entity entity = (Entity) animatable;
            Entity camera = minecraftInstance.renderViewEntity;
            if (camera == null) camera = entity;

            double cameraX = camera.prevPosX + (camera.posX - camera.prevPosX) * partialTick + ActiveRenderInfo.objectX;
            double cameraY = camera.prevPosY + (camera.posY - camera.prevPosY) * partialTick + ActiveRenderInfo.objectY;
            double cameraZ = camera.prevPosZ + (camera.posZ - camera.prevPosZ) * partialTick + ActiveRenderInfo.objectZ;
            double entityX = entity.prevPosX + (entity.posX - entity.prevPosX) * partialTick;
            double entityY = entity.prevPosY + (entity.posY - entity.prevPosY) * partialTick;
            double entityZ = entity.prevPosZ + (entity.posZ - entity.prevPosZ) * partialTick;
            double distX = cameraX - entityX;
            double distY = cameraY - entityY;
            double distZ = cameraZ - entityZ;
            double distance = Math.sqrt(distX * distX + distY * distY + distZ * distZ);

            parser.setValue("query.distance_from_camera", distance);
            parser.setValue("query.is_on_ground", MolangUtils.booleanToFloat(((Entity) animatable).onGround));
            parser.setValue("query.is_in_water", MolangUtils.booleanToFloat(((Entity) animatable).isInWater()));
            // Should probably check specifically whether it's in rain?
            parser.setValue("query.is_in_water_or_rain", MolangUtils.booleanToFloat(((Entity) animatable).isWet()));

            if (animatable instanceof EntityLivingBase) {
                EntityLivingBase livingEntity = (EntityLivingBase) animatable;
                parser.setValue("query.health", livingEntity.getHealth());
                parser.setValue("query.max_health", livingEntity.getMaxHealth());
                parser.setValue("query.is_on_fire", MolangUtils.booleanToFloat(livingEntity.isBurning()));

                double dx = livingEntity.motionX;
                double dz = livingEntity.motionZ;
                float groundSpeed = MathHelper.sqrt_double((dx * dx) + (dz * dz));
                parser.setValue("query.ground_speed", groundSpeed);

                float yawSpeed = this.getYaw(livingEntity, partialTick)
                    - this.getYaw(livingEntity, (float) (partialTick - 0.1));
                parser.setValue("query.yaw_speed", yawSpeed);
            }
        }
    }

    private float getYaw(EntityLivingBase entity, float tick) {
        return entity.prevRotationYaw + (entity.rotationYaw - entity.prevRotationYaw) * tick;
    }

    @Override
    public double getCurrentTick() {
        return (Minecraft.getSystemTime() / 50d);
    }
}
