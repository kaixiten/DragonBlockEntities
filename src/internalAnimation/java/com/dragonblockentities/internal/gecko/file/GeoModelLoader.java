package com.dragonblockentities.internal.gecko.file;

import com.dragonblockentities.internal.gecko.geo.raw.pojo.*;
import com.dragonblockentities.internal.gecko.geo.raw.tree.RawGeometryTree;
import com.dragonblockentities.internal.gecko.geo.render.GeoBuilder;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.io.Reader;
import java.util.Arrays;

/** Read only render data, using the game's Gson. No extra JSON runtime. */
public final class GeoModelLoader {
    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(double[].class, new Coordinates().nullSafe())
            .registerTypeAdapterFactory(new UvUnion.Factory()).create();

    private GeoModelLoader() {}

    /** The common pairs and triples need no boxed doubles, reflection or intermediate list. */
    private static final class Coordinates extends TypeAdapter<double[]> {
        @Override
        public double[] read(JsonReader in) throws IOException {
            in.beginArray();
            double[] values = new double[3];
            int count = 0;
            while (in.hasNext()) {
                if (count == values.length) values = Arrays.copyOf(values, count * 2);
                values[count++] = in.nextDouble();
            }
            in.endArray();
            return count == values.length ? values : Arrays.copyOf(values, count);
        }

        @Override
        public void write(JsonWriter out, double[] values) throws IOException {
            out.beginArray();
            for (double value : values) out.value(value);
            out.endArray();
        }
    }

    private static final class Document {
        @SerializedName("minecraft:geometry") Geometry[] geometries;
    }
    private static final class Geometry {
        ModelProperties description;
        Bone[] bones;
    }

    public static GeoModel read(Reader input, String domain) {
        Document document = GSON.fromJson(input, Document.class);
        if (document == null || document.geometries == null || document.geometries.length == 0)
            throw new JsonParseException("Missing minecraft:geometry");
        Geometry first = document.geometries[0];
        if (first == null || first.description == null || first.bones == null
                || first.description.getTextureWidth() == null || first.description.getTextureWidth() <= 0
                || first.description.getTextureHeight() == null || first.description.getTextureHeight() <= 0)
            throw new JsonParseException("Invalid geometry description, texture size or bones");
        return GeoBuilder.getGeoBuilder(domain)
                .constructGeoModel(new RawGeometryTree(first.description, first.bones));
    }
}
