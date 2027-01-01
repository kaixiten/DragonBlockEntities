package com.dragonblockentities.tools;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import javax.imageio.ImageIO;

/**
 * Lossless, build-only encoding for stock textures. Never reduce the colour set,
 * resize the image or discard RGB at alpha zero. Keep the source chunk order.
 */
final class PngOptimizer {
    private static final int IHDR = 0x49484452;
    private static final int IDAT = 0x49444154;
    private static final int PLTE = 0x504c5445;
    private static final int TRNS = 0x74524e53;

    private PngOptimizer() {}

    static byte[] encode(byte[] png, boolean fastPage) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(png);
        if (png.length < 45 || data.getLong(0) != 0x89504e470d0a1a0aL || data.getInt(8) != 13
                || data.getInt(12) != IHDR || data.get(24) != 8 || data.get(25) != 6
                || data.get(26) != 0 || data.get(27) != 0 || data.get(28) != 0) return png;
        // Leave colour-dependent chunks, unknown extensions and animated PNGs untouched.
        for (int at = 33; at <= png.length - 12;) {
            int size = data.getInt(at);
            if (size < 0 || size > png.length - at - 12) throw new IOException("Invalid PNG chunk length");
            switch (data.getInt(at + 4)) {
                case IDAT:
                case 0x49454e44: // IEND
                case 0x70485973: // pHYs
                case 0x73524742: // sRGB
                case 0x67414d41: // gAMA
                case 0x6348524d: // cHRM
                case 0x69545874: // iTXt
                case 0x74455874: // tEXt
                case 0x7a545874: // zTXt
                    break;
                default: return png;
            }
            at += size + 12;
        }

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        if (image == null) throw new IOException("Unreadable PNG");
        int width = image.getWidth(), height = image.getHeight();
        int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
        Map<Integer, Integer> colors = new LinkedHashMap<>();
        byte[] indices = indexedRows(pixels, width, height, colors);
        byte[] candidate = rebuild(png, data, indices == null ? rgbaRows(pixels, width, height) : indices,
                indices == null ? null : colors);
        // Compare final DEFLATE costs, not file lengths. Effect pages replace a
        // second copy and always use filter 0 to keep their first upload cheap.
        if (!fastPage && archiveBytes(candidate) >= archiveBytes(png)) return png;
        return candidate;
    }

    private static byte[] indexedRows(int[] pixels, int w, int h, Map<Integer, Integer> colors) {
        byte[] rows = new byte[(w + 1) * h];
        int last = ~pixels[0], index = 0, src = 0;
        for (int y = 0; y < h; ++y) {
            int dest = y * (w + 1) + 1;
            for (int x = 0; x < w; ++x) {
                int argb = pixels[src++];
                if (last != argb) {
                    last = argb;
                    Integer existing = colors.get(argb);
                    if (existing == null) {
                        if (colors.size() == 256) return null;
                        index = colors.size();
                        colors.put(argb, index);
                    } else {
                        index = existing;
                    }
                }
                rows[dest++] = (byte) index;
            }
        }
        return rows;
    }

    private static byte[] rgbaRows(int[] pixels, int w, int h) {
        byte[] rows = new byte[(4 * w + 1) * h];
        int src = 0;
        for (int y = 0; y < h; ++y) {
            int dest = y * (4 * w + 1) + 1;
            for (int x = 0; x < w; ++x) {
                int c = pixels[src++];
                rows[dest++] = (byte) (c >>> 16);
                rows[dest++] = (byte) (c >>> 8);
                rows[dest++] = (byte) c;
                rows[dest++] = (byte) (c >>> 24);
            }
        }
        return rows;
    }

    private static byte[] rebuild(byte[] original, ByteBuffer data, byte[] rows, Map<Integer, Integer> palette)
            throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream(original.length);
        DataOutputStream out = new DataOutputStream(result);
        out.write(original, 0, 8);
        boolean wroteImage = false;
        for (int at = 8; at <= original.length - 12;) {
            int length = data.getInt(at), type = data.getInt(at + 4);
            if (type == IHDR && palette != null) {
                byte[] header = Arrays.copyOfRange(original, 16, 29);
                header[9] = 3;
                chunk(out, IHDR, header);
            } else if (type != IDAT) {
                out.write(original, at, length + 12);
            } else if (!wroteImage) {
                if (palette != null) {
                    byte[] rgb = new byte[palette.size() * 3], alpha = new byte[palette.size()];
                    int i = 0;
                    for (int c : palette.keySet()) {
                        rgb[i * 3] = (byte) (c >>> 16);
                        rgb[i * 3 + 1] = (byte) (c >>> 8);
                        rgb[i * 3 + 2] = (byte) c;
                        alpha[i++] = (byte) (c >>> 24);
                    }
                    chunk(out, PLTE, rgb);
                    chunk(out, TRNS, alpha);
                }
                ByteArrayOutputStream compressed = new ByteArrayOutputStream(original.length);
                Deflater z = new Deflater(Deflater.BEST_COMPRESSION);
                try (DeflaterOutputStream stream = new DeflaterOutputStream(compressed, z, 32768)) {
                    stream.write(rows);
                } finally {
                    z.end();
                }
                chunk(out, IDAT, compressed.toByteArray());
                wroteImage = true;
            }
            at += length + 12;
        }
        if (!wroteImage) throw new IOException("Missing PNG data");
        return result.toByteArray();
    }

    private static void chunk(DataOutputStream out, int type, byte[] bytes) throws IOException {
        out.writeInt(bytes.length);
        out.writeInt(type);
        out.write(bytes);
        CRC32 crc = new CRC32();
        for (int shift = 24; shift >= 0; shift -= 8) crc.update(type >>> shift);
        crc.update(bytes);
        out.writeInt((int) crc.getValue());
    }

    private static int archiveBytes(byte[] bytes) {
        Deflater archive = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try {
            archive.setInput(bytes);
            archive.finish();
            byte[] chunk = new byte[32768];
            while (!archive.finished()) archive.deflate(chunk);
            return archive.getTotalOut();
        } finally {
            archive.end();
        }
    }
}
