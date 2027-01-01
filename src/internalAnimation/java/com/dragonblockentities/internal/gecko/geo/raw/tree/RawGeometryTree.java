package com.dragonblockentities.internal.gecko.geo.raw.tree;

import com.dragonblockentities.internal.gecko.geo.raw.pojo.Bone;
import com.dragonblockentities.internal.gecko.geo.raw.pojo.ModelProperties;
import com.google.gson.JsonParseException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Resolve parents in linear time even if the file lists a child first. */
public final class RawGeometryTree {
    public final ModelProperties properties;
    public final Map<String, RawBoneGroup> topLevelBones = new HashMap<>();

    public RawGeometryTree(ModelProperties description, Bone[] bones) {
        properties = description;
        Map<String, RawBoneGroup> index = new HashMap<>(bones.length * 2);
        for (Bone bone : bones) {
            String name = bone.getName();
            if (name == null || index.put(name, new RawBoneGroup(bone)) != null)
                throw new JsonParseException("Missing or duplicate bone name " + name);
        }
        for (Bone bone : bones) {
            String name = bone.getName(), parent = bone.getParent();
            if (parent == null || parent.isEmpty()) {
                topLevelBones.put(name, index.get(name));
            } else {
                RawBoneGroup group = index.get(parent);
                if (group == null) throw new JsonParseException("Missing parent " + parent + " for " + name);
                group.children.put(name, index.get(name));
            }
        }
        // Each node has at most one parent, so cycles are exactly the unreachable nodes.
        ArrayDeque<RawBoneGroup> pending = new ArrayDeque<>(topLevelBones.values());
        int visited = 0;
        while (!pending.isEmpty()) {
            pending.addAll(pending.removeFirst().children.values());
            visited++;
        }
        if (visited != bones.length) throw new JsonParseException("Cycle in the model hierarchy");
    }
}
