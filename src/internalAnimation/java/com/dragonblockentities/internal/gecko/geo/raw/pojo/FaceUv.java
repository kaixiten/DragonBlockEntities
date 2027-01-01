package com.dragonblockentities.internal.gecko.geo.raw.pojo;

public final class FaceUv {
    @com.google.gson.annotations.SerializedName("material_instance")
    private String materialInstance;
    private double[] uv;
    @com.google.gson.annotations.SerializedName("uv_size")
    private double[] uvSize;
    @com.google.gson.annotations.SerializedName("uv_rotation")
    private Integer uvRotation;

    public String getMaterialInstance() { return materialInstance; }
    public double[] getUv() { return uv; }
    public double[] getUvSize() { return uvSize; }
    public Integer getUvRotation() { return uvRotation; }

    public Rotation getRotationEnum() {
        return Rotation.fromValue(this.uvRotation == null ? 0 : this.uvRotation);
    }

    public enum Rotation {
        NONE,
        CLOCKWISE_90,
        CLOCKWISE_180,
        CLOCKWISE_270;

        public static Rotation fromValue(int value) {
            int index = ((value % 360) + 360) % 360 / 90;
            switch (index) {
                case 1:
                    return CLOCKWISE_90;
                case 2:
                    return CLOCKWISE_180;
                case 3:
                    return CLOCKWISE_270;
                default:
                    return NONE;
            }
        }

        public float[] rotateUvs(float u, float v, float u2, float v2) {
            switch (this) {
                case CLOCKWISE_90:
                    return new float[] {u2, v, u2, v2, u, v2, u, v};
                case CLOCKWISE_180:
                    return new float[] {u2, v2, u, v2, u, v, u2, v};
                case CLOCKWISE_270:
                    return new float[] {u, v2, u, v, u2, v, u2, v2};
                default:
                    return new float[] {u, v, u2, v, u2, v2, u, v2};
            }
        }
    }
}
