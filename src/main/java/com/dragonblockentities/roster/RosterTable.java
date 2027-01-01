package com.dragonblockentities.roster;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** All three tables are keyed by appearance. Order also determines the order in the atlas. */
final class RosterTable {
    private RosterTable() {}

    interface Decode<T> {
        T row(String[] fields, int line);
    }

    static <T> Map<String, T> load(String name, int columns, Decode<T> decode) {
        InputStream input = RosterTable.class.getResourceAsStream("/assets/dragonblockentities/" + name);
        if (input == null) throw new IllegalStateException("Missing " + name);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            return parse(name, reader, columns, decode);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot load " + name, ex);
        }
    }

    static <T> Map<String, T> parse(String name, BufferedReader reader, int columns, Decode<T> decode)
            throws IOException {
        Map<String, T> result = new LinkedHashMap<>();
        String line;
        int number = 0;
        while ((line = reader.readLine()) != null) {
            number++;
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] fields = line.split("\t", -1);
            String key = fields[0];
            try {
                if (fields.length != columns || key.isEmpty())
                    throw new IllegalArgumentException("expected a key and " + columns + " columns");
                if (result.containsKey(key)) throw new IllegalArgumentException("duplicate appearance");
                result.put(key, decode.row(fields, number));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException(name + ":" + number + " [" + key + "] " + error.getMessage(), error);
            }
        }
        return Collections.unmodifiableMap(result);
    }

    static boolean flag(String value, String yes, String no) {
        if (yes.equals(value)) return true;
        if (no.equals(value)) return false;
        throw new IllegalArgumentException("expected " + yes + " or " + no + ", got " + value);
    }
}
