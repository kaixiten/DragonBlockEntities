package com.dragonblockentities.tools;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.imageio.ImageIO;

/**
 * Gradle supplies the effective roster after resolving its overrides. Encode
 * identical sources once, but retain every public key for resource packs.
 */
public final class TexturePacker {
    private static final String ROOT = "assets/dragonblockentities/";

    private TexturePacker() {}

    public static void main(String[] args) throws IOException {
        ImageIO.setUseCache(false);
        Path output = Paths.get(args[1]);
        Map<String, List<String>> groups = new LinkedHashMap<>();
        Map<String, Path> sources = new TreeMap<>();
        for (String line : Files.readAllLines(Paths.get(args[0]))) {
            int tab = line.indexOf('\t');
            String name = line.substring(0, tab);
            Path source = Paths.get(line.substring(tab + 1));
            if (!name.startsWith(ROOT + "textures/") || name.contains("..") || sources.put(name, source) != null) {
                throw new IOException("Invalid texture entry " + name);
            }
            String hash = Base64.getEncoder().encodeToString(digest(Files.readAllBytes(source)));
            String group = isEffect(name) + hash;
            groups.computeIfAbsent(group, unused -> new ArrayList<>()).add(name);
        }
        groups.values().parallelStream().forEach(names -> {
            String first = names.get(0);
            try {
                byte[] packed = PngOptimizer.encode(Files.readAllBytes(sources.get(first)), isEffect(first));
                for (String name : names) {
                    Path file = output.resolve(name);
                    Files.createDirectories(file.getParent());
                    Files.write(file, packed);
                }
            } catch (IOException ex) {
                throw new UncheckedIOException("Cannot pack " + first, ex);
            }
        });

        // A full path distinguishes stock images in different folders that share a filename.
        List<String> indexed = new ArrayList<>();
        for (String name : sources.keySet()) {
            if (name.startsWith(ROOT + "textures/entity/") || isEffect(name)) indexed.add(name);
        }
        Path index = output.resolve("META-INF/dragonblockentities/textures.idx");
        Files.createDirectories(index.getParent());
        try (DataOutputStream records = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(index)))) {
            records.writeInt(indexed.size());
            for (String name : indexed) {
                byte[] png = Files.readAllBytes(output.resolve(name));
                records.writeUTF(name.substring(ROOT.length()));
                records.writeInt(png.length);
                records.write(digest(png));
            }
        }
        System.out.println("DBE packed " + sources.size() + " textures, " + (sources.size() - groups.size())
                + " repeated encodings reused, " + indexed.size() + " indexed pages");
    }

    private static boolean isEffect(String name) {
        return name.startsWith(ROOT + "textures/expression/ki/") || name.startsWith(ROOT + "textures/effect/dmz/");
    }

    private static byte[] digest(byte[] png) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(png);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }
}
