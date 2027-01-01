package com.dragonblockentities.internal.gecko.geo.render;

import com.dragonblockentities.internal.gecko.geo.raw.pojo.ModelProperties;
import com.dragonblockentities.internal.gecko.geo.raw.tree.RawBoneGroup;
import com.dragonblockentities.internal.gecko.geo.raw.tree.RawGeometryTree;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;

public interface IGeoBuilder {

    GeoModel constructGeoModel(RawGeometryTree geometryTree);

    GeoBone constructBone(RawBoneGroup bone, ModelProperties properties, GeoBone parent);

}
