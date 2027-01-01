package com.dragonblockentities.tools;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Exact character ranges in the original UTF-8 animation files. Does not rewrite any assets. */
public final class AnimationIndexWriter {
    private static final JsonParser PARSER = new JsonParser();
    private final Map<String, Integer> clipIds = new HashMap<>();
    private final Map<String, Integer> documents = new HashMap<>();
    private int total;

    public static void main(String[] args) throws Exception {
        new AnimationIndexWriter().write(Paths.get(args[0]), Paths.get(args[1]));
    }

    private void write(Path manifest, Path output) throws Exception {
        List<String> files = Files.readAllLines(manifest, StandardCharsets.UTF_8);
        Files.createDirectories(output.getParent());
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(output)))) {
            out.writeInt(0x44424132); // DBA2
            out.writeInt(files.size());
            for (String line : files) {
                String[] fields = line.split("\t", 2);
                byte[] bytes = Files.readAllBytes(Paths.get(fields[1]));
                String text = new String(bytes, StandardCharsets.UTF_8);
                out.writeUTF(fields[0]);
                Integer previous = documents.putIfAbsent(text, documents.size());
                out.writeInt(previous == null ? -1 : previous);
                if (previous == null) {
                    out.writeInt(bytes.length);
                    out.write(MessageDigest.getInstance("SHA-256").digest(bytes));
                    writeClips(text, out);
                }
            }
        }
        System.out.println("DBE animation index: " + documents.size() + "/" + files.size()
                + " distinct documents, " + clipIds.size() + "/" + total + " distinct named clips");
    }

    private void writeClips(String text, DataOutputStream out) throws IOException {
        JsonObject entries = PARSER.parse(text).getAsJsonObject().getAsJsonObject("animations");
        int pos = text.indexOf("\"animations\"");
        out.writeInt(entries.entrySet().size());
        for (Map.Entry<String, JsonElement> e : entries.entrySet()) {
            String name = e.getKey();
            int key = text.indexOf(new JsonPrimitive(name).toString(), pos);
            int start = text.indexOf('{', key);
            if (key < 0 || start < 0) throw new IOException("Missing animation " + name);
            pos = objectEnd(text, start);
            String clip = text.substring(start, pos);
            // Gson's ordered serialization also catches reordering of keyframe timestamps.
            if (!PARSER.parse(clip).toString().equals(e.getValue().toString()))
                throw new IOException("Incorrect range for " + name);
            out.writeUTF(name);
            out.writeInt(start);
            out.writeInt(clip.length());
            out.writeInt(clipIds.computeIfAbsent(name + '\0' + clip, k -> clipIds.size()));
            total++;
        }
    }

    // Gson supplies the keys and validates every range. Only count braces outside strings.
    private static int objectEnd(String text, int start) throws IOException {
        int depth = 0;
        boolean string = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') string = !string;
            else if (string) {
                if (c == '\\') i++;
            } else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i + 1;
        }
        throw new IOException("Unclosed animation at " + start);
    }
}
