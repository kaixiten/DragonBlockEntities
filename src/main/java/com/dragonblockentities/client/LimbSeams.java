package com.dragonblockentities.client;

import javax.vecmath.Matrix3f;
import javax.vecmath.Matrix4f;
import javax.vecmath.Point3f;
import javax.vecmath.Vector3f;

import net.minecraft.client.renderer.Tessellator;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoQuad;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoVertex;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

/** Extend adjacent sleeve/trouser edges into the open side of a bent joint.
 *  Scratch state belongs to one renderer. No edits to shared GeckoLib geometry. */
final class LimbSeams {
    private final End upper = new End(), lower = new End();
    private final Vector3f down = new Vector3f(), curve = new Vector3f(), normal = new Vector3f();
    private final Point3f start = new Point3f(), finish = new Point3f(), point = new Point3f();

    void draw(Tessellator t, GeoBone bone, Matrix4f parent, Matrix3f parentNormal, MatrixStack child,
              float red, float green, float blue, float alpha) {
        if (!("left_forearm".equals(bone.name) || "right_forearm".equals(bone.name)
                || "left_knee".equals(bone.name) || "right_knee".equals(bone.name))) return;
        if (bone.parent == null || bone.parent.isHidden()) return;
        float pivot = bone.rotationPointY / 16;
        if (!upper.bind(bone.parent, parent, parentNormal, pivot, true)
                || !lower.bind(bone, child.getModelMatrix(), child.getNormalMatrix(), pivot, false)) return;

        // Project the edge separation onto the bisector of the two limb axes.
        // Its sign distinguishes the open half from the overlapping inside.
        down.add(upper.up, lower.up);
        float length = down.length();
        if (length < .01F) return;
        down.scale(-1 / length);
        // Sagitta of the circular arc between matching corners. A quadratic
        // through that midpoint rounds only the bend, preserving the flat sides.
        curve.sub(lower.up, upper.up);
        curve.scale(2 / (2 + length));
        float limit = Math.max(upper.width, lower.width) * 1.5F;
        for (int side = 0; side < 4; side++) {
            upper.edge(side, 3, 2);
            lower.edge(side, 0, 1);
            float a = gap(upper.a, lower.a), b = gap(upper.b, lower.b);
            if (Math.max(a, b) < .0002F || Math.max(a, b) > limit) continue;
            // On the side panels the hinge often crosses the middle of a quad.
            // Clip there instead of laying a second skin over the closed half.
            float left = a < 0 ? a / (a - b) : 0;
            float right = b < 0 ? a / (a - b) : 1;
            t.setColorRGBA_F(red, green, blue, alpha);
            for (int i = 0; i < 4; i++) {
                End skin = i < 2 ? upper : lower;
                float from = i * .25F, to = from + .25F;
                vertex(t, skin, left, from);
                vertex(t, skin, right, from);
                vertex(t, skin, right, to);
                vertex(t, skin, left, to);
            }
        }
    }

    private float gap(Point3f a, Point3f b) {
        return (b.x-a.x)*down.x + (b.y-a.y)*down.y + (b.z-a.z)*down.z;
    }

    private void vertex(Tessellator t, End skin, float u, float f) {
        start.interpolate(upper.a, upper.b, u);
        finish.interpolate(lower.a, lower.b, u);
        point.interpolate(start, finish, f);
        point.scaleAdd(f * (1-f) * gap(start, finish), curve, point);
        normal.interpolate(upper.normal, lower.normal, f);
        if (normal.lengthSquared() < .0001F) normal.set(skin.normal);
        normal.normalize();
        t.setNormal(normal.x, normal.y, normal.z);

        // Each half samples its own adjacent edge strip. UV islands may be
        // mirrored or far apart on the atlas, especially on armour and boots.
        float inset = .002F + .16F * Math.min(f, 1-f);
        GeoVertex[] v = skin.face.vertices;
        float height = skin == upper ? 1 - inset : inset;
        t.addVertexWithUV(point.x, point.y, point.z,
                mix(mix(v[0].textureU, v[3].textureU, height), mix(v[1].textureU, v[2].textureU, height), u),
                mix(mix(v[0].textureV, v[3].textureV, height), mix(v[1].textureV, v[2].textureV, height), u));
    }

    private static float mix(float a, float b, float t) { return a + (b - a) * t; }

    private static final class End {
        final Point3f a = new Point3f(), b = new Point3f();
        final Vector3f up = new Vector3f(), normal = new Vector3f();
        final MatrixStack local = new MatrixStack();
        GeoCube cube;
        GeoQuad face;
        float width;
        boolean swapped;

        boolean bind(GeoBone bone, Matrix4f model, Matrix3f normals, float pivot, boolean upper) {
            cube = null;
            float best = Float.MAX_VALUE;
            // Select the solid piece ending nearest the hinge. Exclude flat
            // accessories, shoulder pads and distal parts of compound boots.
            for (int i = 0; i < bone.childCubes.size(); i++) {
                GeoCube part = bone.childCubes.get(i);
                GeoQuad[] q = part.quads;
                if (part.size.x <= 0 || part.size.y <= 0 || part.size.z <= 0
                        || q[0] == null || q[1] == null || q[2] == null || q[3] == null) continue;
                float distance = Math.abs(q[2].vertices[upper ? 3 : 0].position.y - pivot);
                if (distance < best) {
                    best = distance;
                    cube = part;
                }
            }
            if (cube == null) return false;
            width = Math.max(cube.size.x, cube.size.z) / 16;
            if (best > width) return false;
            // Mirroring can exchange the two physical X faces independently.
            swapped = cube.quads[0].vertices[0].position.x > cube.quads[1].vertices[0].position.x;
            local.getModelMatrix().set(model);
            local.getNormalMatrix().set(normals);
            if (cube.rotation.lengthSquared() > 0) {
                local.moveToPivot(cube);
                local.rotate(cube);
                local.moveBackFromPivot(cube);
            }
            up.set(0, 1, 0);
            local.getModelMatrix().transform(up);
            if (up.lengthSquared() < .0001F) return false;
            up.normalize();
            return true;
        }

        void edge(int side, int i, int j) {
            face = cube.quads[side < 2 && swapped ? 1-side : side];
            a.set(face.vertices[i].position);
            b.set(face.vertices[j].position);
            normal.set(face.normal.getX(), face.normal.getY(), face.normal.getZ());
            Matrix4f m = local.getModelMatrix();
            m.transform(a);
            m.transform(b);
            local.getNormalMatrix().transform(normal);
        }
    }
}
