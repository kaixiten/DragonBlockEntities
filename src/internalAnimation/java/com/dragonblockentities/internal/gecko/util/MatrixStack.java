package com.dragonblockentities.internal.gecko.util;

import org.lwjgl.util.vector.Quaternion;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;

import javax.vecmath.Matrix3f;
import javax.vecmath.Matrix4f;
import javax.vecmath.Vector3f;
import java.util.Arrays;

/**
 * Simple implementation of a matrix stack
 */
public class MatrixStack {
    // Only the live portion of the bone hierarchy needs matrices. Reuse a
    // stack slot after pop; consumers retaining a pose copy it during capture.
    private Matrix4f[] model = new Matrix4f[8];
    private Matrix3f[] normal = new Matrix3f[8];
    private int depth;
    private final Matrix4f tempModelMatrix = new Matrix4f(), rotation4 = new Matrix4f();
    private final Matrix3f tempNormalMatrix = new Matrix3f(), rotation3 = new Matrix3f();

    public MatrixStack() {
        model[0] = new Matrix4f();
        normal[0] = new Matrix3f();
        model[0].setIdentity();
        normal[0].setIdentity();
    }

    public Matrix4f getModelMatrix() { return model[depth]; }
    public Matrix3f getNormalMatrix() { return normal[depth]; }

    public void push() {
        int next = depth + 1;
        if (next == model.length) {
            model = Arrays.copyOf(model, next * 2);
            normal = Arrays.copyOf(normal, next * 2);
        }
        if (model[next] == null) {
            model[next] = new Matrix4f();
            normal[next] = new Matrix3f();
        }
        model[next].set(model[depth]);
        normal[next].set(normal[depth]);
        depth = next;
    }

    public void pop() {
        if (depth == 0) throw new IllegalStateException("A one level stack can't be popped!");
        depth--;
    }

    /* Translate */

    public void translate(float x, float y, float z) {
        if (x == 0 && y == 0 && z == 0) return;
        // Post-multiplication by a translation changes only column four.
        // Keep Matrix4f's left-to-right float order for bone and seam parity.
        Matrix4f m = model[depth];
        m.m03 = m.m00*x + m.m01*y + m.m02*z + m.m03;
        m.m13 = m.m10*x + m.m11*y + m.m12*z + m.m13;
        m.m23 = m.m20*x + m.m21*y + m.m22*z + m.m23;
        m.m33 = m.m30*x + m.m31*y + m.m32*z + m.m33;
    }

    public void translate(Vector3f vec) {
        translate(vec.x, vec.y, vec.z);
    }

    public void moveToPivot(GeoCube cube) {
        Vector3f pivot = cube.pivot;
        this.translate(pivot.x / 16, pivot.y / 16, pivot.z / 16);
    }

    public void moveBackFromPivot(GeoCube cube) {
        Vector3f pivot = cube.pivot;
        this.translate(-pivot.x / 16, -pivot.y / 16, -pivot.z / 16);
    }

    public void moveToPivot(GeoBone bone) {
        this.translate(bone.rotationPointX / 16, bone.rotationPointY / 16, bone.rotationPointZ / 16);
    }

    public void moveBackFromPivot(GeoBone bone) {
        this.translate(-bone.rotationPointX / 16, -bone.rotationPointY / 16, -bone.rotationPointZ / 16);
    }

    public void translate(GeoBone bone) {
        this.translate(-bone.getPositionX() / 16, bone.getPositionY() / 16, bone.getPositionZ() / 16);
    }

    /* Scale */

    public void scale(float x, float y, float z) {
        if (x == 1 && y == 1 && z == 1) return;
        this.tempModelMatrix.setIdentity();
        this.tempModelMatrix.m00 = x;
        this.tempModelMatrix.m11 = y;
        this.tempModelMatrix.m22 = z;

        model[depth].mul(this.tempModelMatrix);

        if (x < 0 || y < 0 || z < 0) {
            this.tempNormalMatrix.setIdentity();
            this.tempNormalMatrix.m00 = x < 0 ? -1 : 1;
            this.tempNormalMatrix.m11 = y < 0 ? -1 : 1;
            this.tempNormalMatrix.m22 = z < 0 ? -1 : 1;

            normal[depth].mul(this.tempNormalMatrix);
        }
    }

    public void scale(GeoBone bone) {
        this.scale(bone.getScaleX(), bone.getScaleY(), bone.getScaleZ());
    }

    /* Rotate */

    public void rotateX(float radian) {
        this.tempModelMatrix.setIdentity();
        this.tempModelMatrix.rotX(radian);

        this.tempNormalMatrix.setIdentity();
        this.tempNormalMatrix.rotX(radian);

        model[depth].mul(this.tempModelMatrix);
        normal[depth].mul(this.tempNormalMatrix);
    }

    public void rotateY(float radian) {
        this.tempModelMatrix.setIdentity();
        this.tempModelMatrix.rotY(radian);

        this.tempNormalMatrix.setIdentity();
        this.tempNormalMatrix.rotY(radian);

        model[depth].mul(this.tempModelMatrix);
        normal[depth].mul(this.tempNormalMatrix);
    }

    public void rotateZ(float radian) {
        this.tempModelMatrix.setIdentity();
        this.tempModelMatrix.rotZ(radian);

        this.tempNormalMatrix.setIdentity();
        this.tempNormalMatrix.rotZ(radian);

        model[depth].mul(this.tempModelMatrix);
        normal[depth].mul(this.tempNormalMatrix);
    }

    public void rotate(GeoBone bone) {
        if (bone.getRotationZ() != 0.0F) {
            this.rotateZ(bone.getRotationZ());
        }

        if (bone.getRotationY() != 0.0F) {
            this.rotateY(bone.getRotationY());
        }

        if (bone.getRotationX() != 0.0F) {
            this.rotateX(bone.getRotationX());
        }
    }

    public void rotate(GeoCube bone) {
        Vector3f rotation = bone.rotation;
        if (rotation.x == 0 && rotation.y == 0 && rotation.z == 0) return;
        Matrix4f matrix4f = rotation4;
        Matrix3f matrix3f = rotation3;

        this.tempModelMatrix.setIdentity();
        matrix4f.rotZ(rotation.z);
        this.tempModelMatrix.mul(matrix4f);

        matrix4f.rotY(rotation.y);
        this.tempModelMatrix.mul(matrix4f);

        matrix4f.rotX(rotation.x);
        this.tempModelMatrix.mul(matrix4f);

        this.tempNormalMatrix.setIdentity();
        matrix3f.rotZ(rotation.z);
        this.tempNormalMatrix.mul(matrix3f);

        matrix3f.rotY(rotation.y);
        this.tempNormalMatrix.mul(matrix3f);

        matrix3f.rotX(rotation.x);
        this.tempNormalMatrix.mul(matrix3f);

        model[depth].mul(this.tempModelMatrix);
        normal[depth].mul(this.tempNormalMatrix);
    }

    @SuppressWarnings("unused")
    private Quaternion fromAngles(float x, float y, float z) {
        float sx = (float) Math.sin(0.5F * x);
        float cx = (float) Math.cos(0.5F * x);
        float sy = (float) Math.sin(0.5F * y);
        float cy = (float) Math.cos(0.5F * y);
        float sz = (float) Math.sin(0.5F * z);
        float cz = (float) Math.cos(0.5F * z);

        float ox = sx * cy * cz + cx * sy * sz;
        float oy = cx * sy * cz - sx * cy * sz;
        float oz = sx * sy * cz + cx * cy * sz;
        float ow = cx * cy * cz - sx * sy * sz;

        return new Quaternion(ox, oy, oz, ow);
    }
}
