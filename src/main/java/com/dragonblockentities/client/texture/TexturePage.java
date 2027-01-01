package com.dragonblockentities.client.texture;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Fast upload buffer for the two PNG layouts used by stock skins and effects. Never
 * parse arbitrary resource-pack data. Only a byte-for-byte match to a page in
 * the build index enters the decoder. No decoded pixel arrays stay resident.
 */
final class TexturePage {
    private static final Map<String, Entry> INDEX = index();
    final int width, height;
    final int[] pixels;

    private TexturePage(int w, int h) {
        width = w;
        height = h;
        pixels = new int[w * h];
    }

    private static final class Entry {
        final int length;
        final byte[] hash = new byte[32];
        Entry(DataInputStream in) throws IOException {
            length = in.readInt();
            in.readFully(hash);
        }
    }

    private static Map<String, Entry> index() {
        Map<String, Entry> map = new HashMap<>();
        try (InputStream stream = TexturePage.class.getResourceAsStream("/META-INF/dragonblockentities/textures.idx")) {
            if (stream == null) return Collections.emptyMap();
            DataInputStream in = new DataInputStream(stream);
            int count = in.readInt();
            if (count < 0 || count > 8192) return Collections.emptyMap();
            for (int i = 0; i < count; ++i) map.put(in.readUTF(), new Entry(in));
        } catch (IOException unavailable) {
            return Collections.emptyMap();
        }
        return map;
    }

    static boolean indexed(String path) {
        return INDEX.containsKey(path);
    }

    static TexturePage read(String name, InputStream stream) throws IOException {
        Entry entry = INDEX.get(name);
        if (entry == null || entry.length < 45 || entry.length > 2097152) return null;
        try {
            byte[] data = new byte[entry.length];
            new DataInputStream(stream).readFully(data);
            if (stream.read() != -1 || !MessageDigest.isEqual(entry.hash,
                    MessageDigest.getInstance("SHA-256").digest(data))) return null;
            return decode(data);
        } catch (java.io.EOFException | NoSuchAlgorithmException | DataFormatException unavailable) {
            return null;
        }
    }

    private static TexturePage decode(byte[] data) throws DataFormatException {
        ByteBuffer png = ByteBuffer.wrap(data);
        int w = png.getInt(16), h = png.getInt(20), bits = data[24], type = data[25];
        if (png.getLong(0) != 0x89504e470d0a1a0aL || png.getInt(12) != 0x49484452
                || w <= 0 || w > 4096 || h <= 0 || h > 4096 || w * h > (10 << 20)
                || data[26] != 0 || data[27] != 0 || data[28] != 0) return null;
        boolean indexed = type == 3;
        if (indexed ? (bits != 4 && bits != 8) : (type != 6 || bits != 8)) return null;
        int[] palette = indexed ? new int[256] : null;
        // Compact the original IDAT spans in-place. No second compressed copy.
        int size = 0;
        for (int at = 33; at <= data.length - 12;) {
            int n = png.getInt(at), tag = png.getInt(at + 4), start = at + 8;
            if (n < 0 || n > data.length - start - 4) return null;
            if (tag == 0x49444154) { // IDAT
                System.arraycopy(data, start, data, size, n);
                size += n;
            } else if (indexed && tag == 0x504c5445) { // PLTE
                if (n > 768 || n % 3 != 0) return null;
                for (int i = 0; i < n / 3; ++i) palette[i] = 0xff000000 | png.getInt(start + i * 3) >>> 8;
            } else if (indexed && tag == 0x74524e53) { // tRNS
                if (n > 256) return null;
                for (int i = 0; i < n; ++i) palette[i] = data[start + i] << 24 | palette[i] & 0xffffff;
            }
            at = start + n + 4;
        }
        TexturePage page = new TexturePage(w, h);
        Inflater z = new Inflater();
        try {
            z.setInput(data, 0, size);
            return page.rows(z, bits, palette) ? page : null;
        } finally {
            z.end();
        }
    }

    private boolean rows(Inflater z, int bits, int[] palette) throws DataFormatException {
        int stride = palette == null ? 4 : 1;
        int span = 1 + (palette == null ? width * 4 : (width * bits + 7) / 8);
        // Decode in bands with one reconstructed row of overlap for Up/Paeth.
        int band = Math.min(height, 32);
        byte[] raw = new byte[(band + 1) * span];
        ByteBuffer rgba = ByteBuffer.wrap(raw);
        int dest = 0;
        for (int y = 0; y < height; y += band) {
            int count = Math.min(band, height - y);
            int end = (count + 1) * span;
            for (int pos = span; pos < end;) {
                int read = z.inflate(raw, pos, end - pos);
                if (read <= 0) return false;
                pos += read;
            }
            for (int row = span; row < end; row += span) {
                int at = row + 1;
                if (raw[row] != 0 && !unfilter(raw, at, span, stride)) return false;
                if (palette == null) {
                    // Big-endian RGBA to Minecraft's ARGB, including invisible RGB.
                    for (int x = 0; x < width; x++, at += 4) {
                        pixels[dest++] = Integer.rotateRight(rgba.getInt(at), 8);
                    }
                } else if (bits == 8) {
                    for (int x = 0; x < width; x++) pixels[dest++] = palette[raw[at++] & 255];
                } else {
                    for (int x = 0; x < width; x++) pixels[dest++] = palette[
                            raw[at + (x >> 1)] >> ((x & 1) == 0 ? 4 : 0) & 15];
                }
            }
            System.arraycopy(raw, end - span, raw, 0, span);
        }
        return z.finished() || z.inflate(raw, 0, 1) == 0 && z.finished();
    }

    private static boolean unfilter(byte[] b, int at, int span, int stride) {
        int end = at + span - 1;
        switch (b[at - 1]) {
            case 1: // Sub
                for (int i = at + stride; i < end; i++) b[i] += b[i - stride];
                return true;
            case 2: // Up
                for (int i = at; i < end; i++) b[i] += b[i - span];
                return true;
            case 4: // Paeth
                for (int i = at; i < at + stride; i++) b[i] += b[i - span];
                for (int i = at + stride; i < end; i++) {
                    int left = b[i - stride] & 255, up = b[i - span] & 255, corner = b[i - stride - span] & 255;
                    int dl = Math.abs(up - corner), du = Math.abs(left - corner);
                    int dc = Math.abs(left + up - 2 * corner);
                    b[i] += dl <= du && dl <= dc ? left : du <= dc ? up : corner;
                }
                return true;
            default: return false;
        }
    }
}
