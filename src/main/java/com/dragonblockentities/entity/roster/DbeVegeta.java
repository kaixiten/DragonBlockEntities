package com.dragonblockentities.entity.roster;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FightingStyle;
import com.dragonblockentities.entity.MobProfile;
import net.minecraft.world.World;

public final class DbeVegeta extends DbeMobEntity {
    public static final MobProfile PROFILE = MobProfile.of("vegeta", "vegeta")
        .size(0.6F, 1.8F)
        .stats(3800.0D, 205.0D, 3.0D)
        .experience(100).aggressive(true).teleport(true)
        .style(FightingStyle.ASSAULT)
        .attacks(new byte[] { 1, 3 }, new byte[] { 3 })
        .aura(0x6748FF, 0xB498FF)
        .skills(1, 3, 8, 11, 12, 14, 15, 16, 17, 19, 20, 21, 22, 25)
        .skillColor(1, 7).skillColor(19, 7)
        .build();

    public DbeVegeta(World world) { super(world); }

    @Override
    public MobProfile getProfile() { return PROFILE; }
}
