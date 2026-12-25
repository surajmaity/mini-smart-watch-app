package com.onwear.mini.dial;

import com.onwear.mini.ble.Protocol;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * A finished "PUSH" watch face, the format of the DIZO Watch 2; see facetool/FORMAT.md.
 * Reading one checks everything that can be checked without the watch.
 */
public final class FaceFile {

    static final int BASE = 1536;
    /** Image entries above this start with a character code, not a width. */
    static final int GLYPH = 0x1000;
    static final int TABLE = BASE + 384;
    private static final int MAX_SIZE = 16 << 20;

    /** A picture inside the face, ARGB. */
    public static final class Picture {
        public final int width;
        public final int height;
        public final int[] pixels;

        public Picture(int width, int height, int[] pixels) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
        }
    }

    public final Picture background;
    /** The small picture the watch shows in its own list of faces. */
    public final Picture preview;
    /** The face has other places for its clock, which DialWriter can choose from. */
    public final boolean movableClock;

    private FaceFile(Picture background, Picture preview, boolean movableClock) {
        this.background = background;
        this.preview = preview;
        this.movableClock = movableClock;
    }

    public static FaceFile read(File file) throws IOException {
        if (file.length() > MAX_SIZE) {
            throw new IOException("That file is too large for a watch face");
        }
        return parse(Files.readAllBytes(file.toPath()));
    }

    public static FaceFile parse(byte[] b) throws IOException {
        if (b.length < TABLE + 8) {
            throw new IOException("Not a watch face file");
        }
        String magic = new String(b, BASE, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
        if (magic.equals("TBUI")) {
            throw new IOException("This face is for a different watch model");
        }
        if (!magic.equals("PUSH")) {
            throw new IOException("Not a watch face file");
        }
        DialImage.parse(java.util.Arrays.copyOf(b, DialImage.OFFSET + DialImage.HEADER_SIZE), b.length, b[DialImage.OFFSET] & 0xFF);
        if (crc(b) != le16(b, 518)) {
            throw new IOException("This face file is damaged");
        }
        long end = BASE + le32(b, BASE + 380);
        if (end != b.length - 4 || !new String(b, (int) end, 4, java.nio.charset.StandardCharsets.ISO_8859_1).equals("PUSH")) {
            throw new IOException("This face file is incomplete, the watch would refuse it"); // seen on the real watch
        }
        try {
            return new FaceFile(picture(b, le16(b, BASE + 294)), picture(b, le16(b, BASE + 344)),
                    le32(b, BASE + 196) != 0 && le32(b, BASE + 200) != 0 && le32(b, BASE + 204) != 0);
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("This face file is damaged");
        }
    }

    /** The picture with this number, 0 to 173 in the faces seen so far. */
    public static Picture picture(byte[] b, int index) throws IOException {
        int entry = TABLE + 8 * index;
        int width = le16(b, entry);
        int height = le16(b, entry + 2);
        if (width > GLYPH) {
            width = height & 0xFF;
            height >>= 8;
        }
        long data = BASE + le32(b, BASE + 376);
        if (width == 0 || height == 0 || width > 1000 || height > 1000) {
            throw new IOException("This face file is damaged");
        }
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            // Each row: skipped pixels, stored pixels, then RGB565 with the high byte first.
            int row = at(b, data + le32(b, at(b, data + le32(b, entry + 4) + 4L * y)));
            int skip = le16(b, row);
            int count = le16(b, row + 2);
            if (skip + count > width) {
                throw new IOException("This face file is damaged");
            }
            for (int i = 0; i < count; i++) {
                int v = ((b[row + 4 + 2 * i] & 0xFF) << 8) | (b[row + 5 + 2 * i] & 0xFF);
                pixels[y * width + skip + i] = v == 0 ? 0 : 0xFF000000 | ((v >> 11) * 255 / 31) << 16
                        | ((v >> 5 & 63) * 255 / 63) << 8 | (v & 31) * 255 / 31;
            }
        }
        return new Picture(width, height, pixels);
    }

    /** The checksum at 518, same recipe as {@link DialWriter}: the SHA field counts as 0xFF. */
    static int crc(byte[] b) {
        byte[] data = java.util.Arrays.copyOfRange(b, 512, b.length);
        java.util.Arrays.fill(data, 372, 404, (byte) 0xFF);
        int crc = Protocol.crc16(covered(data));
        if (crc == 0) {
            data[372] = 0;
            crc = Protocol.crc16(covered(data));
        }
        return crc;
    }

    private static byte[] covered(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        out.write(data, 12, 740);
        out.write(data, 1008, data.length - 1008);
        return out.toByteArray();
    }

    private static int at(byte[] b, long offset) {
        if (offset < 0 || offset >= b.length) {
            throw new IndexOutOfBoundsException();
        }
        return (int) offset;
    }

    static int le16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static long le32(byte[] b, int off) {
        return le16(b, off) | ((long) le16(b, off + 2) << 16);
    }
}
