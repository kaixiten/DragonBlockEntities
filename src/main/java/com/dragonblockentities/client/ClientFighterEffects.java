package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.presentation.FighterEffects;
import com.dragonblockentities.skill.Skill;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.EntityLivingBase;

/** Physical-client implementations. The network thread only publishes the camera cue. */
public final class ClientFighterEffects extends FighterEffects {
    @Override public void charge(EntityLivingBase caster, Skill skill) {
        if (caster instanceof DbeMobEntity) KiChargeSound.start((DbeMobEntity)caster, skill);
    }

    @Override public void camera(int targetId, int casterId, int dimension, int ticks) {
        HakaiCamera.start(targetId, casterId, dimension, ticks);
    }

    @Override public void erased(int id, int dimension) {
        WorldClient world = Minecraft.getMinecraft().theWorld;
        if (world != null && world.provider.dimensionId == dimension) TitanHakai.erased(world, id);
    }
}
