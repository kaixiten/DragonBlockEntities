package com.dragonblockentities.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Combat profiles added by Forge registration or selected variant validation.
 * The appearance catalog can be read before any of these entities exist. */
final class MobProfiles {
    private static final Map<String, MobProfile> PROFILES = new LinkedHashMap<>();
    private static final Map<String, MobProfile> VIEW = Collections.unmodifiableMap(PROFILES);

    private MobProfiles() {}

    static void put(MobProfile profile) {
        MobProfile previous = PROFILES.putIfAbsent(profile.registryName, profile);
        if (previous != null && previous != profile)
            throw new IllegalArgumentException("Conflicting DBE profile " + profile.registryName);
    }

    static Map<String, MobProfile> byName() { return VIEW; }

    static List<MobProfile> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(PROFILES.values()));
    }
}
