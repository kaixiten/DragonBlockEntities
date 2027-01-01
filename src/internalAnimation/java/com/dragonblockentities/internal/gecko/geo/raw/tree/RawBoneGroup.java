package com.dragonblockentities.internal.gecko.geo.raw.tree;

import com.dragonblockentities.internal.gecko.geo.raw.pojo.Bone;

import java.util.HashMap;

public class RawBoneGroup {
    public HashMap<String, RawBoneGroup> children = new HashMap<>();
    public Bone selfBone;

    public RawBoneGroup(Bone bone) {
        this.selfBone = bone;
    }
}
