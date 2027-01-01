package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import org.lwjgl.opengl.GL11;

/** The three releases share one palm anchor, including the spaces between fans. */
final class KiRainFx {
    private static final KiPalette BLUE = new KiPalette(0xFFFFFF, 0x199BFF, true, 1, 1);

    private KiRainFx() {}

    static boolean releasing(DbeMobEntity mob) {
        return mob.releasedKiSkill() == SkillRegistry.KI_RAIN && mob.kiReleaseAge() >= 0
                && mob.kiReleaseAge() < tail();
    }

    private static int tail() {
        Skill s = SkillRegistry.KI_RAIN;
        return (s.shots - 1) * s.shotInterval + 4;
    }

    static void core(float charge, float release, float age) {
        boolean firing = release >= 0;
        float build = firing ? 1 : KiOrbCard.smooth(.14F, .95F, charge);
        float fade = firing ? 1 - KiOrbCard.smooth(tail() - 4, tail(), release) : 1;
        float pulse = firing ? Math.max(0, 1 - release % SkillRegistry.KI_RAIN.shotInterval / 3) : 0;
        float radius = (.095F + .265F*build + .105F*pulse) * fade;
        if (radius < .01F) return;
        KiLight.draw(0, 0, 0, radius * 4.6F, .08F, .47F, 1, .28F + .21F*pulse);
        GL11.glPushMatrix();
        KiLight.faceCamera();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glRotatef(age * 1.5F, 0, 0, 1);
        for (int i = 0; i < 15; i++) {
            float light = .5F + .5F*(float)Math.sin(i*2.7 + age*(.31 + .08*(i%4)));
            float length = radius * (1.23F + light * (i%4 == 0 ? 2.6F : 1.28F)) * (1 + .38F*pulse);
            float half = radius * (.023F + light*.067F);
            GL11.glRotatef(137.5F + .8F*light, 0, 0, 1);
            GL11.glBegin(GL11.GL_TRIANGLES);
            GL11.glColor4f(.06F, .47F, 1, 0);
            GL11.glVertex3f(length, 0, 0);
            GL11.glColor4f(.36F, .82F, 1, (.26F + .52F*light + .21F*pulse)*build*fade);
            GL11.glVertex3f(radius*.5F, half, 0);
            GL11.glVertex3f(radius*.5F, -half, 0);
            GL11.glEnd();
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glPopMatrix();
        KiOrbCard.drawRound(radius, BLUE, build);
    }
}
