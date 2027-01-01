package com.dragonblockentities.internal.gecko.geo.raw.pojo;

public final class Bone {
    private Cube[] cubes;
    private Double inflate;
    private Boolean mirror;
    private String name;
    @com.google.gson.annotations.SerializedName("never_render")
    private Boolean neverRender;
    private String parent;
    private double[] pivot = new double[]{0, 0, 0};
    private Boolean reset;
    private double[] rotation = new double[]{0, 0, 0};

    public Cube[] getCubes() { return cubes; }
    public Double getInflate() { return inflate; }
    public Boolean getMirror() { return mirror; }
    public String getName() { return name; }
    public Boolean getNeverRender() { return neverRender; }
    public String getParent() { return parent; }
    public double[] getPivot() { return pivot; }
    public Boolean getReset() { return reset; }
    public double[] getRotation() { return rotation; }
}
