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
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT | GL11.GL_ENABLE_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            // Local X,Y span the face. Local +Z always points out of the material.
            if (patch.floor) GL11.glRotatef(90, 1, 0, 0);
            else if (patch.eastWest) GL11.glRotatef(-90, 0, 1, 0);
            GL11.glScalef(1, 1, patch.floor || patch.eastWest ? -patch.sign : patch.sign);
            GL11.glTranslated(0, 0, patch.depth + .006);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            patch.cracks(age, opacity * Math.min(1, (hit.duration() - age) / 12));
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
        int x = x(a), y = y(b), z = z(a, b);
        if (!world.blockExists(x, y, z)) return false;
        Block block = world.getBlock(x, y, z);
        return block.isOpaqueCube() && block.renderAsNormalBlock()
            && !world.getBlock(x + (eastWest ? sign : 0), y + (floor ? 1 : 0),
                    z + (!eastWest && !floor ? sign : 0)).getMaterial().blocksMovement();
    }

    private void cracks(float age, float alpha) {
        FracturePattern.bind(seed);
        double radius = RADIUS * Math.min(1, .46 + age * .27);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setColorRGBA_I(0xffffff, (int)(255 * alpha));
        for (int a = MathHelper.floor_double(u - radius); a < u + radius; a++) {
            for (int b = MathHelper.floor_double(v - radius); b < v + radius; b++) {
                if (!exposed(a, b)) continue;
                double x0 = Math.max(-radius, a-u), x1 = Math.min(radius, a+1-u);
                double y0 = Math.max(-radius, b-v), y1 = Math.min(radius, b+1-v);
                corner(t, x0, y0, radius);
                corner(t, x1, y0, radius);
                corner(t, x1, y1, radius);
                corner(t, x0, y1, radius);
            }
        }
        t.draw();
    }

    private static void corner(Tessellator t, double x, double y, double radius) {
        t.addVertexWithUV(x, y, 0, .5 + x / (2 * radius), .5 + y / (2 * radius));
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
