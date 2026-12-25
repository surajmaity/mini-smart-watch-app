package com.onwear.mini.dial;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

/**
 * Writes a complete "PUSH" face; see facetool/FORMAT.md. The header (positions, image slots, flags) starts as a copy of
 * a face the watch accepts, with the same 174 images in the same order; only sizes, positions and pixels are replaced.
 */
public final class FaceBuilder {

    public static final int IMAGES = 174;
    /** Everything before the first pixel. */
    public static final int HEADER = FaceFile.TABLE + 8 * IMAGES;

    private FaceBuilder() {
    }

    /**
     * @param positions offset from the base to {x, y}
     * @param codes offset from the base to one byte, for the alignment of numbers
     */
    public static byte[] build(byte[] header, FaceFile.Picture[] images, Map<Integer, int[]> positions,
                               Map<Integer, Integer> codes) throws IOException {
        if (header.length != HEADER || images.length != IMAGES) {
            throw new IOException("Unexpected face layout");
        }
        byte[] head = header.clone();
        for (Map.Entry<Integer, int[]> p : positions.entrySet()) {
            put16(head, FaceFile.BASE + p.getKey(), p.getValue()[0]);
            put16(head, FaceFile.BASE + p.getKey() + 2, p.getValue()[1]);
        }
        for (Map.Entry<Integer, Integer> c : codes.entrySet()) {
            head[FaceFile.BASE + c.getKey()] = c.getValue().byteValue();
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (int i = 0; i < IMAGES; i++) {
            FaceFile.Picture p = images[i];
            int entry = FaceFile.TABLE + 8 * i;
            if (FaceFile.le16(head, entry) > FaceFile.GLYPH) { // a character: its code stays, the size is two bytes
                if (p.width > 255 || p.height > 255) {
                    throw new IOException("The numbers are too large for the watch");
                }
                put16(head, entry + 2, p.height << 8 | p.width);
            } else {
                put16(head, entry, p.width);
                put16(head, entry + 2, p.height);
            }
            put32(head, entry + 4, data.size());
            encode(p, i != 0 && i != 55, data);
        }
        byte[] out = new byte[HEADER + data.size() + 4];
        System.arraycopy(head, 0, out, 0, HEADER);
        System.arraycopy(data.toByteArray(), 0, out, HEADER, data.size());
        System.arraycopy(new byte[]{'P', 'U', 'S', 'H'}, 0, out, out.length - 4, 4); // without it the watch refuses the face
        put32(out, 50, out.length - 512);
        put32(out, 66, out.length - 512);
        put32(out, 520, out.length - 512 - 1024);
        put32(out, FaceFile.BASE + 380, out.length - FaceFile.BASE - 4);
        put16(out, 518, FaceFile.crc(out));
        return out;
    }

    /**
     * Row offsets, then per row: skipped pixels, stored pixels, RGB565 with the high byte first, padded to 4 bytes.
     * The watch does not draw 0000, which is how gaps are stored; visible black in an {@code overlay} has to be something else.
     */
    private static void encode(FaceFile.Picture p, boolean overlay, ByteArrayOutputStream out) {
        int at = out.size() + 4 * p.height;
        byte[] offsets = new byte[4 * p.height];
        ByteArrayOutputStream rows = new ByteArrayOutputStream();
        for (int y = 0; y < p.height; y++) {
            int first = 0;
            int last = p.width - 1;
            while (first < p.width && p.pixels[y * p.width + first] >>> 24 == 0) {
                first++;
            }
            while (last > first && p.pixels[y * p.width + last] >>> 24 == 0) {
                last--;
            }
            int count = first == p.width ? 0 : last - first + 1;
            put32(offsets, 4 * y, at + rows.size());
            byte[] row = new byte[(4 + 2 * count + 3) / 4 * 4];
            put16(row, 0, first);
            put16(row, 2, count);
            for (int i = 0; i < count; i++) {
                int c = p.pixels[y * p.width + first + i];
                // Rounded, not cut off, or greys get a tint.
                int r = ((c >> 16 & 255) * 31 + 127) / 255;
                int b = ((c & 255) * 31 + 127) / 255;
                boolean grey = (c >> 16 & 255) == (c >> 8 & 255) && (c >> 8 & 255) == (c & 255);
                int g = grey ? (r * 63 + 15) / 31 : ((c >> 8 & 255) * 63 + 127) / 255; // green has finer steps
                int v = r << 11 | g << 5 | b;
                v = c >>> 24 == 0 ? 0 : v == 0 && overlay ? 0x0841 : v;
                row[4 + 2 * i] = (byte) (v >> 8);
                row[5 + 2 * i] = (byte) v;
            }
            rows.write(row, 0, row.length);
        }
        out.write(offsets, 0, offsets.length);
        out.write(rows.toByteArray(), 0, rows.size());
    }

    private static void put16(byte[] b, int off, int v) {
        b[off] = (byte) v;
        b[off + 1] = (byte) (v >> 8);
    }

    private static void put32(byte[] b, int off, int v) {
        put16(b, off, v);
        put16(b, off + 2, v >> 16);
    }
}
