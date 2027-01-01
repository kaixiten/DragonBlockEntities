package com.dragonblockentities.internal.gecko.model;

import net.minecraft.client.Minecraft;
import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.IAnimationTickable;
import com.dragonblockentities.internal.gecko.core.event.predicate.AnimationEvent;
import com.dragonblockentities.internal.gecko.core.manager.AnimationData;
import com.dragonblockentities.internal.gecko.molang.MolangRegistrar;

import javax.annotation.Nullable;
import java.util.Collections;

@SuppressWarnings({"rawtypes", "unchecked"})
public abstract class AnimatedTickingGeoModel<T extends IAnimatable & IAnimationTickable> extends AnimatedGeoModel<T> {
    public AnimatedTickingGeoModel() {
    }

    public boolean isInitialized() {
        return !this.getAnimationProcessor().getModelRendererList().isEmpty();
    }

    @Override
    public void setLivingAnimations(T entity, Integer uniqueID, @Nullable AnimationEvent customPredicate) {
        partialTick = customPredicate == null ? 0 : customPredicate.getPartialTick();
        AnimationData manager = entity.getFactory().getOrCreateAnimationData(uniqueID);
        boolean playing = !Minecraft.getMinecraft().isGamePaused() || manager.shouldPlayWhilePaused;
        // A model provider can draw different entities in the same frame.
        // Freeze each entity on its own clock when a menu pauses the game.
        if (playing || manager.startTick == null) {
            manager.tick = (double) entity.tickTimer() + partialTick;
            if (manager.startTick == null) manager.startTick = manager.tick;
        }
        double seekTime = manager.tick;

        AnimationEvent<T> predicate;
        if (customPredicate == null) {
            predicate = new AnimationEvent<T>(entity, 0, 0, 0, false, Collections.emptyList());
        } else {
            predicate = customPredicate;
        }

        predicate.animationTick = seekTime;
        getAnimationProcessor().preAnimationSetup(predicate.getAnimatable(), seekTime);
        if (!this.getAnimationProcessor().getModelRendererList().isEmpty()) {
            getAnimationProcessor().tickAnimation(entity, uniqueID, seekTime, predicate,
                MolangRegistrar.getParser(), shouldCrashOnMissing);
        }

        if (playing) {
            codeAnimations(entity, uniqueID, customPredicate);
        }
    }

    public void codeAnimations(T entity, Integer uniqueID, AnimationEvent<?> customPredicate) {

    }
}
