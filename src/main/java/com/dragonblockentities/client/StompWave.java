package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.GiantCombat;
import com.dragonblockentities.skill.SkillRegistry;
import org.lwjgl.opengl.GL11;

final class StompWave {
    private StompWave() {}

    static void draw(DbeMobEntity mob, double vx, double vy, double vz, float partial) {
        if (!mob.isCasting() || mob.getCastingSkill() != SkillRegistry.GIANT_STOMP.id) return;
        float age = SkillRegistry.GIANT_STOMP.castTicks - mob.castTimerTicks() - GiantCombat.LAND + partial;
        if (age < 0) return;
        double r = GiantCombat.radius(age);
        float opacity = Math.min(1,(SkillRegistry.GIANT_STOMP.castTicks-GiantCombat.LAND-age)*.48F);
        try (KiRenderState state = new KiRenderState()) {
            GL11.glTranslated(mob.posX-vx+GiantCombat.footX(mob.rotationYaw,mob.width),
                mob.boundingBox.minY-vy+.047, mob.posZ-vz+GiantCombat.footZ(mob.rotationYaw,mob.width));
            // Shadow under the pressure front, bright lip, then the trailing dust.
            band(r+.23,.79,.025,.30F,.21F,.15F,.53F*opacity);
            band(r+.13,.38,.13,1F,.97F,.81F,.98F*opacity);
            band(r*.80,.30,.085,1F,.91F,.71F,.68F*opacity);
            GL11.glBegin(GL11.GL_TRIANGLES);
            for (int i=0;i<56;i++) {
                double t=i*2.4, drift=.45+.45*Math.abs(Math.sin(7.3*i));
                double x=Math.cos(t), z=Math.sin(t), d=r*drift;
                double h=(.19+.64*drift)*Math.sin(Math.PI*age/10);
                GL11.glColor4f(.60F,.48F,.32F,.59F*opacity);
                GL11.glVertex3d(d*x-.13*z,.02,d*z+.13*x);
                GL11.glVertex3d(d*x+.13*z,.02,d*z-.13*x);
                GL11.glColor4f(1,.93F,.8F,.06F*opacity);
                GL11.glVertex3d((d+.73)*x,h,(d+.73)*z);
            }
            GL11.glEnd();
        }
    }

    private static void band(double r, double width, double h, float red, float green, float blue, float a) {
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int i=0;i<=80;i++) {
            double angle=i*Math.PI/40, x=Math.cos(angle), z=Math.sin(angle);
            double edge=r*(1+.019*Math.sin(13*angle)), inner=Math.max(0,edge-width);
            GL11.glColor4f(red,green,blue,a);
            GL11.glVertex3d(edge*x,h,edge*z);
            GL11.glColor4f(red,green,blue,0);
            GL11.glVertex3d(inner*x,.005,inner*z);
        }
        GL11.glEnd();
    }
}
