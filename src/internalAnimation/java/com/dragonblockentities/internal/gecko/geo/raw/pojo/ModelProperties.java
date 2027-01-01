package com.dragonblockentities.internal.gecko.geo.raw.pojo;

public final class ModelProperties {
    private String identifier;
    @com.google.gson.annotations.SerializedName("texture_height")
    private Double textureHeight;
    @com.google.gson.annotations.SerializedName("texture_width")
    private Double textureWidth;
    @com.google.gson.annotations.SerializedName("visible_bounds_height")
    private Double visibleBoundsHeight;
    @com.google.gson.annotations.SerializedName("visible_bounds_width")
    private Double visibleBoundsWidth;
    @com.google.gson.annotations.SerializedName("visible_bounds_offset")
    private double[] visibleBoundsOffset;

    public String getIdentifier() { return identifier; }
    public Double getTextureHeight() { return textureHeight; }
    public Double getTextureWidth() { return textureWidth; }
    public Double getVisibleBoundsHeight() { return visibleBoundsHeight; }
    public Double getVisibleBoundsWidth() { return visibleBoundsWidth; }
    public double[] getVisibleBoundsOffset() { return visibleBoundsOffset; }
}
