package com.dragonblockentities.mixin.sense;

import JinRyuu.DragonBC.common.DBCEH;
import com.dragonblockentities.client.KiSenseHealth;
import net.minecraft.entity.Entity;
import net.minecraftforge.client.event.RenderLivingEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Preserve DBC's level, range, alignment, power and lock-on checks. */
@Mixin(value = DBCEH.class, remap = false)
public abstract class LargeHealth {
    // The first call is for creatures. Player Body has a separate call site.
    @Redirect(method = "onRenderLivingEvent", at = @At(value = "INVOKE", ordinal = 0,
        target = "LJinRyuu/DragonBC/common/DBCEH;renderSense(IIIIILnet/minecraftforge/client/event/RenderLivingEvent$Post;)V"),
        remap = false, require = 1)
    private void dbe$healthBar(DBCEH dbc, int hp, int max, int ki, int capacity, int alignment, RenderLivingEvent.Post event) {
        if (KiSenseHealth.wide(event)) {
            max = 1 << 24;
            hp = (int)(max * (event.entity.getHealth() / event.entity.getMaxHealth()));
        }
        dbc.renderSense(hp, max, ki, capacity, alignment, event);
    }

    @Redirect(method = "renderSense", at = @At(value = "INVOKE",
        target = "LJinRyuu/JRMCore/JRMCoreH;bpc(Lnet/minecraft/entity/Entity;)J"), remap = false, require = 1)
    private long dbe$sensedPower(Entity subject, int hp, int max, int ki,
            int capacity, int alignment, RenderLivingEvent.Post event) {
        return KiSenseHealth.sensedPower(subject, event);
    }

    // 1.4.85 appends the entity id first, then the HP string used for both centring and drawing.
    @Redirect(method = "renderSense", at = @At(value = "INVOKE", ordinal = 1,
        target = "Ljava/lang/StringBuilder;append(I)Ljava/lang/StringBuilder;"), remap = false, require = 1)
    private StringBuilder dbe$healthLabel(StringBuilder text, int value, int hp, int max, int ki,
            int capacity, int alignment, RenderLivingEvent.Post event) {
        return KiSenseHealth.wide(event) ? text.append((long)event.entity.getHealth()) : text.append(value);
    }
}
