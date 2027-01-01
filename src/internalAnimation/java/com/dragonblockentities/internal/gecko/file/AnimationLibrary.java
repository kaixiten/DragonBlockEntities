package com.dragonblockentities.internal.gecko.file;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.apache.commons.io.IOUtils;

/**
 * Per-resource-reload cache. Index metadata is immutable. Only verified stock
 * documents may share data. A pack can still replace any single path.
 */
public final class AnimationLibrary {
    private static final Map<String, Bank> INDEX = readIndex();
    private final Map<Bank, AnimationFile> files = new HashMap<>();
    private final Map<Integer, AnimationFile.Clip> clips = new HashMap<>();

    public void clear() {
        files.clear();
        clips.clear();
    }

    public AnimationFile read(String path, InputStream in) throws IOException {
        Bank bank = INDEX.get(path);
        if (bank == null) return new AnimationFile(in);
        // Read one more byte than the stock file. A pack can be shorter, longer,
        // or equally long with one changed value. Its entire stream must reach Gson.
        byte[] data = new byte[bank.byteLength + 1];
        int count = IOUtils.read(in, data);
        if (count != bank.byteLength || !bank.matches(data)) {
            return new AnimationFile(new SequenceInputStream(new ByteArrayInputStream(data, 0, count), in));
        }
        AnimationFile file = files.get(bank);
        if (file == null) {
            String text = new String(data, 0, count, StandardCharsets.UTF_8);
            Map<String, AnimationFile.Clip> entries = new HashMap<>();
            for (Range r : bank.ranges) {
                AnimationFile.Clip clip = clips.get(r.id);
                if (clip == null) {
                    clip = new AnimationFile.Clip(text.substring(r.start, r.start + r.length));
                    clips.put(r.id, clip);
                }
                entries.put(r.name, clip);
            }
            file = new AnimationFile(entries);
            files.put(bank, file);
        }
        return file;
    }

    private static Map<String, Bank> readIndex() {
        InputStream raw = AnimationLibrary.class.getResourceAsStream("/META-INF/dragonblockentities/animations.idx");
        if (raw == null) return Collections.emptyMap();
        Map<String, Bank> paths = new HashMap<>();
        List<Bank> unique = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(raw))) {
            if (in.readInt() != 0x44424132) return Collections.emptyMap();
            int count = in.readInt();
            if (count < 0 || count > 8192) return Collections.emptyMap();
            for (int i = 0; i < count; i++) {
                String key = in.readUTF();
                int reuse = in.readInt();
                if (reuse < -1 || reuse >= unique.size()) return Collections.emptyMap();
                if (reuse == -1) unique.add(new Bank(in));
                paths.put(key, unique.get(reuse == -1 ? unique.size() - 1 : reuse));
            }
        } catch (IOException unavailable) {
            return Collections.emptyMap();
        }
        return paths;
    }

    private static final class Bank {
        final int byteLength;
        final byte[] digest = new byte[32];
        final Range[] ranges;

        Bank(DataInputStream in) throws IOException {
            byteLength = in.readInt();
            in.readFully(digest);
            int count = in.readInt();
            if (byteLength <= 0 || byteLength > 8388608 || count <= 0 || count > 16384)
                throw new IOException("Invalid animation index");
            ranges = new Range[count];
            for (int i = 0; i < count; i++) ranges[i] = new Range(in, byteLength);
        }

        boolean matches(byte[] data) {
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                sha.update(data, 0, byteLength);
                return MessageDigest.isEqual(digest, sha.digest());
            } catch (NoSuchAlgorithmException unavailable) {
                return false;
            }
        }
    }

    private static final class Range {
        final String name;
        final int start, length, id;

        Range(DataInputStream in, int limit) throws IOException {
            name = in.readUTF();
            start = in.readInt();
            length = in.readInt();
            id = in.readInt();
            if (id < 0 || start < 0 || length <= 0 || start > limit - length)
                throw new IOException("Invalid animation range");
        }
    }
}
