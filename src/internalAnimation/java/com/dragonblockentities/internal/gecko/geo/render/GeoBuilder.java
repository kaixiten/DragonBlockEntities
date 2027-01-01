package com.dragonblockentities.internal.gecko.geo.render;

import com.dragonblockentities.internal.gecko.geo.raw.pojo.Bone;
import com.dragonblockentities.internal.gecko.geo.raw.pojo.Cube;
import com.dragonblockentities.internal.gecko.geo.raw.pojo.ModelProperties;
import com.dragonblockentities.internal.gecko.geo.raw.tree.RawBoneGroup;
import com.dragonblockentities.internal.gecko.geo.raw.tree.RawGeometryTree;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.util.VectorUtils;

import javax.vecmath.Vector3f;
import java.util.HashMap;
import java.util.Map;

public class GeoBuilder implements IGeoBuilder {
    private static Map<String, IGeoBuilder> moddedGeoBuilders = new HashMap<>();
    private static IGeoBuilder defaultBuilder = new GeoBuilder();

    public static void registerGeoBuilder(String modID, IGeoBuilder builder) {
        moddedGeoBuilders.put(modID, builder);
    }

    public static IGeoBuilder getGeoBuilder(String modID) {
        IGeoBuilder builder = moddedGeoBuilders.get(modID);
        return builder == null ? defaultBuilder : builder;
    }

    @Override
    public GeoModel constructGeoModel(RawGeometryTree geometryTree) {
        GeoModel model = new GeoModel();
        model.properties = geometryTree.properties;
        for (RawBoneGroup rawBone : geometryTree.topLevelBones.values()) {
            model.topLevelBones.add(this.constructBone(rawBone, geometryTree.properties, null));
        }
        return model;
    }

    @Override
    public GeoBone constructBone(RawBoneGroup bone, ModelProperties properties, GeoBone parent) {
        Bone rawBone = bone.selfBone;
        Cube[] cubes = rawBone.getCubes();
        GeoBone geoBone = new GeoBone(bone.children.size(), cubes == null ? 0 : cubes.length);
        Vector3f rotation = VectorUtils.convertDoubleToFloat(VectorUtils.fromArray(rawBone.getRotation()));
        Vector3f pivot = VectorUtils.convertDoubleToFloat(VectorUtils.fromArray(rawBone.getPivot()));
        rotation.x *= -1;
        rotation.y *= -1;

        geoBone.mirror = rawBone.getMirror();
        geoBone.dontRender = rawBone.getNeverRender();
        geoBone.reset = rawBone.getReset();
        geoBone.inflate = rawBone.getInflate();
        geoBone.parent = parent;
        geoBone.setModelRendererName(rawBone.getName());

        geoBone.setRotationX((float) Math.toRadians(rotation.x));
        geoBone.setRotationY((float) Math.toRadians(rotation.y));
        geoBone.setRotationZ((float) Math.toRadians(rotation.z));

        geoBone.rotationPointX = -pivot.x;
        geoBone.rotationPointY = pivot.y;
        geoBone.rotationPointZ = pivot.z;

        if (cubes != null) {
            for (Cube cube : cubes) {
                geoBone.childCubes.add(GeoCube.createFromPojoCube(cube, properties,
                    geoBone.inflate == null ? null : geoBone.inflate / 16, geoBone.mirror));
            }
        }

        for (RawBoneGroup child : bone.children.values()) {
            geoBone.childBones.add(constructBone(child, properties, geoBone));
        }

        return geoBone;
    }
}
