package com.dragonblockentities.entity.roster;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FightingStyle;
import com.dragonblockentities.entity.MobProfile;
import net.minecraft.world.World;

public final class DbePiccolo extends DbeMobEntity {
    public static final MobProfile PROFILE = MobProfile.of("piccolo", "piccolo")
        .size(0.65F, 1.95F)
        .stats(4200.0D, 190.0D, 2.85D)
        .experience(100).aggressive(true).teleport(true)
        .style(FightingStyle.CONTROL)
        .attacks(new byte[] { 1, 3 }, new byte[] { 7 })
        .aura(0x37BB9A, 0xAAF4BF)
        .skills(1, 8, 11, 12, 13, 14, 15, 16, 17, 19, 20, 23, 24, 25)
        .skillColor(1, 7).skillColor(19, 7)
        .build();

    public DbePiccolo(World world) { super(world); }

    @Override
    public MobProfile getProfile() { return PROFILE; }
}
