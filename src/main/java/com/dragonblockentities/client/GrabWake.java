package com.dragonblockentities.client;

import java.util.Map;
import java.util.WeakHashMap;

import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

/** Speed strokes in world space. The drive is horizontal, including its release. */
final class GrabWake {
    // The grip watcher clears on release. Retain only an id, never a victim or world.
    private static final Map<DbeMobEntity, Grip> GRIPS = new WeakHashMap<>();
    private static final class Grip {
        int id, seen;
        boolean released;
    }

    static void draw(DbeMobEntity mob, double vx, double vy, double vz, float part) {
        String action = mob.getCurrentAction();
        boolean holding = mob.carryingForDrive();
        boolean casting = holding || mob.isActionLocked() && "broly_catch".equals(action);
        Grip grip = GRIPS.get(mob);
        if (holding && mob.gripPartner() != null) {
            if (grip == null) GRIPS.put(mob, grip = new Grip());
            grip.seen = mob.ticksExisted;
            grip.id = mob.gripPartner().getEntityId();
            grip.released = false;
        } else if (grip != null) {
            int age = mob.ticksExisted - grip.seen;
            if (age <= 3 && "broly_throw".equals(action)) grip.released = true;
            if (age > 15 || age < 0 || "broly_slam".equals(action)
                    || age > 3 && !grip.released || mob.isDead || casting && !holding) {
                GRIPS.remove(mob);
                grip = null;
            }
        }
        boolean flying = !casting && grip != null && grip.released;
        if (!casting && !flying) return;
        Entity e = flying ? mob.worldObj.getEntityByID(grip.id) : mob;
        if (e == null || e.isDead || e.isInvisible()) return;
        double dx = e.posX - e.lastTickPosX, dz = e.posZ - e.lastTickPosZ;
        double speed = Math.sqrt(dx*dx + dz*dz);
        if (speed < (flying ? .42 : .16) || speed > 3.5) return;
        double x = e.lastTickPosX + dx*part - vx, z = e.lastTickPosZ + dz*part - vz;
        if (x*x + z*z > 64*64) return;
        double h = Math.max(1.25, e.height);
        double y = e.lastTickPosY + (e.posY-e.lastTickPosY)*part - vy - e.yOffset + h*.51;
        double power = Math.min(1, (speed-.14)*1.7);
        double clock = e.ticksExisted + part;
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x,y,z);
            GL11.glRotated(Math.toDegrees(Math.atan2(-dz,dx)),0,1,0);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            for (int i=0; i<22; i++) {
                // Keep the centre clear for the grip and the victim's face.
                double angle = i*2.39996;
                double wave = clock*(.19+.018*(i%5)) + i*.317;
                wave -= Math.floor(wave);
                double fade = Math.min(1, Math.min(wave, 1-wave)*6)*power;
                double up = Math.cos(angle), side = Math.sin(angle);
                double yy = up*h*(.43+.048*(i%4)), zz = side*(e.width*.53+.18+.09*(i%3));
                double front = (flying ? .58 : .95) - 1.65*wave + .17*(i%3);
                double length = (1.6+.52*(i%6))*(.64+.55*Math.min(1.65,speed));
                double width = (.013+.006*(i%4))*(.8+.3*power);
                stroke(t,front,yy,zz,length,width*2.35,0x92ee47,(int)(94*fade));
                stroke(t,front,yy,zz,length,width,0xf6ffcb,(int)(249*fade));
            }
            t.draw();
        }
    }

    private static void stroke(Tessellator t, double x, double y, double z, double len,
                               double w, int rgb, int alpha) {
        double tail = x-len, mid = x-.18*len;
        t.setColorRGBA_I(rgb,0);
        t.addVertex(tail,y,z);
        t.setColorRGBA_I(rgb,alpha);
        t.addVertex(mid,y+w,z);
        t.setColorRGBA_I(rgb,0);
        t.addVertex(x,y,z);
        t.setColorRGBA_I(rgb,alpha);
        t.addVertex(mid,y-w,z);
    }
}
