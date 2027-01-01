package com.dragonblockentities.mixin.sense;

import JinRyuu.JRMCore.JRMCoreEH;
import com.dragonblockentities.compat.CnpcModels;
import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** DBC adds released strength after Forge's initial hit and writes health directly.
 * Only alter a previously confirmed NPC+ guard, at the actual damage handoff. */
@Mixin(value = JRMCoreEH.class, remap = false)
public abstract class GuardedNpcHit {
    // The addon's HEAD injection restores the scripted NPC hit, overriding
    // the incoming argument. Change that final value as JRMCore starts its
    // damage notification so the client, HP and combat tracker all agree.
    @ModifyVariable(method = "damageEntity(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/util/DamageSource;F)V",
        at = @At(value = "CONSTANT", args = "stringValue=;take;", ordinal = 0),
        argsOnly = true, ordinal = 0, remap = false, require = 0)
    private float dbe$guardDamage(float amount, EntityLivingBase target, DamageSource source, float incoming) {
        if (target.worldObj.isRemote || !(source.getEntity() instanceof EntityPlayer)) return amount;
        DbeMobEntity driver = CnpcModels.combatModel(target);
        return driver == null ? amount : driver.guardHostPunch(target, source, amount);
    }
}
