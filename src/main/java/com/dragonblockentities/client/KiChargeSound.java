package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.MovingSound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.PlaySoundAtEntityEvent;

/** A charge belongs to one cast on one NPC. Never stop another caster's matching sound. */
public final class KiChargeSound extends MovingSound {
    private final DbeMobEntity caster;
    private final int skillId;

    private KiChargeSound(DbeMobEntity entity, int skill, String sound, float gain) {
        super(new ResourceLocation(sound));
        caster = entity;
        skillId = skill;
        volume = gain;
        update();
    }

    public static void start(DbeMobEntity caster, Skill skill) {
        // Do not replay the start of a line when a distant entity enters tracking mid-cast.
        if (caster.castTimerTicks() < skill.castTicks - 5) return;
        String cue = skill.kiCue(caster.getProfile().modelKey, true);
        float gain = skill == SkillRegistry.QUICK_SHOT ? .26F : .63F;
        PlaySoundAtEntityEvent event = new PlaySoundAtEntityEvent(caster, cue, gain, 1F);
        if (!MinecraftForge.EVENT_BUS.post(event) && event.name != null)
            Minecraft.getMinecraft().getSoundHandler().playSound(new KiChargeSound(caster, skill.id, event.name, gain));
    }

    @Override
    public void update() {
        donePlaying = !caster.isEntityAlive() || caster.worldObj != Minecraft.getMinecraft().theWorld
                || caster.getCastingSkill() != skillId || !caster.isCasting();
        xPosF = (float)caster.posX;
        yPosF = (float)(caster.posY + caster.height * .65);
        zPosF = (float)caster.posZ;
    }
}
