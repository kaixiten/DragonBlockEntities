package com.dragonblockentities.mixin.sense;

import JinRyuu.JRMCore.JRMCoreEH;
import com.dragonblockentities.compat.CnpcModels;
import com.dragonblockentities.entity.DbeMobEntity;
import cpw.mods.fml.common.Loader;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Preserve DBC's exact hit amount for the tracker and damage popup.
 * Only compensate the final float HP write, after scripts and guard. */
@Mixin(value = JRMCoreEH.class, remap = false)
public abstract class WideHit {
    @ModifyArgs(method = "damageEntity(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/util/DamageSource;F)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/EntityLivingBase;func_70606_j(F)V"),
        remap = false, require = 0)
    private void dbe$largeHealth(Args args, EntityLivingBase target, DamageSource source, float damage) {
        if (target.worldObj.isRemote || !(target.getHealth() >= 0x1.0p24F) || !(damage > 0)
                || !Float.isFinite(damage) || !(source.getEntity() instanceof EntityPlayer)) return;
        DbeMobEntity driver = target instanceof DbeMobEntity ? (DbeMobEntity)target
                : Loader.isModLoaded("customnpcs") ? CnpcModels.combatModel(target) : null;
        if (driver != null) args.set(0, driver.precisePunchHealth(target, damage, (Float)args.get(0)));
    }
}
