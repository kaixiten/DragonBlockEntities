package com.dragonblockentities.internal.gecko.geo.render.built;

import com.dragonblockentities.internal.gecko.legacy.util.math.Vec3i;
import net.minecraft.util.EnumFacing;
import com.dragonblockentities.internal.gecko.geo.raw.pojo.FaceUv;

import java.io.Serializable;

public class GeoQuad implements Serializable {
    private static final long serialVersionUID = 42L;
    // Only the normal is immutable. Positions, UVs and pose data remain local to each model.
    private static final Vec3i[] NORMALS = new Vec3i[EnumFacing.values().length];
    static {
        for (EnumFacing face : EnumFacing.values()) {
            NORMALS[face.ordinal()] = new Vec3i(face.getFrontOffsetX(), face.getFrontOffsetY(), face.getFrontOffsetZ());
        }
    }

    public GeoVertex[] vertices;
    public final Vec3i normal;
    public EnumFacing direction;
    public int uvRotation;

    public GeoQuad(GeoVertex[] verticesIn, float u1, float v1, float uSize, float vSize, int uvRotation, float texWidth,
                   float texHeight, Boolean mirrorIn, EnumFacing directionIn) {
        this.direction = directionIn;
        this.vertices = verticesIn;
        this.uvRotation = uvRotation;

        /*
         * u1 is the distance from the very left of the texture to where the uv region
         * starts v1 is the distance from the very top of the texture to where the uv
         * region starts u2 is the horizontal distance from u1 to where the uv region
         * ends v2 is the vertical distance from the v1 to where the uv region ends
         */

        float u2 = u1 + uSize;
        float v2 = v1 + vSize;

        float uWidth = u2 / texWidth;
        float vHeight = v2 / texHeight;
        u1 /= texWidth;
        v1 /= texHeight;

        EnumFacing normalFace = directionIn;
        if (!Boolean.TRUE.equals(mirrorIn)) {
            float temp = uWidth;
            uWidth = u1;
            u1 = temp;
        } else if (directionIn == EnumFacing.EAST) {
            normalFace = EnumFacing.WEST;
        } else if (directionIn == EnumFacing.WEST) {
            normalFace = EnumFacing.EAST;
        }
        this.normal = NORMALS[normalFace.ordinal()];

        // Rotate the starting corner rather than allocating an eight-float buffer per face.
        int turn = FaceUv.Rotation.fromValue(uvRotation).ordinal();
        for (int i = 0; i < 4; i++) {
            int corner = (i + turn) & 3;
            float u = (corner == 1 || corner == 2) ? uWidth : u1;
            vertices[i] = verticesIn[i].setTextureUV(u, corner < 2 ? v1 : vHeight);
        }
    }

    public GeoQuad(GeoVertex[] verticesIn, double[] uvCoords, double[] uvSize, int uvRotation, float texWidth, float texHeight,
                   Boolean mirrorIn, EnumFacing directionIn) {
        this(verticesIn, (float) uvCoords[0], (float) uvCoords[1], (float) uvSize[0], (float) uvSize[1], uvRotation, texWidth,
            texHeight, mirrorIn, directionIn);
    }

    public GeoQuad(GeoVertex[] verticesIn, float u1, float v1, float uSize, float vSize, float texWidth,
                   float texHeight, Boolean mirrorIn, EnumFacing directionIn) {
        this(verticesIn, u1, v1, uSize, vSize, 0, texWidth, texHeight, mirrorIn, directionIn);
    }

    public GeoQuad(GeoVertex[] verticesIn, double[] uvCoords, double[] uvSize, float texWidth, float texHeight,
                   Boolean mirrorIn, EnumFacing directionIn) {
        this(verticesIn, (float) uvCoords[0], (float) uvCoords[1], (float) uvSize[0], (float) uvSize[1], 0, texWidth,
            texHeight, mirrorIn, directionIn);
    }
}
