package com.dragonblockentities.internal.gecko.geo.render.built;

import com.dragonblockentities.internal.gecko.geo.raw.pojo.ModelProperties;

import com.dragonblockentities.internal.gecko.core.processor.IBone;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class GeoModel implements Serializable {
    private static final long serialVersionUID = 42L;
    public List<GeoBone> topLevelBones = new ArrayList<>();
    public ModelProperties properties;

    // Built on first render. The same geometry may be used by several
    // forms, a world renderer and a preview, so keep a stable list identity.
    private transient List<IBone> renderBones;
    private transient java.util.Map<String, GeoBone> byName;

    private void register(GeoBone bone) {
        bone.saveInitialSnapshot();
        renderBones.add(bone);
        byName.put(bone.name, bone);
        for (GeoBone child : bone.childBones) register(child);
    }

    public List<IBone> renderBones() {
        if (renderBones == null) {
            renderBones = new ArrayList<>();
            byName = new java.util.HashMap<>();
            for (GeoBone bone : topLevelBones) register(bone);
            renderBones = java.util.Collections.unmodifiableList(renderBones);
        }
        return renderBones;
    }

    public Optional<GeoBone> getBone(String name) {
        renderBones();
        return Optional.ofNullable(byName.get(name));
    }
}
