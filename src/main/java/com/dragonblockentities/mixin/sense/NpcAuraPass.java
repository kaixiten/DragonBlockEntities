package com.dragonblockentities.mixin.sense;

import com.dragonblockentities.compat.CnpcModels;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import net.minecraft.world.World;
import noppes.npcs.entity.EntityCustomNpc;
import noppes.npcs.entity.EntityNPCFlying;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Forge selects the NPC+ host before its display renderer sees the DBE model. */
@Mixin(value = EntityCustomNpc.class, remap = false)
public abstract class NpcAuraPass extends EntityNPCFlying {
    protected NpcAuraPass(World world) { super(world); }

    @Unique private boolean dbe$afterWater;
    @Unique private int dbe$finishUntil;

    @Override
    public boolean shouldRenderInPass(int pass) {
        // Lock the decision before drawing. The render hook itself can change
        // the preview state, and must not cause a second model or nameplate.
        if (pass == 0) dbe$afterWater = dbe$hasAura((EntityCustomNpc)(Object)this);
        return dbe$afterWater ? pass == 1 : super.shouldRenderInPass(pass);
    }

    @Unique
    private boolean dbe$hasAura(EntityCustomNpc npc) {
        if (!CnpcModels.nativeModel(npc) || !isEntityAlive() || isInWater()) return false;
        // Display-only transformations start before previewWindup and replace
        // the cached model on completion. The host owns the finish clock.
        long left = npc.modelData.extra.getLong("DbeUntil") - worldObj.getTotalWorldTime();
        if (left > 0 && left <= FighterForms.DURATION && npc.modelData.extra.hasKey("DbeNext"))
            dbe$finishUntil = ticksExisted + (int)left + FighterForms.FINISH_TICKS;
        if (ticksExisted < dbe$finishUntil) return true;
        // This is before frustum culling. Never construct off-screen display
        // entities here. CnpcClient.apply already fills the cache for combat.
        return npc.modelData.entity instanceof DbeMobEntity
                && ((DbeMobEntity)npc.modelData.entity).hasRenderAura();
    }
}
