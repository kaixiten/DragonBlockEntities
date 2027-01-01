package com.dragonblockentities.client;

import java.util.Map;
import java.util.WeakHashMap;

import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

/** World-space strokes for lateral slips and the horizontal grab drive. */
final class SpeedLines {
    private static final int INK = 0x000000;
    // The grip watcher clears on release. Retain only an id, never a victim or world.
    private static final Map<DbeMobEntity, Grip> GRIPS = new WeakHashMap<>();
    private static final class Grip {
        int id, seen;
        boolean released;
    }

    static void draw(DbeMobEntity mob, double vx, double vy, double vz, float part) {
        String action = mob.getCurrentAction();
        if (mob.isActionLocked() && ("evade_left".equals(action) || "evade_right".equals(action)
                || "angle_step".equals(action) || "evade_advance".equals(action))) {
            drawSlip(mob, vx, vy, vz, part);
        }
        // Use displacement, not head direction. The same renderer covers a
        // powered chase, a short intercept dash and a defensive breakaway.
        if (mob.steadyGlide() || mob.isActionLocked() && ("dash_front".equals(action)
                || "flight_punch".equals(action) || "flank_dash".equals(action)
                || "dodge".equals(action) || "air_retreat".equals(action))) {
            drawSlip(mob, vx, vy, vz, part);
        }
        if (mob.isActionLocked() && mob.isCasting() && "grab".equals(action)
                && mob.gripPartner() instanceof net.minecraft.entity.player.EntityPlayer)
            drawOrbit(mob, mob.gripPartner(), vx, vy, vz, part);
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
                stroke(t,front,yy,zz,length,width*2.35,(int)(94*fade));
                stroke(t,front,yy,zz,length,width,(int)(249*fade));
            }
            t.draw();
        }
    }

    // The player's collision body stays at the grip throughout a spin.
    // Follow the same angular motion as ThrowOrbit until the real launch.
    private static void drawOrbit(DbeMobEntity holder, Entity victim, double vx, double vy, double vz, float part) {
        if (holder.isInvisible() || victim.isInvisible() || victim.isDead || holder.grabLift(part) < .68) return;
        double x = holder.lastTickPosX + (holder.posX-holder.lastTickPosX)*part;
        double z = holder.lastTickPosZ + (holder.posZ-holder.lastTickPosZ)*part;
        double y = holder.lastTickPosY + (holder.posY-holder.lastTickPosY)*part - vy + holder.height*.84;
        double dx = victim.lastTickPosX + (victim.posX-victim.lastTickPosX)*part - x;
        double dz = victim.lastTickPosZ + (victim.posZ-victim.lastTickPosZ)*part - z;
        x -= vx;
        z -= vz;
        if (x*x+y*y+z*z > 48*48 || dx*dx+dz*dz > 3.24) return;
        double heading = Math.atan2(dz,dx) + Math.toRadians(holder.grabYaw(part));
        double rate = Math.toRadians(holder.grabYaw(part-1)-holder.grabYaw(part));
        if (rate < .08 || rate > 1.6) return;
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x,y,z);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            for (int i=0; i<10; i++) {
                double radius = .60 + victim.height*(.31+.089*(i%7));
                double up = .35*Math.sin(i*2.39) + .10;
                double front = heading + .22 + .085*(i%4);
                for (int layer=0; layer<2; layer++) {
                    double width = layer==0 ? .034 : .014;
                    for (int j=0;j<9;j++) {
                        double a=front + rate*j*.14, b=a + rate*.14;
                        double ax=radius*Math.cos(a), az=radius*Math.sin(a);
                        double bx=radius*Math.cos(b), bz=radius*Math.sin(b);
                        t.setColorRGBA_I(INK,(int)((layer==0?114:226)*(9-j)/9.));
                        t.addVertex(ax,up+width,az);
                        t.addVertex(ax,up-width,az);
                        t.setColorRGBA_I(INK,(int)((layer==0?114:226)*(8-j)/9.));
                        t.addVertex(bx,up-width,bz);
                        t.addVertex(bx,up+width,bz);
                    }
                }
            }
            t.draw();
        }
    }

    // Both passive and earned slips use the same clips. Follow actual client
    // displacement so camera rotation and a blocked route cannot flip the trail.
    private static void drawSlip(DbeMobEntity mob, double vx, double vy, double vz, float part) {
        if (mob.isInvisible() || !mob.isEntityAlive()) return;
        double dx = mob.posX - mob.lastTickPosX, dz = mob.posZ - mob.lastTickPosZ;
        double speed = Math.hypot(dx, dz);
        boolean rush = mob.steadyGlide() || mob.flyingPose() && speed > .45;
        if (speed < (rush ? .18 : .045) || speed > (rush ? 2.95 : 1.25)) return;
        double x = mob.lastTickPosX + dx*part - vx;
        double y = mob.lastTickPosY + (mob.posY-mob.lastTickPosY)*part - vy - mob.yOffset;
        double z = mob.lastTickPosZ + dz*part - vz;
        if (x*x + y*y + z*z > 64*64) return;
        double h = Math.max(.8, mob.height), power = Math.min(1, speed/.175);
        double clock = mob.ticksExisted + part;
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x,y+h*.5,z);
            GL11.glRotated(Math.toDegrees(Math.atan2(-dz,dx)),0,1,0);
            if (rush) GL11.glRotated(Math.toDegrees(Math.atan2(mob.posY-mob.lastTickPosY,speed)),0,0,1);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            // Keep the face clear and taper the black strokes at both ends.
            for (int i=0; i<15; i++) {
                double age = clock*.17 + i*.382;
                age -= Math.floor(age);
                double fade = power * Math.min(1, Math.min(age, 1-age)*6);
                double up = h*(-.41 + .051*i + .014*Math.sin(4*i));
                double side = Math.sin(i*2.4) * (.38*mob.width+.08);
                double front = .25 - .45*age + .09*(i%3);
                double length = (.94+.19*(i%6))*(.68+.5*power);
                if (rush) length *= 1.35 + .55*Math.min(1.6,speed);
                double width = (.013+.005*(i%3))*Math.min(1.45,h/1.8);
                stroke(t,front,up,side,length,width*2.35,(int)(214*fade));
                stroke(t,front,up,side,length*.93,width,(int)(255*fade));
            }
            t.draw();
        }
    }

    private static void stroke(Tessellator t, double x, double y, double z, double len,
                               double w, int alpha) {
        double tail = x-len, mid = x-.18*len;
        t.setColorRGBA_I(INK,0);
        t.addVertex(tail,y,z);
        t.setColorRGBA_I(INK,alpha);
        t.addVertex(mid,y+w,z);
        t.setColorRGBA_I(INK,0);
        t.addVertex(x,y,z);
        t.setColorRGBA_I(INK,alpha);
        t.addVertex(mid,y-w,z);
    }
}
