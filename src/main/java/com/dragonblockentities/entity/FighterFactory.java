package com.dragonblockentities.entity;

import com.dragonblockentities.lib.ModVars;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.world.World;

/** The only bridge from a selected appearance to a newly constructed Minecraft entity. */
final class FighterFactory {
    private FighterFactory() {}

    static DbeMobEntity create(SelectedRoster.Look look, World world) {
        if (look == null) return null;
        if (look.variant) return new SelectedFighter(world, look);
        Entity entity = EntityList.createEntityByName(ModVars.MOD_ID + "." + look.key, world);
        return entity instanceof DbeMobEntity ? (DbeMobEntity)entity : null;
    }
}
