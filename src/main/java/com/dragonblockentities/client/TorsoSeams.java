package com.dragonblockentities.client;

import javax.vecmath.Matrix4f;
import javax.vecmath.Point3f;
import javax.vecmath.Vector3f;

import net.minecraft.client.renderer.Tessellator;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoQuad;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoVertex;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

/** Skin only the matching rings of the split humanoid rig. All UVs stay on
 * their own faces, including the mirrored trouser legs. No extra belt cube. */
final class TorsoSeams {
    private final Matrix4f hip = new Matrix4f(), belt = new Matrix4f();
    private final Point3f v = new Point3f(), pinned = new Point3f();
    private final Vector3f n = new Vector3f();
    private GeoBone waist, chest;
    private float hipY, beltY;
    private Matrix4f rest;
    private float edge, pin;

    void begin() {
        waist = chest = null;
    }

    void joint(GeoBone b, Matrix4f parent) {
        if ("waist".equals(b.name) && b.parent != null && "root".equals(b.parent.name)) {
            waist = b;
            hipY = b.rotationPointY / 16;
            hip.set(parent);
        } else if ("UpBody".equals(b.name) && waist != null && b.parent == waist) {
            chest = b;
            beltY = b.rotationPointY / 16;
            belt.set(parent);
        } else if ("DownBody".equals(b.name)) {
            // Some source files visit legs before the chest.
            hip.set(parent);
        }
    }

    boolean draw(Tessellator t, GeoBone b, GeoCube c, MatrixStack stack,
                 float red, float green, float blue, float alpha) {
        boolean leg = "right_leg".equals(b.name) || "left_leg".equals(b.name);
        boolean torso = "body".equals(b.name) && chest != null && b.parent == chest;
        boolean pelvis = "pelvis".equals(b.name) && waist != null && b.parent == waist;
        if (!torso && !pelvis && !leg) return false;
        if (leg && (b.parent == null || !"DownBody".equals(b.parent.name)
                || b.parent.parent == null || !"root".equals(b.parent.parent.name))) return false;
        if (c.quads[2] == null || c.rotation.lengthSquared() > 0 || c.size.x < 2.5F
                || c.size.y < 2 || c.size.z < 2.5F) return false;

        edge = c.quads[2].vertices[leg ? 0 : 3].position.y;
        boolean split = torso && Math.abs(edge - beltY) < .001F;
        float y = leg ? b.rotationPointY / 16 : split ? beltY : hipY;
        if (Math.abs(edge - y) > .001F) return false;
        rest = split ? belt : hip;
        Matrix4f m = stack.getModelMatrix();
        if (rest.epsilonEquals(m, .00001F)) return false;

        // At extreme kicks/spins a fully pinned end would invert the quad.
        float dot = m.m01 * rest.m01 + m.m11 * rest.m11 + m.m21 * rest.m21;
        pin = Math.min(1, Math.max(0, (dot + .05F) * 1.8F));
        if (!leg) {
            float facing = m.m02 * rest.m02 + m.m12 * rest.m12 + m.m22 * rest.m22;
            pin = Math.min(pin, Math.max(0, (facing + .25F) * 2));
        }
        if (pin == 0) return false;
        t.setColorRGBA_F(red, green, blue, alpha);
        for (GeoQuad face : c.quads) {
            if (face == null) continue;
            n.set(face.normal.getX(), face.normal.getY(), face.normal.getZ());
            stack.getNormalMatrix().transform(n);
            t.setNormal(n.x,n.y,n.z);
            for (GeoVertex src : face.vertices) {
                transform(v,src.position,m);
                t.addVertexWithUV(v.x,v.y,v.z,src.textureU,src.textureV);
            }
        }
        return true;
    }

    // Repeat the exact same pinning for the wear layer while this cube is current.
    void transform(Point3f out, Vector3f src, Matrix4f m) {
        out.set(src);
        m.transform(out);
        if (Math.abs(src.y-edge) < .0001F) {
            pinned.set(src);
            rest.transform(pinned);
            out.interpolate(pinned,pin);
        }
    }
}
