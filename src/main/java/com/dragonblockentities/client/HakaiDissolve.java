package com.dragonblockentities.client;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

/** Fixed-function dissolve in the captured body's frame, before individual
 * limbs rotate. Skin and lightmap stay on their original texture units. */
final class HakaiDissolve {
    static final float COLLAR = .65F, CONTACT = .32F, START = 13.8F;
    private static final int W = 128, H = 256;
    private static final float SPAN = 2.5F, HEIGHT = 1.6F, BELOW = .15F;
    private final FloatBuffer equation = BufferUtils.createFloatBuffer(4);
    private final ByteBuffer pixels = BufferUtils.createByteBuffer(W * H * 4);
    private final float[] times = new float[W * H];
    private int texture;
    private int lastStep = -1;
    private boolean unsupported;
    private static final int DEPTH_W=32;
    private int depthTexture, depthStep=-1;
    private ByteBuffer depth;
    private final boolean giant;

    HakaiDissolve() { this(false); }
    HakaiDissolve(boolean giant) { this.giant = giant; }

    // Horizontal distance is measured in body widths toward the caster and
    // height in body heights. Both the skin and the departing chips use this clock.
    static float arrival(double toward, double level) {
        double along = (toward - CONTACT) * 5.6;
        double vertical = (level - COLLAR) * (level > COLLAR ? 25 : 22);
        return Math.min(29.6F, START + (float)Math.sqrt(along * along + vertical * vertical));
    }

    // Stable multiscale variation keeps the broken edge attached to the body.
    private static float grain(int x, int y) {
        int n = x * 1619 + y * 31337;
        n = (n ^ (n >>> 13)) * 0x45d9f3b;
        return ((n ^ (n >>> 16)) & 255) / 255F - .5F;
    }

    private void prepare() {
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                float u = ((x + .5F) / W - .5F) * SPAN;
                float v = (y + .5F) / H * HEIGHT - BELOW;
                float time = giant ? HakaiPattern.front(u, v) : arrival(u, v);
                float noise = grain(x, y) * .55F + grain(x/3, y/3) * .92F + grain(x/7, y/7) * .85F;
                times[y * W + x] = Math.max(giant ? 12.8F : START, Math.min(29.6F, time + noise));
            }
        }
        texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, W, H, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer)null);
    }

    private void update(float age, boolean layered) {
        // Bound uploads on fast GPUs. Repeated JBRA passes share the same mask.
        int step = Math.round(age * 5);
        int key = (step << 1) | (layered ? 1 : 0);
        if (key == lastStep) return;
        pixels.clear();
        int index = 0;
        for (float time : times) {
            float remaining = time - step * .2F;
            int color;
            // Preserve a bright rim under bilinear filtering across zero alpha.
            if (giant) color = HakaiPattern.pixel(time, step * .2F, (index++ * 173 + (int)(time*197)), layered);
            else if (remaining < 0) color = 0xFFE1FF00;
            else if (remaining < .31F) color = 0xFFF0FFFF;
            else if (remaining < .84F) color = 0xD645FFFF;
            else if (remaining < 1.48F) color = 0x590EADFF;
            else color = 0x000000FF;
            pixels.put((byte)(color >>> 24)).put((byte)(color >>> 16)).put((byte)(color >>> 8)).put((byte)color);
        }
        pixels.flip();
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, W, H, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        lastStep = key;
    }

    private void coordinate(int axis, double x, double y, double z, double w) {
        equation.clear();
        equation.put((float)x).put((float)y).put((float)z).put((float)w);
        equation.flip();
        GL11.glTexGeni(axis, GL11.GL_TEXTURE_GEN_MODE, GL11.GL_EYE_LINEAR);
        GL11.glTexGen(axis, GL11.GL_EYE_PLANE, equation);
    }

    private boolean freeUnit() {
        return !GL11.glIsEnabled(GL11.GL_TEXTURE_2D) && !GL11.glIsEnabled(GL11.GL_TEXTURE_GEN_S)
                && !GL11.glIsEnabled(GL11.GL_TEXTURE_GEN_T) && !GL11.glIsEnabled(GL11.GL_TEXTURE_GEN_R)
                && !GL11.glIsEnabled(GL11.GL_TEXTURE_GEN_Q) && !GL11.glIsEnabled(GL11.GL_TEXTURE_1D)
                && !GL11.glIsEnabled(GL12.GL_TEXTURE_3D) && !GL11.glIsEnabled(GL13.GL_TEXTURE_CUBE_MAP);
    }

    // Only needed for the tall, multi-pass body. Never claim a busy unit.
    private void depthMask(float age, double x, double y, double z, float width, float height, double ax, double az) {
        if (GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS)<4) return;
        OpenGlHelper.setActiveTexture(GL13.GL_TEXTURE3);
        if (!freeUnit()) return;
        if (depthTexture==0) {
            depth=BufferUtils.createByteBuffer(DEPTH_W*DEPTH_W);
            depthTexture=GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,depthTexture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_ALPHA8,DEPTH_W,DEPTH_W,0,GL11.GL_ALPHA,
                    GL11.GL_UNSIGNED_BYTE,(ByteBuffer)null);
        } else GL11.glBindTexture(GL11.GL_TEXTURE_2D,depthTexture);
        int frame=Math.min(55,Math.round(age*5));
        if (frame!=depthStep) {
            depth.clear();
            for (int j=0; j<DEPTH_W; ++j) for (int i=0; i<DEPTH_W; ++i) {
                float u=(i+.5F)/DEPTH_W-.5F, v=((j+.5F)/DEPTH_W-.5F)*1.5F+.5F;
                depth.put((byte)Math.round(HakaiPattern.localOpacity(u,v,frame*.2F)*255));
            }
            depth.flip();
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D,0,0,0,DEPTH_W,DEPTH_W,GL11.GL_ALPHA,GL11.GL_UNSIGNED_BYTE,depth);
            depthStep=frame;
        }
        // The long axis follows the shoulder line, depth is perpendicular to it.
        // This also keeps a turned side head inside the illuminated volume.
        double dx=-az/width, dz=ax/width;
        coordinate(GL11.GL_S,dx,0,dz,.5-x*dx-z*dz);
        coordinate(GL11.GL_T,0,1/(1.5*height),0,(.25-y/height)/1.5);
        GL11.glTexEnvi(GL11.GL_TEXTURE_ENV,GL11.GL_TEXTURE_ENV_MODE,GL11.GL_MODULATE);
        GL11.glEnable(GL11.GL_TEXTURE_GEN_S);
        GL11.glEnable(GL11.GL_TEXTURE_GEN_T);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    // Caller owns the texture attribute stack. Never steal a shader's active unit.
    boolean apply(float age, double x, double y, double z, double ax, double az, float width, float height) {
        if (unsupported || !GLContext.getCapabilities().OpenGL13 || GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS) < 3
                || GLContext.getCapabilities().OpenGL20 && GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) != 0) return false;
        int unit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        try {
            OpenGlHelper.setActiveTexture(GL13.GL_TEXTURE2);
            if (!freeUnit()) return false;
            if (texture == 0) prepare();
            else GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            boolean layered = giant && height > 120;
            update(age, layered);
            double sx = ax / (width * SPAN), sz = az / (width * SPAN);
            coordinate(GL11.GL_S, sx, 0, sz, .5 - x * sx - z * sz);
            coordinate(GL11.GL_T, 0, 1 / (height * HEIGHT), 0, (BELOW - y / height) / HEIGHT);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL13.GL_COMBINE);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_COMBINE_RGB, GL11.GL_ADD);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_COMBINE_ALPHA, GL11.GL_MODULATE);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_SOURCE0_RGB, GL13.GL_PREVIOUS);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_SOURCE1_RGB, GL11.GL_TEXTURE);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_SOURCE0_ALPHA, GL13.GL_PREVIOUS);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_SOURCE1_ALPHA, GL11.GL_TEXTURE);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_OPERAND0_RGB, GL11.GL_SRC_COLOR);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_OPERAND1_RGB, GL11.GL_SRC_COLOR);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_OPERAND0_ALPHA, GL11.GL_SRC_ALPHA);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_OPERAND1_ALPHA, GL11.GL_SRC_ALPHA);
            if (giant) {
                // A giant's luminous armor can saturate the original additive player mask.
                // Fade the actual model color toward the burning surface before it opens.
                equation.clear();
                equation.put(0).put(0).put(0).put(HakaiPattern.tint(age));
                equation.flip();
                GL11.glTexEnv(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_COLOR, equation);
                GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_COMBINE_RGB, GL13.GL_INTERPOLATE);
                GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_SOURCE0_RGB, GL11.GL_TEXTURE);
                GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_SOURCE1_RGB, GL13.GL_PREVIOUS);
                GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_SOURCE2_RGB, GL13.GL_CONSTANT);
                GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_OPERAND2_RGB, GL11.GL_SRC_ALPHA);
            }
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL13.GL_RGB_SCALE, 1);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_ALPHA_SCALE, 1);
            GL11.glEnable(GL11.GL_TEXTURE_GEN_S);
            GL11.glEnable(GL11.GL_TEXTURE_GEN_T);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            if (layered) depthMask(age,x,y,z,width,height,ax,az);
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            unsupported = true;
            return false;
        } finally {
            OpenGlHelper.setActiveTexture(unit);
        }
    }
}
