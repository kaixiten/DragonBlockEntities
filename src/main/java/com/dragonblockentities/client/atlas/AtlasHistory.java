package com.dragonblockentities.client.atlas;

import com.dragonblockentities.roster.LegacyLookMapping;
import com.dragonblockentities.roster.LookCatalog;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One history per open atlas. GUI resizes and resource reloads never reopen the file. */
public final class AtlasHistory {
    private static final int LIMIT = 30;
    private final List<String> favorites = new ArrayList<>(), recent = new ArrayList<>(), other = new ArrayList<>();
    private Path destination;
    private boolean dirty;

    public List<String> favorites() { return Collections.unmodifiableList(favorites); }
    public List<String> recent() { return Collections.unmodifiableList(recent); }

    public void load(Path file) throws IOException {
        // Never overwrite an existing file if it could not be read.
        destination = null;
        favorites.clear();
        recent.clear();
        other.clear();
        dirty = false;
        if (!Files.notExists(file)) {
            Set<String> seen = new HashSet<>();
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                boolean favorite = line.startsWith("F ");
                LookCatalog.Look look = favorite || line.startsWith("R ")
                        ? LookCatalog.get(LegacyLookMapping.saved(line.substring(2))) : null;
                if (look == null) {
                    other.add(line);
                    continue;
                }
                if (favorite) {
                    if (!favorites.contains(look.key)) favorites.add(look.key);
                } else if (recent.size() < LIMIT && seen.add(look.fighterId)) {
                    recent.add(look.key);
                }
            }
        }
        destination = file;
    }

    public void remember(String key) {
        LookCatalog.Look look = LookCatalog.get(key);
        if (look == null || !recent.isEmpty() && recent.get(0).equals(look.key)) return;
        recent.removeIf(id -> LookCatalog.get(id).fighterId.equals(look.fighterId));
        recent.add(0, look.key);
        if (recent.size() > LIMIT) recent.remove(LIMIT);
        dirty = true;
    }

    public void toggle(String key) {
        LookCatalog.Look look = LookCatalog.get(key);
        if (look == null) return;
        if (!favorites.remove(look.key)) favorites.add(look.key);
        dirty = true;
    }

    public void save() throws IOException {
        if (!dirty) return;
        if (destination == null) throw new IOException("Atlas history was not loaded");
        List<String> lines = new ArrayList<>(favorites.size() + recent.size() + other.size());
        for (String key : favorites) lines.add("F " + key);
        for (String key : recent) lines.add("R " + key);
        lines.addAll(other);
        Path dir = destination.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path temp = Files.createTempFile(dir, "dbe-atlas-", ".tmp");
        try {
            Files.write(temp, lines, StandardCharsets.UTF_8);
            try {
                Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
