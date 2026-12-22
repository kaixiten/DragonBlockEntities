package com.dragonblockentities.client;

import com.dragonblockentities.lib.DbeLog;
import com.dragonblockentities.lib.ModVars;
import java.io.IOException;
import java.io.InputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;
import org.apache.commons.io.IOUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

/** A single lazy, client-only program shared by all God auras. */
final class GodAuraShader {
    private static final ResourceLocation FLOW = new ResourceLocation(ModVars.MOD_ID, "textures/effect/god_flow.png");
    private static final String VERTEX = "#version 120\nvarying vec2 point;\n"
        + "void main(){ gl_Position=ftransform(); point=gl_MultiTexCoord0.xy; }";
    private static int program = Boolean.getBoolean("dbe.godAuraFixed") ? -1 : 0;
    private static int seconds, power, focus;

    private GodAuraShader() {}

    static boolean begin(float time, float opacity, boolean charging) {
        // Never replace another renderer's program, including shader-pack passes.
        if (program < 0 || !GLContext.getCapabilities().OpenGL20
                || GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) != 0) return false;
        if (program == 0) {
            try {
                program = link();
                seconds = GL20.glGetUniformLocation(program,"seconds");
                power = GL20.glGetUniformLocation(program,"power");
                focus = GL20.glGetUniformLocation(program,"focus");
                DbeLog.info("God aura shader ready");
            } catch (IOException | RuntimeException failure) {
                DbeLog.warn("God aura falling back to the filtered atlas", failure);
                program = -1;
                return false;
            }
        }
        Minecraft.getMinecraft().getTextureManager().bindTexture(FLOW);
        GL20.glUseProgram(program);
        GL20.glUniform1f(seconds, time*.05f);
        GL20.glUniform1f(power, opacity);
        GL20.glUniform1f(focus, charging ? 1 : 0);
        return true;
    }

    static void end() {
        GL20.glUseProgram(0);
    }

    private static int link() throws IOException {
        String source;
        try (InputStream in = GodAuraShader.class.getResourceAsStream("/assets/dragonblockentities/shaders/god_aura.fsh")) {
            if (in == null) throw new IOException("Missing god_aura.fsh");
            source = IOUtils.toString(in,"UTF-8");
        }
        int id = GL20.glCreateProgram();
        try {
            attach(id,GL20.GL_VERTEX_SHADER,VERTEX);
            attach(id,GL20.GL_FRAGMENT_SHADER,source);
            GL20.glLinkProgram(id);
            if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == 0)
                throw new IllegalStateException(GL20.glGetProgramInfoLog(id,2048));
            return id;
        } catch (RuntimeException failure) {
            GL20.glDeleteProgram(id);
            throw failure;
        }
    }

    private static void attach(int id, int type, String source) {
        int shader = GL20.glCreateShader(type);
        try {
            GL20.glShaderSource(shader,source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader,GL20.GL_COMPILE_STATUS) == 0)
                throw new IllegalStateException(GL20.glGetShaderInfoLog(shader,2048));
            GL20.glAttachShader(id,shader);
        } finally {
            GL20.glDeleteShader(shader);
        }
    }
}
