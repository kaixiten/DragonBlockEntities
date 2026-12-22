package com.dragonblockentities.client;

import java.util.WeakHashMap;
import com.dragonblockentities.entity.DbeKiBlast;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

public final class DbeKiBlastRenderer extends Render {
    private final WeakHashMap<DbeKiBlast, KiOrbTrail> trails = new WeakHashMap<>();
    private final KiStream stream = new KiStream();

    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partial) {
        DbeKiBlast blast = (DbeKiBlast) entity;
        float age = entity.ticksExisted + partial;
        float radius = Math.max(.12F, blast.visualSize() * .60F);
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x, y, z);
            if (blast.isSpirit()) {
                KiSpiritBombFx.draw(blast.visualSize() * .88F, age, 1);
                return;
            }
            KiPalette colors = new KiPalette(blast.innerRgb(), blast.outerRgb(), true, 1, 1);
            if (blast.isDisc()) {
                GL11.glRotatef(age * 28, 0, 1, 0);
                KiDiscFx.draw(radius, .10F, colors, 1, age);
                return;
            }
            KiOrbTrail trail = trails.computeIfAbsent(blast, key -> new KiOrbTrail());
            trail.observe(blast.ticksExisted, false, blast.posX, blast.posY, blast.posZ);
            stream.begin(ActiveRenderInfo.objectX - x, ActiveRenderInfo.objectY - y, ActiveRenderInfo.objectZ - z);
            trail.append(stream, blast.lastTickPosX + (blast.posX - blast.lastTickPosX) * partial,
                blast.lastTickPosY + (blast.posY - blast.lastTickPosY) * partial,
                blast.lastTickPosZ + (blast.posZ - blast.lastTickPosZ) * partial, radius);
            stream.draw(KiStream.Kind.COMET, colors, radius, 0, age, 1, false);
            KiOrbCard.drawRound(radius, colors, 0);
        }
    }

    @Override
    protected ResourceLocation getEntityTexture(Entity entity) { return null; }

    public static float tailLengthFor(double speed) {
        return speed < .25 ? 0 : (float) Math.min(4, 3 * speed);
    }
}
