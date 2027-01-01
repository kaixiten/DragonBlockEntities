package com.dragonblockentities.client;

import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** A small shared set of fracture masks. The undamaged material shows through each plate. */
final class FracturePattern {
    private static final int SIZE = 256, SPOKES = 9;
    private static final ResourceLocation[] MASKS = new ResourceLocation[8];

    private FracturePattern() {}

    static void bind(int id, boolean rock) {
        int index = (id & 3) + (rock ? 4 : 0);
        if (MASKS[index] == null) {
            DynamicTexture texture = new DynamicTexture(SIZE, SIZE);
            Random random = new Random(71311L + index * 331L);
            if (rock) plate(texture.getTextureData(), random);
            else generate(texture.getTextureData(), random);
            texture.updateDynamicTexture();
            MASKS[index] = Minecraft.getMinecraft().getTextureManager()
                    .getDynamicTextureLocation("dbe_fracture", texture);
            Minecraft.getMinecraft().getTextureManager().bindTexture(MASKS[index]);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        } else {
            Minecraft.getMinecraft().getTextureManager().bindTexture(MASKS[index]);
        }
    }

    // A recessed disc seen from below. The broken upper edge casts a wider
    // shadow than the lower edge. Keep the seams narrow at mountain scale.
    private static void plate(int[] pixels, Random random) {
        double phase = random.nextDouble() * Math.PI;
        for (int y=0; y<SIZE; y++) for (int x=0; x<SIZE; x++) {
            double u=x-128, v=y-128, angle=Math.atan2(v,u);
            double r=Math.sqrt(u*u+v*v) + 1.5*Math.sin(angle*11+phase) + .8*Math.sin(angle*23);
            double rim=111 + 7*Math.sin(angle) + 3*Math.cos(angle+phase);
            if (r>rim+1) continue;
            int color = 0x64435273;
            if (r>rim-1) color = v>0 ? 0x91252a3a : 0x96a7aabb;
            else if (r>99) color = v>0 ? 0xf6080912 : 0xdc18151b;
            else if (r>97) color = 0xcd161222;
            pixels[y*SIZE+x]=color;
        }
        double[] xs=new double[SPOKES], ys=new double[SPOKES];
        for (int i=0; i<SPOKES; i++) {
            double a=phase+(i+random.nextDouble()*.5)*Math.PI*2/SPOKES;
            double x=128, y=128;
            for (int j=0; j<4; j++) {
                double r=j==3 ? 100 : 19+25*j+random.nextDouble()*14;
                double bend=a+(random.nextDouble()-.5)*.33;
                double u=128+r*Math.cos(bend), v=128+r*Math.sin(bend);
                seam(pixels,x,y,u,v,j==0 ? 1.65 : .56,.35);
                if (j==i%2+1) { xs[i]=u; ys[i]=v; }
                x=u; y=v;
            }
        }
        for (int i=0; i<SPOKES; i++) {
            int n=(i+1)%SPOKES;
            link(pixels,xs[i],ys[i],xs[n],ys[n],.31,random);
        }
    }

    private static void generate(int[] pixels, Random random) {
        double[][] x = new double[SPOKES][6], y = new double[SPOKES][6];
        double[] radius = {0, 19, 42, 67, 97, 114};
        double[] width = {4.8, 2.6, 1.9, 1.6, 1.05, .15};
        double phase = random.nextDouble() * 6.28;
        for (int i = 0; i < SPOKES; i++) {
            double angle = phase + (i + random.nextDouble() * .44) * (2 * Math.PI / SPOKES);
            for (int j = 0; j < radius.length; j++) {
                double a = angle + (random.nextDouble() - .5) * .29;
                double r = radius[j] * (.88 + random.nextDouble() * .19);
                x[i][j] = 128 + Math.cos(a) * r;
                y[i][j] = 128 + Math.sin(a) * r;
            }
        }
        // Broken facets inside the rim still show the underlying block texture. Dark
        // wedges along the outer lip give the impression of a shallow indentation.
        for (int i = 0; i < SPOKES; i++) {
            int n = (i + 1) % SPOKES;
            double ax = x[i][4], ay = y[i][4], bx = x[n][4], by = y[n][4];
            double mx = (ax+bx)*.5, my = (ay+by)*.5;
            double bulge = 1.01 + random.nextDouble() * .14;
            double tx = 128 + (mx-128)*bulge, ty = 128 + (my-128)*bulge;
            int shade = 26 + random.nextInt(48);
            for (int j = 0; j < 4; j++) {
                int tint = ((shade + (3-j)*11) << 24) | 0x12111a;
                if (j != 0) facet(pixels, x[i][j], y[i][j], x[n][j], y[n][j], x[i][j+1], y[i][j+1], tint);
                facet(pixels, x[i][j+1], y[i][j+1], x[n][j], y[n][j], x[n][j+1], y[n][j+1], tint);
            }
            facet(pixels, ax,ay, bx,by, tx,ty, (shade << 24) | 0x12111a);
            double lip = 1.02 + random.nextDouble() * .12;
            double ox = 128 + (tx-128)*lip, oy = 128 + (ty-128)*lip;
            facet(pixels, ax,ay, tx,ty, ox,oy, 0xcf101013);
            facet(pixels, bx,by, tx,ty, ox,oy, 0xbe0c0c12);
            seam(pixels, ax,ay,tx,ty,1.15,2.65);
            seam(pixels, tx,ty,bx,by,2.65,.87);
            if (i % 2 == 0) seam(pixels, ox,oy, bx,by,1.05,.15);
        }
        for (int i = 0; i < SPOKES; i++) {
            for (int j = 1; j < radius.length; j++)
                seam(pixels, x[i][j-1], y[i][j-1], x[i][j], y[i][j], width[j-1], width[j]);
            // Connect neighbouring spokes at different depths. Leave the outside edge broken.
            int next = (i + 1) % SPOKES;
            int j = 1 + random.nextInt(3);
            link(pixels, x[i][j], y[i][j], x[next][j], y[next][j], 1.15, random);
            if (j == 1 && i % 2 == 0)
                link(pixels, x[i][3], y[i][3], x[next][2], y[next][2], .78, random);
            double dx = x[i][3] - 128, dy = y[i][3] - 128;
            seam(pixels, x[i][2], y[i][2], 128 + dx * .94 - dy * .28, 128 + dy * .94 + dx * .28, 1.2, .1);
        }
    }

    private static void facet(int[] pixels, double x, double y, double a, double b, double u, double v, int color) {
        int right = Math.min(SIZE-1, (int)Math.max(x, Math.max(a,u)));
        int bottom = Math.min(SIZE-1, (int)Math.max(y, Math.max(b,v)));
        int left = Math.max(0, (int)Math.min(x, Math.min(a,u)));
        for (int j = Math.max(0, (int)Math.min(y, Math.min(b,v))); j <= bottom; j++) {
            for (int i = left; i <= right; i++) {
                double ab = (i-x)*(b-y) - (j-y)*(a-x);
                double bc = (i-a)*(v-b) - (j-b)*(u-a);
                double ca = (i-u)*(y-v) - (j-v)*(x-u);
                if ((ab >= 0 && bc >= 0 && ca >= 0) || (ab <= 0 && bc <= 0 && ca <= 0))
                    pixels[j * SIZE + i] = color;
            }
        }
    }

    private static void link(int[] pixels, double x, double y, double u, double v, double w, Random random) {
        double a = (x + u) * .5 + random.nextDouble() * 13 - 6.5;
        double b = (y + v) * .5 + random.nextDouble() * 13 - 6.5;
        seam(pixels, x, y, a, b, w, w * .72);
        seam(pixels, a, b, u, v, w * .72, w);
    }

    // Taper the dark seam and put a thin chip of reflected light on just one lip.
    private static void seam(int[] pixels, double x, double y, double u, double v, double start, double end) {
        double dx = u - x, dy = v - y, lengthSq = dx * dx + dy * dy;
        int right = Math.min(SIZE - 1, (int)Math.max(x, u) + 8);
        int bottom = Math.min(SIZE - 1, (int)Math.max(y, v) + 8);
        for (int j = Math.max(0, (int)Math.min(y, v) - 8); j <= bottom; j++) {
            for (int i = Math.max(0, (int)Math.min(x, u) - 8); i <= right; i++) {
                double t = Math.min(1, Math.max(0, ((i-x)*dx + (j-y)*dy) / lengthSq));
                double a = i - x - t*dx, b = j - y - t*dy;
                double edge = Math.sqrt(a*a + b*b) - (start + t*(end-start));
                int alpha = (int)Math.min(232, (1 - edge) * 224);
                int color = 0x0b0a0d;
                if (edge >= 1 && edge < 2.35 && b - a * .45 > 0) {
                    alpha = (int)((2.35 - edge) * 72);
                    color = 0xfff8e7;
                }
                int k = j * SIZE + i;
                if (alpha > (pixels[k] >>> 24)) pixels[k] = (alpha << 24) | color;
            }
        }
    }
}
