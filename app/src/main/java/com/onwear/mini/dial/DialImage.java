package com.onwear.mini.dial;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;

/**
 * Location, size and id of the Realtek image inside a dial BIN, from
 * com.realsil.sdk.dfu.image.stream.BaseBinInputStream and com.realsil.sdk.dfu.f.*.
 *
 * <pre>
 * 0    512-byte MP header: entries of [id LE16][length u8][data]
 * 512  12-byte DFU header (its crc16 is at 518, which DialWriter updates)
 * 524  image
 * </pre>
 *
 * The MP header is never sent: the upload starts at {@link #OFFSET}.
 */
public final class DialImage {

    public static final int OFFSET = 512;
    public static final int HEADER_SIZE = 12;

    /** The 12 bytes at {@link #OFFSET}. */
    public final byte[] header;
    public final int imageId;
    /** Bytes to send from {@link #OFFSET}, including the 12-byte header. */
    public final long size;

    private DialImage(byte[] header, int imageId, long size) {
        this.header = header;
        this.imageId = imageId;
        this.size = size;
    }

    public static DialImage read(File file, int icType) throws IOException {
        byte[] head = new byte[OFFSET + HEADER_SIZE];
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            if (raf.length() <= head.length) {
                throw new IOException("Not a dial file: only " + raf.length() + " bytes");
            }
            raf.readFully(head);
            return parse(head, raf.length(), icType);
        }
    }

    public static DialImage parse(byte[] head, long fileLength, int icType) throws IOException {
        boolean bee2 = icType == 5 || icType == 9 || icType == 12 || icType == 14 || icType == 15;
        boolean bbpro = icType == 4 || icType == 6 || icType == 7 || icType == 8;
        if (!bee2 && !bbpro) {
            throw new IOException("Chip type " + icType + " is not supported for dial uploads");
        }

        int otaVersion = 0;
        int mpImageId = -1;
        long dataLength = -1;
        long mpImageSize = -1;
        int required = 0;
        int off = 0;
        while (off + 3 <= OFFSET) {
            int id = le16(head, off);
            int len = head[off + 2] & 0xFF;
            int data = off + 3;
            if (!isMpId(id) || data + len > OFFSET) {
                break; // padding
            }
            if (id >= 2 && id <= 4 && len > 0) {
                required |= 1 << id;
            }
            if (id == 4 && len >= 4) {
                dataLength = le32(head, data);
            } else if (id == 17 && len >= 1) {
                otaVersion = head[data] & 0xFF;
            } else if (id == 18 && len >= 2) {
                mpImageId = le16(head, data);
            } else if (id == 20 && len >= 4) {
                mpImageSize = le32(head, data);
            }
            off = data + len;
        }
        if (required != 0b11100) {
            throw new IOException("Not a dial file: header entries missing");
        }

        byte[] header = Arrays.copyOfRange(head, OFFSET, OFFSET + HEADER_SIZE);
        // With OTA version 0 the DFU header's id wins, otherwise the MP header's, if present.
        int imageId = otaVersion != 0 && mpImageId >= 0 ? mpImageId : le16(header, bee2 ? 4 : 2);
        long size;
        if (mpImageSize >= 0) {
            size = mpImageSize;
        } else if (dataLength >= 0) {
            size = dataLength;
        } else {
            size = le32(header, 8) + HEADER_SIZE + (bee2 ? 1012 : 0);
        }
        if (size <= HEADER_SIZE || OFFSET + size > fileLength) {
            throw new IOException("Dial file is damaged: image of " + size + " bytes in a file of " + fileLength);
        }
        return new DialImage(header, imageId, size);
    }

    /** Entry ids known to com.realsil.sdk.dfu.e.a. */
    private static boolean isMpId(int id) {
        return (id >= 1 && id <= 4) || (id >= 17 && id <= 22) || id == 27 || id == 29 || id == 30
                || id == 32 || id == 34 || (id >= 80 && id <= 82) || id == 254;
    }

    private static int le16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static long le32(byte[] b, int off) {
        return le16(b, off) | ((long) le16(b, off + 2) << 16);
    }
}
