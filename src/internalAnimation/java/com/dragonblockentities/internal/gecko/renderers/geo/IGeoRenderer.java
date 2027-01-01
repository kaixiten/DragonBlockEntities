package com.dragonblockentities.internal.gecko.renderers.geo;

import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import com.dragonblockentities.internal.gecko.core.util.Color;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoQuad;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoVertex;
import com.dragonblockentities.internal.gecko.model.provider.GeoModelProvider;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

import javax.vecmath.Matrix3f;
import javax.vecmath.Matrix4f;
import javax.vecmath.Vector3f;

public interface IGeoRenderer<T> {
    public static MatrixStack MATRIX_STACK = new MatrixStack();

    default void render(GeoModel model, T animatable, float partialTicks, float red, float green, float blue,
                        float alpha) {
        // DBE shares a context with DBC, the inventory preview and the HUD.
        // Never rely on a second OpenGL state cache that they cannot update.
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_POLYGON_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(org.lwjgl.opengl.GL12.GL_RESCALE_NORMAL);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            renderEarly(model, animatable, partialTicks, red, green, blue, alpha);
            renderLate(model, animatable, partialTicks, red, green, blue, alpha);
            Tessellator tess = Tessellator.instance;
            tess.startDrawing(GL11.GL_QUADS);
            try {
                for (GeoBone group : model.topLevelBones) {
                    renderRecursively(tess, animatable, group, red, green, blue, alpha);
                }
            } finally {
                tess.draw();
            }
            renderAfter(model, animatable, partialTicks, red, green, blue, alpha);
        } finally {
            GL11.glPopAttrib();
        }
    }

    default boolean isBoneRenderOverriden(T animatable, GeoBone bone) {
        return false;
    }

    default void drawOverridenBone(T animatable, GeoBone bone) {

    }

    default void renderRecursively(Tessellator builder, T animatable, GeoBone bone, float red, float green, float blue,
                                   float alpha) {
        MATRIX_STACK.push();

        MATRIX_STACK.translate(bone);
        MATRIX_STACK.moveToPivot(bone);
        MATRIX_STACK.rotate(bone);
        MATRIX_STACK.scale(bone);
        MATRIX_STACK.moveBackFromPivot(bone);

        if (isBoneRenderOverriden(animatable, bone)) {
            drawOverridenBone(animatable, bone);
            MATRIX_STACK.pop();
            return;
        }

        if (!bone.isHidden()) {
            for (GeoCube cube : bone.childCubes) {
                MATRIX_STACK.push();
                GL11.glPushMatrix();
                try {
                    renderCube(builder, cube, red, green, blue, alpha);
                } catch (Exception e) {
                    throw new IllegalStateException("Cannot render DBE geometry", e);
                } finally {
                    GL11.glPopMatrix();
                    MATRIX_STACK.pop();
                }
            }
        }
        if (!bone.childBonesAreHiddenToo()) {
            for (GeoBone childBone : bone.childBones) {
                renderRecursively(builder, animatable, childBone, red, green, blue, alpha);
            }
        }

        MATRIX_STACK.pop();
    }

    default void renderCube(Tessellator builder, GeoCube cube, float red, float green, float blue, float alpha) {
        MATRIX_STACK.moveToPivot(cube);
        MATRIX_STACK.rotate(cube);
        MATRIX_STACK.moveBackFromPivot(cube);

        boolean flat = cube.size.x == 0 || cube.size.y == 0 || cube.size.z == 0;
        if (flat) {
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(-1.0F, -10.0F);
        }

        final Matrix3f n = MATRIX_STACK.getNormalMatrix();
        final Matrix4f m = MATRIX_STACK.getModelMatrix();
        for (GeoQuad quad : cube.quads) {
            if (quad == null) continue;
            float x = quad.normal.getX(), y = quad.normal.getY(), z = quad.normal.getZ();
            float nx = n.m00*x + n.m01*y + n.m02*z;
            float ny = n.m10*x + n.m11*y + n.m12*z;
            float nz = n.m20*x + n.m21*y + n.m22*z;

            /*
             * Fix shading dark shading for flat cubes + compatibility wish Optifine shaders
             */
            if ((cube.size.y == 0 || cube.size.z == 0) && nx < 0) {
                nx *= -1;
            }
            if ((cube.size.x == 0 || cube.size.z == 0) && ny < 0) {
                ny *= -1;
            }
            if ((cube.size.x == 0 || cube.size.y == 0) && nz < 0) {
                nz *= -1;
            }

            // Both attributes stay constant for the four vertices of this face.
            builder.setColorRGBA_F(red, green, blue, alpha);
            builder.setNormal(nx, ny, nz);
            for (GeoVertex vertex : quad.vertices) {
                Vector3f v = vertex.position;
                // Position w=1, same multiplication order as Matrix4f.transform.
                float px = m.m00*v.x + m.m01*v.y + m.m02*v.z + m.m03;
                float py = m.m10*v.x + m.m11*v.y + m.m12*v.z + m.m13;
                float pz = m.m20*v.x + m.m21*v.y + m.m22*v.z + m.m23;
                builder.addVertexWithUV(px, py, pz, vertex.textureU, vertex.textureV);
            }
        }

        if (flat) {
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(0.0F, 0.0F);
        }
    }

    /*
    (-0.4095761, 0.5882118, 0.70710677, 1.0)
    (0.409576, 1.1617882, 0.70710677, 1.0)
    (0.0039961934, 1.7410161, -5.9604645E-8, 1.0)
    (-0.81515586, 1.1674397, -5.9604645E-8, 1.0)
    (-0.003996223, 0.008983791, -5.9604645E-8, 1.0)
    (0.81515586, 0.5825603, -5.9604645E-8, 1.0)
    (0.40957603, 1.1617882, -0.7071068, 1.0)
    (-0.40957603, 0.5882118, -0.7071068, 1.0)
     */
    @SuppressWarnings("rawtypes")
    GeoModelProvider getGeoModelProvider();

    ResourceLocation getTextureLocation(T instance);

    default void renderEarly(GeoModel model, T animatable, float ticks, float red, float green, float blue, float alpha) {
    }

    default void renderLate(GeoModel model, T animatable, float ticks, float red, float green, float blue, float alpha) {
    }

    default void renderAfter(GeoModel model, T animatable, float ticks, float red, float green, float blue, float alpha) {
    }

    default Color getRenderColor(T animatable, float partialTicks) {
        return Color.ofRGBA(255, 255, 255, 255);
    }

    default Integer getUniqueID(T animatable) {
        return animatable.hashCode();
    }
}
