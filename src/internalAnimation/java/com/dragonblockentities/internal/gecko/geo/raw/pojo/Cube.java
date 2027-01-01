package com.dragonblockentities.internal.gecko.geo.raw.pojo;

public final class Cube {
    private Double inflate;
    private Boolean mirror;
    private double[] origin = new double[]{0, 0, 0};
    private double[] pivot = new double[]{0, 0, 0};
    private double[] rotation = new double[]{0, 0, 0};
    private double[] size = new double[]{1, 1, 1};
    private UvUnion uv;

    public Double getInflate() { return inflate; }
    public Boolean getMirror() { return mirror; }
    public double[] getOrigin() { return origin; }
    public double[] getPivot() { return pivot; }
    public double[] getRotation() { return rotation; }
    public double[] getSize() { return size; }
    public UvUnion getUv() { return uv; }
}
