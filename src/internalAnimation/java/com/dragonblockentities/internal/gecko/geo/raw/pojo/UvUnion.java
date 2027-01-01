package com.dragonblockentities.internal.gecko.geo.raw.pojo;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.*;
import java.io.IOException;

public final class UvUnion {
    public double[] boxUVCoords;
    public UvFaces faceUV;
    public boolean isBoxUV;

    /** Choose the Bedrock box or face representation without copying a JSON subtree for every cube. */
    public static final class Factory implements TypeAdapterFactory {
        @Override
        @SuppressWarnings("unchecked")
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (type.getRawType() != UvUnion.class) return null;
            return (TypeAdapter<T>) new Adapter(gson).nullSafe();
        }
    }

    private static final class Adapter extends TypeAdapter<UvUnion> {
        private final TypeAdapter<UvFaces> faces;
        private final TypeAdapter<double[]> coordinates;

        Adapter(Gson gson) {
            faces = gson.getAdapter(UvFaces.class);
            coordinates = gson.getAdapter(double[].class);
        }

        @Override
        public UvUnion read(JsonReader reader) throws IOException {
            UvUnion uv = new UvUnion();
            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                uv.faceUV = faces.read(reader);
            } else if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                uv.boxUVCoords = coordinates.read(reader);
                if (uv.boxUVCoords.length != 2) throw new JsonParseException("Expected two UV coordinates");
                uv.isBoxUV = true;
            } else {
                throw new JsonParseException("Expected two UV coordinates or a face map");
            }
            return uv;
        }

        @Override
        public void write(JsonWriter out, UvUnion uv) throws IOException {
            if (uv.isBoxUV) coordinates.write(out, uv.boxUVCoords);
            else faces.write(out, uv.faceUV);
        }
    }
}
