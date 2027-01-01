package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiImpact;
import java.util.Random;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Blocks;
import net.minecraft.util.IIcon;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/** Decal and loose chips in the plane of an existing terrain contact. No block edits or particles. */
final class DbeFracture {
    private static final double RADIUS = 1.32;
    private final World world;
    private final boolean floor, eastWest;
    private final int sign, plane, face;
    private final double u, v, depth;
    private final int seed;

    private DbeFracture(DbeKiImpact hit) {
        world = hit.worldObj;
        seed = hit.getEntityId();
        floor = hit.kind() == DbeKiImpact.FLOOR;
        // Yaw points against the inward velocity. Snap oblique impacts to the dominant face.
        int axis = Math.round(hit.rotationYaw / 90) & 3;
        eastWest = !floor && (axis & 1) != 0;
        sign = floor || axis == 0 || axis == 3 ? 1 : -1;
        face = floor ? 1 : eastWest ? (sign > 0 ? 5 : 4) : (sign > 0 ? 3 : 2);
        u = eastWest ? hit.posZ : hit.posX;
        v = floor ? hit.posZ : hit.posY;
        double coordinate = floor ? hit.posY : eastWest ? hit.posX : hit.posZ;
        plane = (int)Math.round(coordinate);
        depth = (plane - coordinate) * sign;
    }

    static void draw(DbeKiImpact hit, float partial, float opacity) {
        float age = hit.ticksExisted + partial;
        if (age >= hit.duration()) return;
        DbeFracture patch = new DbeFracture(hit);
        if (Math.abs(patch.depth) > .17) return;
        int a = MathHelper.floor_double(patch.u), b = MathHelper.floor_double(patch.v);
        if (!patch.exposed(a, b)) return;
        boolean rock = hit.kind() == DbeKiImpact.ROCK;
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT | GL11.GL_ENABLE_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            // Local X,Y span the face. Local +Z always points out of the material.
            if (patch.floor) GL11.glRotatef(90, 1, 0, 0);
            else if (patch.eastWest) GL11.glRotatef(-90, 0, 1, 0);
            GL11.glScalef(1, 1, patch.floor || patch.eastWest ? -patch.sign : patch.sign);
            GL11.glTranslated(0, 0, patch.depth + .006);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            if (rock) {
                patch.plate(hit.radius(), age, opacity * Math.min(1, (hit.duration() - age) / 20));
                if (age < 24) patch.debris(age,hit.radius());
            } else patch.cracks(age, opacity * Math.min(1, (hit.duration() - age) / 12));
            if (age < 13) patch.chips(a, b, age, opacity);
        } finally {
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private int x(int a) { return eastWest ? plane - (sign > 0 ? 1 : 0) : a; }
    private int y(int b) { return floor ? plane - 1 : b; }
    private int z(int a, int b) { return floor ? b : eastWest ? a : plane - (sign > 0 ? 1 : 0); }

    // Restrict the mask to actual full block faces. Re-read while fading so mining
    // or placing a neighbouring block cannot leave a floating piece of the decal.
    private boolean exposed(int a, int b) {
        return exposed(a,b,0);
    }

    private boolean exposed(int a, int b, int offset) {
        int x = x(a) + (eastWest ? sign*offset : 0), y = y(b), z = z(a, b) + (!floor && !eastWest ? sign*offset : 0);
        int fx=x+(eastWest ? sign : 0), fy=y+(floor ? 1 : 0), fz=z+(!eastWest && !floor ? sign : 0);
        if (!world.blockExists(x, y, z) || !world.blockExists(fx,fy,fz)) return false;
        Block block = world.getBlock(x, y, z);
        return block.isOpaqueCube() && block.renderAsNormalBlock()
            && !world.getBlock(fx,fy,fz).getMaterial().blocksMovement();
    }

    // Expose the cracks from the contact outwards. UVs stay fixed as the wave
    // advances, even where the cliff steps back a few blocks.
    private void plate(double radius, float age, float alpha) {
        FracturePattern.bind(seed, true);
        double front = 1.5 + age*1.72;
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int a=MathHelper.floor_double(u-radius); a<u+radius; a++) {
            for (int b=MathHelper.floor_double(v-radius); b<v+radius; b++) {
                double r=Math.hypot(a+.5-u,b+.5-v);
                if (r>radius+.6 || r>=front) continue;
                int offset=nearestFace(a,b);
                if (offset==Integer.MIN_VALUE) continue;
                t.setColorRGBA_I(0xffffff,(int)(255*alpha*Math.min(1,front-r)));
                double x0=Math.max(-radius,a-u), x1=Math.min(radius,a+1-u);
                double y0=Math.max(-radius,b-v), y1=Math.min(radius,b+1-v);
                if (x1<=x0 || y1<=y0) continue;
                corner(t,x0,y0,radius,offset);
                corner(t,x1,y0,radius,offset);
                corner(t,x1,y1,radius,offset);
                corner(t,x0,y1,radius,offset);
            }
        }
        t.draw();
    }

    private int nearestFace(int a, int b) {
        if (exposed(a,b)) return 0;
        for (int d=1; d<=6; d++) {
            if (exposed(a,b,d)) return d;
            if (exposed(a,b,-d)) return -d;
        }
        return Integer.MIN_VALUE;
    }

    // One deterministic burst per impact, with gravity and no persistent particles.
    private void debris(float age, double radius) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Random r = new Random(seed);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int i=0; i<138; i++) {
            double angle=i*2.4, dist=radius*.87*Math.sqrt(r.nextDouble());
            double dt=age-dist/1.72, speed=.08+.21*r.nextDouble(), size=.07+.17*r.nextDouble();
            if (dt<0 || dt>14) continue;
            double x=(dist+dt*speed)*Math.cos(angle), y=(dist+dt*speed)*Math.sin(angle)+dt*(.23-dt*.038);
            double z=.1+dt*speed, dx=size*Math.cos(angle+dt), dy=size*Math.sin(angle+dt);
            t.setColorRGBA_I(i%3==0 ? 0xa5a7b3 : 0x363441,(int)(230*(1-dt/14)));
            t.addVertex(x-dx,y-dy,z); t.addVertex(x-.55*dy,y+.55*dx,z);
            t.addVertex(x+dx,y+dy,z); t.addVertex(x+.55*dy,y-.55*dx,z);
        }
        t.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    private void cracks(float age, float alpha) {
        FracturePattern.bind(seed, false);
        double radius = RADIUS * Math.min(1, .46 + age * .27);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setColorRGBA_I(0xffffff, (int)(255 * alpha));
        for (int a = MathHelper.floor_double(u - radius); a < u + radius; a++) {
            for (int b = MathHelper.floor_double(v - radius); b < v + radius; b++) {
                if (!exposed(a, b)) continue;
                double x0 = Math.max(-radius, a-u), x1 = Math.min(radius, a+1-u);
                double y0 = Math.max(-radius, b-v), y1 = Math.min(radius, b+1-v);
                corner(t, x0, y0, radius, 0);
                corner(t, x1, y0, radius, 0);
                corner(t, x1, y1, radius, 0);
                corner(t, x0, y1, radius, 0);
            }
        }
        t.draw();
    }

    private static void corner(Tessellator t, double x, double y, double radius, int offset) {
        t.addVertexWithUV(x, y, offset, .5 + x / (2 * radius), .5 + y / (2 * radius));
    }

    private void chips(int a, int b, float age, float alpha) {
        int x = x(a), y = y(b), z = z(a,b);
        Block material = world.getBlock(x, y, z);
        IIcon tile = material.getIcon(world, x, y, z, face);
        if (tile == null) return;
        int color = material.colorMultiplier(world, x, y, z);
        IIcon soil = material == Blocks.grass ? material.getIcon(world, x, y, z, 0) : null;
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        Random r = new Random(seed * 8191L);
        GL11.glDepthMask(true);
        for (int i = 0; i < 9; i++) {
            double angle = (i + r.nextDouble() * .64) * (Math.PI * 2 / 9);
            double travel = .078 + r.nextDouble() * .031;
            double launch = .15 + r.nextDouble() * .078;
            double size = .058 + r.nextDouble() * .076;
            float spin = (float)(age * (12 + r.nextDouble() * 22) + 37 * i);
            double h = age * (launch - .019 * age);
            if (h < 0) continue;
            double away = Math.min(1.12, .15 + travel * age);
            double lateral = Math.cos(angle) * away;
            double up = Math.sin(angle) * away;
            double across = floor ? up : h + up * .57;
            double out = floor ? h + .08 : .12 + age * travel * .68;
            double scale = size * Math.min(1, h * 6 + .16) * Math.min(1, alpha);
            GL11.glPushMatrix();
            GL11.glTranslated(lateral, across, out);
            GL11.glRotatef(spin, 1, .3f, .65f);
            GL11.glScaled(scale, scale * .68, scale * .83);
            boolean earth = soil != null && i % 3 != 0;
            chip(earth ? soil : tile, earth ? 0xffffff : color, (i * 5) % 12, (i * 7) % 12);
            GL11.glPopMatrix();
        }
    }

    private static final int[][] FACES = {
        {0,1,3,2}, {4,6,7,5}, {0,4,5,1}, {2,3,7,6}, {0,2,6,4}, {1,5,7,3}
    };
    private static final float[] LIGHT = {.63f, .88f, .46f, .94f, .55f, .74f};

    private static void chip(IIcon tile, int color, int u, int v) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int f = 0; f < FACES.length; f++) {
            float l = LIGHT[f] / 255;
            t.setColorOpaque_F(((color >> 16) & 255) * l, ((color >> 8) & 255) * l, (color & 255) * l);
            for (int j = 0; j < 4; j++) {
                int p = FACES[f][j];
                t.addVertexWithUV((p & 1) == 0 ? -1 : 1, (p & 2) == 0 ? -1 : 1, (p & 4) == 0 ? -1 : 1,
                    tile.getInterpolatedU(u + (j == 1 || j == 2 ? 4 : 0)), tile.getInterpolatedV(v + (j >= 2 ? 4 : 0)));
            }
        }
        t.draw();
    }
}
