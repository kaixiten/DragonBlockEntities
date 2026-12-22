package com.dragonblockentities.entity.roster;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.MobProfile;

import net.minecraft.world.World;

/**
 * Goku (悟空) - the first mob of the rebuilt roster. Model/animation/skin come from the
 * DragonMineZ saga asset family (geo: saga_goku, animations: shadow_dummy clip set, skin:
 * saga_goku_early), dropped into the standard assets folders under the key "goku".
 */
public class DbeGoku extends DbeMobEntity {

    public static final MobProfile PROFILE = MobProfile.of("goku", "goku")
        .size(0.6F, 1.8F)
        .stats(4000.0D, 200.0D, 3.0D)
        .experience(100)
        .shadow(0.5F)
        .aggressive(true)
        .teleport(true)
        .attacks(new byte[] { 1, 3 }, new byte[] { 2 })
        .aura(0x146BFF, 0x60BFFF) // 常态气焰的蓝色外焰与亮蓝内光
        .skills(1, 2, 3, 4, 9, 11, 12, 8, 13, 14, 15, 16, 17, 19, 20, 25)
        // 每个气功单独配颜色（1..8）：连发/龟波/大弹蓝，气元斩黄。
        // 想改某个技能颜色只改这里，不需要动 SkillRegistry 的全局默认色。
        .skillColor(1, 2)
        .skillColor(2, 2)
        .skillColor(3, 2)
        .skillColor(4, 2)
        .skillColor(13, 3) // 魔贯光杀炮：紫色
        .build();

    public DbeGoku(World world) {
        super(world);
    }

    @Override
    public MobProfile getProfile() {
        return PROFILE;
    }
}
