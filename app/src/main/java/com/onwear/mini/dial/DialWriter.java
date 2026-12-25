package com.onwear.mini.dial;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.util.Log;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Port of com.htsmart.wristband2.dial.DialWriter, including the gui=true path
 * that the original delegated to com.htsmart.wristband2.dial.WriteGUI.
 */
public class DialWriter {
    private static final String TAG = "DialWriter";

    /** Base offset added to every offset stored in the BIN header. */
    private static final long HEADER_BASE = 1536;
    private static final long STYLE_POSITION_OFFSET = 1572;
    private static final long STYLE_CENTER_OFFSET = 1612;
    private static final long[] STYLE_MODULE_OFFSETS = {1616, 1628, 1652};
    private static final long STYLE_TOP_OFFSET = 1732;
    private static final long STYLE_LEFT_OFFSET = 1736;
    private static final long STYLE_RIGHT_OFFSET = 1740;
    private static final long BITMAP_DATA_OFFSET = 1912;
    private static final long BACKGROUND_INDEX_COUNT_OFFSET = 1830;
    private static final long PREVIEW_INDEX_COUNT_OFFSET = 1880;
    private static final long BITMAP_INDEX_OFFSET = 1920;

    /** CRC-16/ARC lookup table (reflected polynomial 0xA001) used by the BIN checksum. */
    private static final int[] CRC_TABLE = {
            0, 49345, 49537, 320, 49921, 960, 640, 49729,
            50689, 1728, 1920, 51009, 1280, 50625, 50305, 1088,
            52225, 3264, 3456, 52545, 3840, 53185, 52865, 3648,
            2560, 51905, 52097, 2880, 51457, 2496, 2176, 51265,
            55297, 6336, 6528, 55617, 6912, 56257, 55937, 6720,
            7680, 57025, 57217, 8000, 56577, 7616, 7296, 56385,
            5120, 54465, 54657, 5440, 55041, 6080, 5760, 54849,
            53761, 4800, 4992, 54081, 4352, 53697, 53377, 4160,
            61441, 12480, 12672, 61761, 13056, 62401, 62081, 12864,
            13824, 63169, 63361, 14144, 62721, 13760, 13440, 62529,
            15360, 64705, 64897, 15680, 65281, 16320, 16000, 65089,
            64001, 15040, 15232, 64321, 14592, 63937, 63617, 14400,
            10240, 59585, 59777, 10560, 60161, 11200, 10880, 59969,
            60929, 11968, 12160, 61249, 11520, 60865, 60545, 11328,
            58369, 9408, 9600, 58689, 9984, 59329, 59009, 9792,
            8704, 58049, 58241, 9024, 57601, 8640, 8320, 57409,
            40961, 24768, 24960, 41281, 25344, 41921, 41601, 25152,
            26112, 42689, 42881, 26432, 42241, 26048, 25728, 42049,
            27648, 44225, 44417, 27968, 44801, 28608, 28288, 44609,
            43521, 27328, 27520, 43841, 26880, 43457, 43137, 26688,
            30720, 47297, 47489, 31040, 47873, 31680, 31360, 47681,
            48641, 32448, 32640, 48961, 32000, 48577, 48257, 31808,
            46081, 29888, 30080, 46401, 30464, 47041, 46721, 30272,
            29184, 45761, 45953, 29504, 45313, 29120, 28800, 45121,
            20480, 37057, 37249, 20800, 37633, 21440, 21120, 37441,
            38401, 22208, 22400, 38721, 21760, 38337, 38017, 21568,
            39937, 23744, 23936, 40257, 24320, 40897, 40577, 24128,
            23040, 39617, 39809, 23360, 39169, 22976, 22656, 38977,
            34817, 18624, 18816, 35137, 19200, 35777, 35457, 19008,
            19968, 36545, 36737, 20288, 36097, 19904, 19584, 35905,
            17408, 33985, 34177, 17728, 34561, 18368, 18048, 34369,
            33281, 17088, 17280, 33601, 16640, 33217, 32897, 16448
    };

    private final File binTemplate;
    private final Bitmap background;
    private final Bitmap preview;
    private final DialDrawer.Position position;
    private final boolean gui;
    private File copyFile;
    private boolean autoScaleBackground;
    private boolean autoScalePreview;
    private int customDialNum = -1;

    public static class WriterException extends Exception {
        public static final int ERROR_BACKGROUND_ACCESS = 2;
        public static final int ERROR_BACKGROUND_SIZE = 3;
        public static final int ERROR_FILE_ACCESS = 0;
        public static final int ERROR_FILE_SIZE = 1;
        public static final int ERROR_PREVIEW_ACCESS = 4;
        public static final int ERROR_PREVIEW_SIZE = 5;
        public static final int ERROR_UNKNOWN = -1;

        private final int errorCode;

        public WriterException(int errorCode) {
            super("Error code:" + errorCode);
            this.errorCode = errorCode;
        }

        public WriterException(int errorCode, Throwable cause) {
            super("Error code:" + errorCode, cause);
            this.errorCode = errorCode;
        }

        public int getErrorCode() {
            return errorCode;
        }
    }

    private enum BitmapType {
        BACKGROUND,
        PREVIEW
    }

    public DialWriter(File binTemplate, Bitmap background, Bitmap preview, DialDrawer.Position position, boolean gui) {
        this.binTemplate = binTemplate;
        this.background = background;
        this.preview = preview;
        this.position = position;
        this.gui = gui;
    }

    private static int crc16(int crc, byte[] data, int offset, int length) {
        for (int i = 0; i < length; i++) {
            crc = CRC_TABLE[(crc ^ data[offset + i]) & 255] ^ (crc >> 8);
        }
        return crc;
    }

    static long readUInt32(byte[] data, int offset) {
        return ((((long) data[offset + 3]) & 255) << 24)
                | (((long) data[offset]) & 255)
                | ((((long) data[offset + 1]) & 255) << 8)
                | ((((long) data[offset + 2]) & 255) << 16);
    }

    private static void copyFile(File source, File target) throws IOException {
        try (FileInputStream in = new FileInputStream(source);
                FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
    }

    static void checkCrc16(RandomAccessFile raf) throws IOException {
        long length = raf.length();
        Log.w(TAG, "check_crc16 fileSize:" + length);
        int size = (int) (length - 512);
        byte[] data = new byte[size];
        raf.seek(512);
        raf.readFully(data, 0, size);
        for (int i = 372; i < 404; i++) {
            data[i] = -1;
        }
        int crc = crc16(0, data, 12, 740);
        int tailLength = (int) ((length + 16) - HEADER_BASE);
        int result = crc16(crc, data, 1008, tailLength);
        if (result == 0) {
            data[372] = 0;
            result = crc16(crc16(0, data, 12, 740), data, 1008, tailLength);
        }
        raf.seek(518);
        raf.write(new byte[]{(byte) (result & 255), (byte) ((result >> 8) & 255)});
    }

    private static void modifyStylePosition(RandomAccessFile raf, DialDrawer.Position position) throws IOException {
        Log.d(TAG, "modifyStylePosition to " + position.getName());
        raf.seek(STYLE_POSITION_OFFSET);
        raf.write(new byte[]{0, 0, 0, 0});
        if (position == DialDrawer.Position.BOTTOM) {
            return;
        }
        byte[] buffer = new byte[4];
        raf.seek(STYLE_CENTER_OFFSET);
        raf.read(buffer);
        int oldX = readShort(buffer, 0);
        int oldY = readShort(buffer, 2);
        Log.d(TAG, "modifyStylePosition old[" + oldX + "," + oldY + "]");
        raf.seek(position == DialDrawer.Position.TOP ? STYLE_TOP_OFFSET
                : position == DialDrawer.Position.LEFT ? STYLE_LEFT_OFFSET : STYLE_RIGHT_OFFSET);
        raf.read(buffer);
        int newX = readShort(buffer, 0);
        int newY = readShort(buffer, 2);
        Log.d(TAG, "modifyStylePosition new[" + newX + "," + newY + "]");
        int deltaX = newX - oldX;
        int deltaY = newY - oldY;
        raf.seek(STYLE_CENTER_OFFSET);
        raf.write(buffer);
        for (long offset : STYLE_MODULE_OFFSETS) {
            raf.seek(offset);
            raf.read(buffer);
            int x = readShort(buffer, 0) + deltaX;
            int y = readShort(buffer, 2) + deltaY;
            buffer[0] = (byte) (x & 255);
            buffer[1] = (byte) ((x >> 8) & 255);
            buffer[2] = (byte) (y & 255);
            buffer[3] = (byte) ((y >> 8) & 255);
            raf.seek(offset);
            raf.write(buffer);
        }
    }

    private static void modifyBitmap(RandomAccessFile raf, BitmapType type, Bitmap bitmap, boolean autoScale)
            throws WriterException, IOException {
        boolean isBackground = type == BitmapType.BACKGROUND;
        String name = isBackground ? "Background" : "Preview";
        byte[] buffer = new byte[4];
        raf.seek(BITMAP_DATA_OFFSET);
        raf.read(buffer);
        long bitmapAddressOffset = readUInt32(buffer, 0) + HEADER_BASE;
        Log.d(TAG, "modifyBitmap[" + name + "] bmpAddrOffset:" + bitmapAddressOffset);
        raf.seek(isBackground ? BACKGROUND_INDEX_COUNT_OFFSET : PREVIEW_INDEX_COUNT_OFFSET);
        raf.read(buffer);
        int bitmapNumber = readShort(buffer, 0);
        Log.d(TAG, "modifyBitmap[" + name + "] bmpNum:" + bitmapNumber);
        long indexOffset = ((long) bitmapNumber * 8) + BITMAP_INDEX_OFFSET;
        raf.seek(indexOffset);
        raf.read(buffer);
        int needWidth = readShort(buffer, 0);
        int needHeight = readShort(buffer, 2);
        Log.d(TAG, "modifyBitmap[" + name + "] need size[" + needWidth + "," + needHeight + "]");
        if (bitmap == null || bitmap.isRecycled()) {
            throw new WriterException(isBackground ? WriterException.ERROR_BACKGROUND_ACCESS : WriterException.ERROR_PREVIEW_ACCESS);
        }
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        Log.d(TAG, "modifyBitmap[" + name + "] bitmap size[" + width + "," + height + "]");
        if (needWidth != width || needHeight != height) {
            if (!autoScale) {
                throw new WriterException(isBackground ? WriterException.ERROR_BACKGROUND_SIZE : WriterException.ERROR_PREVIEW_SIZE);
            }
            try {
                Bitmap scaled = Bitmap.createBitmap(needWidth, needHeight, Bitmap.Config.RGB_565);
                Canvas canvas = new Canvas(scaled);
                float targetWidth = needWidth;
                float sourceWidth = width;
                float targetHeight = needHeight;
                float sourceHeight = height;
                float scale = Math.max(targetWidth / sourceWidth, targetHeight / sourceHeight);
                canvas.scale(scale, scale);
                canvas.translate((targetWidth - (sourceWidth * scale)) / 2.0f, (targetHeight - (scale * sourceHeight)) / 2.0f);
                Paint paint = new Paint();
                paint.setFilterBitmap(true);
                canvas.drawBitmap(bitmap, new Matrix(), paint);
                bitmap = scaled;
            } catch (Exception e) {
                Log.w(TAG, "Scale Bitmap[" + name + "] failed", e);
                throw new WriterException(isBackground ? WriterException.ERROR_BACKGROUND_ACCESS : WriterException.ERROR_PREVIEW_ACCESS);
            }
        }
        raf.seek(indexOffset + 4);
        raf.read(buffer);
        long bitmapOffset = readUInt32(buffer, 0) + bitmapAddressOffset;
        Log.d(TAG, "modifyBitmap[" + name + "] bmpOffset:" + bitmapOffset);
        int[] pixels = new int[needWidth];
        byte[] row = new byte[needWidth * 2];
        for (int y = 0; y < needHeight; y++) {
            try {
                bitmap.getPixels(pixels, 0, needWidth, 0, y, needWidth, 1);
                for (int x = 0; x < needWidth; x++) {
                    int color = pixels[x];
                    int offset = x * 2;
                    row[offset] = (byte) ((((color >> 19) & 31) << 3) | ((color >> 13) & 7));
                    row[offset + 1] = (byte) ((((color >> 10) & 7) << 5) | ((color >> 3) & 31));
                }
                raf.seek(((long) y * 4) + bitmapOffset);
                raf.read(buffer);
                // A row starts with u16 skip and u16 count; only those pixels exist in the file. OnWear's own
                // templates store full rows, but gallery faces leave out see-through edges.
                raf.seek(readUInt32(buffer, 0) + bitmapAddressOffset);
                raf.readFully(buffer);
                int skip = readShort(buffer, 0);
                int count = readShort(buffer, 2);
                if (skip + count > needWidth) {
                    throw new WriterException(WriterException.ERROR_FILE_SIZE);
                }
                raf.write(row, skip * 2, count * 2);
            } catch (WriterException e) {
                throw e;
            } catch (Exception e) {
                Log.w(TAG, "Get Bitmap Pixels [" + name + "] failed", e);
                throw new WriterException(isBackground ? WriterException.ERROR_BACKGROUND_ACCESS : WriterException.ERROR_PREVIEW_ACCESS);
            }
        }
    }

    static short readByte(byte[] data, int offset) {
        return (short) (data[offset] & 255);
    }

    static int readShort(byte[] data, int offset) {
        return ((data[offset + 1] & 255) << 8) | (data[offset] & 255);
    }

    public File execute() throws WriterException {
        File file = binTemplate;
        if (file == null) {
            Log.w(TAG, "mBinFile is null");
            throw new WriterException(WriterException.ERROR_FILE_ACCESS, new NullPointerException("mBinFile is null"));
        }
        if (copyFile != null) {
            try {
                Log.d(TAG, "copy bin file from " + file.getAbsoluteFile() + " to " + copyFile.getAbsolutePath());
                copyFile(binTemplate, copyFile);
                file = copyFile;
            } catch (IOException e) {
                Log.w(TAG, "Copy bin failed", e);
                throw new WriterException(WriterException.ERROR_FILE_ACCESS, e);
            } catch (Exception e) {
                Log.w(TAG, "Copy bin failed", e);
                throw new WriterException(WriterException.ERROR_UNKNOWN, e);
            }
        }
        Log.d(TAG, "start modify bin file:" + file.getAbsolutePath());
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            if (gui) {
                writeGui(raf, background, preview, position, autoScaleBackground, autoScalePreview, customDialNum);
            } else {
                modifyStylePosition(raf, position);
                modifyBitmap(raf, BitmapType.BACKGROUND, background, autoScaleBackground);
                modifyBitmap(raf, BitmapType.PREVIEW, preview, autoScalePreview);
                checkCrc16(raf);
            }
            return file;
        } catch (WriterException e) {
            throw e;
        } catch (EOFException e) {
            Log.w(TAG, "Modify bin failed", e);
            throw new WriterException(WriterException.ERROR_FILE_SIZE, e);
        } catch (IOException e) {
            Log.w(TAG, "Modify bin failed", e);
            throw new WriterException(WriterException.ERROR_FILE_ACCESS, e);
        } catch (ArrayIndexOutOfBoundsException e) {
            Log.w(TAG, "Modify bin failed", e);
            throw new WriterException(WriterException.ERROR_FILE_SIZE, e);
        } catch (Exception e) {
            Log.w(TAG, "Modify bin failed", e);
            throw new WriterException(WriterException.ERROR_UNKNOWN, e);
        }
    }

    public void setAutoScaleBackground(boolean autoScale) {
        this.autoScaleBackground = autoScale;
    }

    public void setAutoScalePreview(boolean autoScale) {
        this.autoScalePreview = autoScale;
    }

    public void setCopyFile(File file) {
        this.copyFile = file;
    }

    public void setCustomDialNum(int dialNum) {
        if (dialNum < 0 || dialNum > 16777216) {
            throw new IllegalArgumentException("dialNum limit in [0-16,777,216]");
        }
        this.customDialNum = dialNum;
    }

    // ---------------------------------------------------------------------------------------------
    // gui=true path, ported from WriteGUI.
    // ---------------------------------------------------------------------------------------------

    private static final byte[] PALETTE_RGB565 = new byte[512];
    private static final int[] MATCH_565 = new int[256];
    private static final int[] MATCH_555 = new int[256];
    private static final int[] MATCH_434 = new int[256];
    private static final int[] MATCH_444 = new int[256];
    private static final int[] MATCH_343 = new int[256];
    private static final int[] MATCH_333 = new int[256];
    private static final int[] MATCH_232 = new int[256];
    private static final int[] MATCH_222 = new int[256];
    private static final int[] MATCH_111 = new int[256];

    private static class GuiModule {
        short enable;
        short styleNumber;
        int x;
        int y;
        int width;
        int height;

        static GuiModule read(byte[] data, int offset) {
            GuiModule module = new GuiModule();
            module.enable = readByte(data, offset);
            module.styleNumber = readByte(data, offset + 1);
            module.x = readShort(data, offset + 2);
            module.y = readShort(data, offset + 4);
            module.width = readShort(data, offset + 6);
            module.height = readShort(data, offset + 8);
            return module;
        }

        @Override
        public String toString() {
            return "Module_t{enable=" + enable + ", style_number=" + styleNumber + ", x=" + x + ", y=" + y
                    + ", width=" + width + ", height=" + height + '}';
        }
    }

    private static class GuiControl {
        short index;
        short control;
        short enable;
        short type;
        short x;
        short y;
        short unionX0WidthXAdd;
        short unionY0HeightYAdd;
        int imageId;
        short align;
        short unionTimeStyleNumberLanguage;
        short number;
        short module;
        short style;
        short reserved;
        int[] styleId;

        static GuiControl read(RandomAccessFile raf) throws IOException {
            GuiControl control = new GuiControl();
            byte[] buffer = new byte[32];
            raf.read(buffer);
            control.index = readByte(buffer, 0);
            control.control = readByte(buffer, 1);
            control.enable = readByte(buffer, 2);
            control.type = readByte(buffer, 3);
            control.x = (short) readShort(buffer, 4);
            control.y = (short) readShort(buffer, 6);
            control.unionX0WidthXAdd = (short) readShort(buffer, 8);
            control.unionY0HeightYAdd = (short) readShort(buffer, 10);
            control.imageId = readShort(buffer, 12);
            control.align = readByte(buffer, 14);
            control.unionTimeStyleNumberLanguage = readByte(buffer, 15);
            control.number = readByte(buffer, 16);
            control.module = readByte(buffer, 17);
            control.style = readByte(buffer, 18);
            control.reserved = readByte(buffer, 19);
            control.styleId = new int[6];
            for (int i = 0; i < 6; i++) {
                control.styleId[i] = readShort(buffer, 20 + i * 2);
            }
            return control;
        }

        @Override
        public String toString() {
            return "WatchFaceControl_t{index=" + index + ", control=" + control + ", enable=" + enable + ", type=" + type
                    + ", x=" + x + ", y=" + y + ", union_x0_width_x_add=" + unionX0WidthXAdd
                    + ", union_y0_height_y_add=" + unionY0HeightYAdd + ", Imageid=" + imageId + ", align=" + align
                    + ", union_time_style_number_language=" + unionTimeStyleNumberLanguage + ", number=" + number
                    + ", module=" + module + ", style=" + style + ", reserved=" + reserved + '}';
        }
    }

    private static class GuiHeader {
        long controlOffset;
        int controlNumber;
        int controlSize;
        long bitmapIndexOffset;
        int bitmapIndexNumber;
        int bitmapIndexSize;
        long bmFontIndexOffset;
        int bmFontIndexNumber;
        int bmFontAsciiNumber;
        int bmFontIndexSize;
        int reserved;
        long bitmapDataOffset;
        int previewId;
        short isHaveModule;
        short moduleNumber;
        GuiModule[] modules;

        static GuiHeader read(RandomAccessFile raf) throws IOException {
            GuiHeader header = new GuiHeader();
            byte[] buffer = new byte[76];
            raf.read(buffer);
            header.controlOffset = readUInt32(buffer, 0);
            header.controlNumber = readShort(buffer, 4);
            header.controlSize = readShort(buffer, 6);
            header.bitmapIndexOffset = readUInt32(buffer, 8);
            header.bitmapIndexNumber = readShort(buffer, 12);
            header.bitmapIndexSize = readShort(buffer, 14);
            header.bmFontIndexOffset = readUInt32(buffer, 16);
            header.bmFontIndexNumber = readShort(buffer, 20);
            header.bmFontAsciiNumber = readShort(buffer, 22);
            header.bmFontIndexSize = readShort(buffer, 24);
            header.reserved = readShort(buffer, 26);
            header.bitmapDataOffset = readUInt32(buffer, 28);
            header.previewId = readShort(buffer, 32);
            header.isHaveModule = readByte(buffer, 34);
            header.moduleNumber = readByte(buffer, 35);
            header.modules = new GuiModule[]{
                    GuiModule.read(buffer, 36),
                    GuiModule.read(buffer, 46),
                    GuiModule.read(buffer, 56),
                    GuiModule.read(buffer, 66)
            };
            return header;
        }

        @Override
        public String toString() {
            return "WatchFaceOffset_t{control_offset=" + controlOffset + ", control_number=" + controlNumber
                    + ", control_size=" + controlSize + ", bitmap_index_offset=" + bitmapIndexOffset
                    + ", bitmap_index_number=" + bitmapIndexNumber + ", bitmap_index_size=" + bitmapIndexSize
                    + ", bm_font_index_offset=" + bmFontIndexOffset + ", bm_font_index_number=" + bmFontIndexNumber
                    + ", bm_font_ascii_number=" + bmFontAsciiNumber + ", bm_font_index_size=" + bmFontIndexSize
                    + ", reserved=" + reserved + ", bitmap_data_offset=" + bitmapDataOffset + ", preview_id=" + previewId
                    + ", is_have_module=" + isHaveModule + ", module_number=" + moduleNumber + '}';
        }
    }

    /**
     * Builds the adaptive palette for an 8bpp dial image. Returns the number of colors found.
     */
    private static int buildPalette(Bitmap bitmap) throws WriterException {
        int[] colors = new int[65536];
        int[] counts = new int[65536];
        byte[] argb = new byte[4];
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int depth = 16;
        int colorCount = 0;
        boolean rescan = false;
        byte prev0 = 0;
        byte prev1 = 0;
        byte prev2 = 0;
        while (true) {
            colorCount = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int pixel = bitmap.getPixel(x, y);
                    argb[0] = (byte) (pixel & 255);
                    argb[1] = (byte) ((pixel >> 8) & 255);
                    argb[2] = (byte) ((pixel >> 16) & 255);
                    argb[3] = (byte) ((pixel >> 24) & 255);
                    byte c0 = 0;
                    byte c1 = 0;
                    byte c2 = 0;
                    if ((argb[3] & 255) > 90) {
                        c0 = argb[0];
                        c1 = argb[1];
                        c2 = argb[2];
                    }
                    int key;
                    switch (depth) {
                        case 16:
                            key = (((c0 & 255) >> 3) << 16) | (((c1 & 255) >> 2) << 8) | ((c2 & 255) >> 3);
                            break;
                        case 15:
                            key = (((c0 & 255) >> 3) << 16) | (((c1 & 255) >> 3) << 8) | ((c2 & 255) >> 3);
                            break;
                        case 13:
                            key = (((c0 & 255) >> 4) << 16) | (((c1 & 255) >> 3) << 8) | ((c2 & 255) >> 4);
                            break;
                        case 12:
                            key = (((c0 & 255) >> 4) << 16) | (((c1 & 255) >> 4) << 8) | ((c2 & 255) >> 4);
                            break;
                        case 10:
                            key = (((c0 & 255) >> 5) << 16) | (((c1 & 255) >> 4) << 8) | ((c2 & 255) >> 5);
                            break;
                        case 9:
                            key = (((c0 & 255) >> 5) << 16) | (((c1 & 255) >> 5) << 8) | ((c2 & 255) >> 5);
                            break;
                        default:
                            key = 0;
                            break;
                    }
                    boolean found = false;
                    for (int i = 0; i < colorCount; i++) {
                        if (colors[i] == key) {
                            counts[i]++;
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        counts[colorCount] = 1;
                        colors[colorCount] = key;
                        colorCount++;
                    }
                }
            }
            if (rescan) {
                break;
            }
            if (colorCount < 512) {
                if (colorCount >= 256 || depth >= 16) {
                    break;
                }
                depth++;
                if (depth == 11) {
                    depth = 12;
                } else if (depth == 14) {
                    depth = 15;
                }
                rescan = true;
            } else if (depth > 13) {
                depth--;
                if (depth == 14) {
                    depth = 13;
                }
            } else if (depth == 13) {
                if (colorCount < 896) {
                    break;
                }
                depth--;
            } else if (depth == 12) {
                if (colorCount < 960) {
                    break;
                }
                depth = 10;
            } else {
                if (depth != 10 || colorCount < 1024) {
                    break;
                }
                depth = 9;
            }
        }
        for (int i = 0; i < colorCount; i++) {
            for (int j = i + 1; j < colorCount; j++) {
                if (counts[i] < counts[j]) {
                    int color = colors[i];
                    colors[i] = colors[j];
                    colors[j] = color;
                    int count = counts[i];
                    counts[i] = counts[j];
                    counts[j] = count;
                }
            }
        }
        int index = 0;
        if (colorCount > 256) {
            while (index < 256) {
                byte p0;
                byte p1;
                byte p2;
                switch (depth) {
                    case 16:
                        p0 = (byte) (((colors[index] >> 16) & 255) << 3);
                        p1 = (byte) (((colors[index] >> 8) & 255) << 2);
                        p2 = (byte) ((colors[index] & 255) << 3);
                        break;
                    case 15:
                        p0 = (byte) (((colors[index] >> 16) & 255) << 3);
                        p1 = (byte) (((colors[index] >> 8) & 255) << 3);
                        p2 = (byte) ((colors[index] & 255) << 3);
                        break;
                    case 13:
                        p0 = (byte) (((colors[index] >> 16) & 255) << 4);
                        p1 = (byte) (((colors[index] >> 8) & 255) << 3);
                        p2 = (byte) ((colors[index] & 255) << 4);
                        break;
                    case 12:
                        p0 = (byte) (((colors[index] >> 16) & 255) << 4);
                        p1 = (byte) (((colors[index] >> 8) & 255) << 4);
                        p2 = (byte) ((colors[index] & 255) << 4);
                        break;
                    case 10:
                        p0 = (byte) (((colors[index] >> 16) & 255) << 5);
                        p1 = (byte) (((colors[index] >> 8) & 255) << 4);
                        p2 = (byte) ((colors[index] & 255) << 5);
                        break;
                    case 9:
                        p0 = (byte) (((colors[index] >> 16) & 255) << 5);
                        p1 = (byte) (((colors[index] >> 8) & 255) << 5);
                        p2 = (byte) ((colors[index] & 255) << 5);
                        break;
                    default:
                        p0 = prev0;
                        p1 = prev1;
                        p2 = prev2;
                        break;
                }
                int v0 = p0 & 255;
                int v1 = p1 & 255;
                int v2 = p2 & 255;
                MATCH_565[index] = ((v0 >> 3) << 16) | ((v1 >> 2) << 8) | (v2 >> 3);
                MATCH_555[index] = ((v0 >> 3) << 16) | ((v1 >> 3) << 8) | (v2 >> 3);
                MATCH_434[index] = ((v0 >> 4) << 16) | ((v1 >> 3) << 8) | (v2 >> 4);
                MATCH_444[index] = ((v0 >> 4) << 16) | ((v1 >> 4) << 8) | (v2 >> 4);
                MATCH_343[index] = ((v0 >> 5) << 16) | ((v1 >> 4) << 8) | (v2 >> 5);
                MATCH_333[index] = ((v0 >> 5) << 16) | ((v1 >> 5) << 8) | (v2 >> 5);
                MATCH_232[index] = ((v0 >> 6) << 16) | ((v1 >> 5) << 8) | (v2 >> 6);
                MATCH_222[index] = ((v0 >> 6) << 16) | ((v1 >> 6) << 8) | (v2 >> 6);
                MATCH_111[index] = ((v0 >> 7) << 16) | ((v1 >> 7) << 8) | (v2 >> 7);
                byte b0 = (byte) (v0 >> 3);
                byte b1 = (byte) (v1 >> 2);
                byte b2 = (byte) (v2 >> 3);
                int o = index * 2;
                int s1 = b1 & 255;
                PALETTE_RGB565[o] = (byte) (((b2 & 255) << 3) | (s1 >> 3));
                PALETTE_RGB565[o + 1] = (byte) ((s1 << 5) | (b0 & 255));
                index++;
                prev1 = b1;
                prev2 = b2;
                prev0 = b0;
            }
        } else {
            while (index < colorCount) {
                MATCH_565[index] = colors[index];
                byte b0 = (byte) ((MATCH_565[index] >> 16) & 255);
                byte b1 = (byte) ((MATCH_565[index] >> 8) & 255);
                byte b2 = (byte) (MATCH_565[index] & 255);
                int o = index * 2;
                int s1 = b1 & 255;
                PALETTE_RGB565[o] = (byte) (((b2 & 255) << 3) | (s1 >> 3));
                PALETTE_RGB565[o + 1] = (byte) ((b0 & 255) | (s1 << 5));
                index++;
            }
        }
        return colorCount;
    }

    private static int paletteIndex(int colorCount, byte c0, byte c1, byte c2) {
        if (colorCount > 256) {
            int v0 = c0 & 255;
            int v1 = c1 & 255;
            int v2 = c2 & 255;
            int key = ((v0 >> 3) << 16) | ((v1 >> 2) << 8) | (v2 >> 3);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_565[i]) {
                    return i;
                }
            }
            key = ((v0 >> 3) << 16) | ((v1 >> 3) << 8) | (v2 >> 3);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_555[i]) {
                    return i;
                }
            }
            key = ((v0 >> 4) << 16) | ((v1 >> 3) << 8) | (v2 >> 4);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_434[i]) {
                    return i;
                }
            }
            key = ((v0 >> 4) << 16) | ((v1 >> 4) << 8) | (v2 >> 4);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_444[i]) {
                    return i;
                }
            }
            key = ((v0 >> 5) << 16) | ((v1 >> 4) << 8) | (v2 >> 5);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_343[i]) {
                    return i;
                }
            }
            key = ((v0 >> 5) << 16) | ((v1 >> 5) << 8) | (v2 >> 5);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_333[i]) {
                    return i;
                }
            }
            key = ((v0 >> 6) << 16) | ((v1 >> 5) << 8) | (v2 >> 6);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_232[i]) {
                    return i;
                }
            }
            key = ((v0 >> 6) << 16) | ((v1 >> 6) << 8) | (v2 >> 6);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_222[i]) {
                    return i;
                }
            }
            key = ((v0 >> 7) << 16) | ((v1 >> 7) << 8) | (v2 >> 7);
            for (int i = 0; i < 256; i++) {
                if (key == MATCH_111[i]) {
                    return i;
                }
            }
        } else {
            int key = (((c0 & 255) >> 3) << 16) | (((c1 & 255) >> 2) << 8) | ((c2 & 255) >> 3);
            for (int i = 0; i < colorCount; i++) {
                if (key == MATCH_565[i]) {
                    return i;
                }
            }
        }
        return 0;
    }

    private static void writeGui(RandomAccessFile raf, Bitmap background, Bitmap preview, DialDrawer.Position position,
            boolean autoScaleBackground, boolean autoScalePreview, int customDialNum) throws WriterException, IOException {
        byte[] buffer = new byte[64];
        raf.seek(1552);
        raf.read(buffer, 0, 4);
        long addrOffset = readUInt32(buffer, 0);
        raf.seek(1568);
        raf.read(buffer, 0, 4);
        Log.d(TAG, "addr_offset:" + addrOffset + "  lcd_width:" + readShort(buffer, 0) + "  lcd_height:" + readShort(buffer, 2));
        long headerOffset = addrOffset + HEADER_BASE;
        raf.seek(headerOffset);
        GuiHeader header = GuiHeader.read(raf);
        Log.d(TAG, header.toString());

        for (int i = 0; i < header.controlNumber; i++) {
            long controlOffset = header.controlOffset + ((long) header.controlSize * i) + HEADER_BASE;
            raf.seek(controlOffset);
            GuiControl control = GuiControl.read(raf);
            Log.d(TAG, control.toString());

            Bitmap bitmap = null;
            String name = "";
            boolean autoScale = false;
            BitmapType type = null;
            short controlKind = control.control;
            if (controlKind == 0) {
                if (control.module == 0) {
                    type = BitmapType.BACKGROUND;
                    name = "background";
                    bitmap = background;
                    autoScale = autoScaleBackground;
                }
            } else if (controlKind == 6) {
                if (control.type == 1) {
                    type = BitmapType.PREVIEW;
                    name = "preview";
                    bitmap = preview;
                    autoScale = autoScalePreview;
                }
            } else if (controlKind == 9 && header.moduleNumber == 1) {
                int x;
                int y;
                if (position == DialDrawer.Position.TOP) {
                    x = header.modules[1].x;
                    y = header.modules[1].y;
                } else if (position == DialDrawer.Position.BOTTOM) {
                    x = header.modules[0].x;
                    y = header.modules[0].y;
                } else if (position == DialDrawer.Position.LEFT) {
                    x = header.modules[2].x;
                    y = header.modules[2].y;
                } else if (position == DialDrawer.Position.RIGHT) {
                    x = header.modules[3].x;
                    y = header.modules[3].y;
                } else {
                    x = 0;
                    y = 0;
                }
                control.x = (short) x;
                control.y = (short) y;
                header.modules[0].x = (short) x;
                header.modules[0].y = (short) y;
                buffer[0] = (byte) x;
                buffer[1] = (byte) (x >> 8);
                buffer[2] = (byte) y;
                buffer[3] = (byte) (y >> 8);
                raf.seek(38 + headerOffset);
                raf.write(buffer, 0, 4);
                raf.seek(controlOffset + 4);
                raf.write(buffer, 0, 4);
            }
            if (bitmap == null) {
                continue;
            }

            raf.seek(header.bitmapIndexOffset + ((long) control.imageId * 12) + 2 + HEADER_BASE);
            raf.read(buffer, 0, 10);
            short bpp = readByte(buffer, 0);
            int bitmapWidth = readShort(buffer, 2);
            int bitmapHeight = readShort(buffer, 4);
            long bitmapAddress = readUInt32(buffer, 6);
            Log.d(TAG, "bitmap_bpp=" + bpp + " bitmap_width=" + bitmapWidth + " bitmap_height=" + bitmapHeight
                    + " bitmap_address=" + bitmapAddress);
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            Log.d(TAG, "modifyBitmap[" + name + "] bitmap size[" + width + "," + height + "]");
            boolean sizeMatches = bitmapWidth == width && bitmapHeight == height;
            boolean isArgb8888 = bitmap.getConfig() == Bitmap.Config.ARGB_8888;
            if (!sizeMatches || !isArgb8888) {
                if (isArgb8888 && !autoScale) {
                    throw new WriterException(type == BitmapType.BACKGROUND
                            ? WriterException.ERROR_BACKGROUND_SIZE : WriterException.ERROR_PREVIEW_SIZE);
                }
                try {
                    Bitmap scaled = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(scaled);
                    float targetWidth = bitmapWidth;
                    float sourceWidth = width;
                    float targetHeight = bitmapHeight;
                    float sourceHeight = height;
                    float scale = Math.max(targetWidth / sourceWidth, targetHeight / sourceHeight);
                    canvas.scale(scale, scale);
                    canvas.translate((targetWidth - (sourceWidth * scale)) / 2.0f,
                            (targetHeight - (scale * sourceHeight)) / 2.0f);
                    Paint paint = new Paint();
                    paint.setFilterBitmap(true);
                    canvas.drawBitmap(bitmap, new Matrix(), paint);
                    bitmap = scaled;
                } catch (Exception e) {
                    Log.w(TAG, "Scale Bitmap[" + name + "] failed", e);
                    throw new WriterException(type == BitmapType.BACKGROUND
                            ? WriterException.ERROR_BACKGROUND_ACCESS : WriterException.ERROR_PREVIEW_ACCESS);
                }
            }

            int colorNumber;
            if (bpp == 8) {
                colorNumber = buildPalette(bitmap);
                Log.d(TAG, "color_number=" + colorNumber);
                raf.seek(bitmapAddress + ((long) (bitmapHeight + 1) * 4) + HEADER_BASE);
                int capped = colorNumber > 256 ? 256 : colorNumber;
                buffer[0] = (byte) (capped & 255);
                buffer[1] = (byte) ((capped >> 8) & 255);
                buffer[2] = 0;
                buffer[3] = 0;
                raf.write(buffer, 0, 4);
                raf.write(PALETTE_RGB565, 0, capped * 2);
                Log.d(TAG, "buff={" + capped + "," + (buffer[0] & 255) + "," + (buffer[1] & 255) + ","
                        + (buffer[2] & 255) + "," + (buffer[3] & 255) + "}");
            } else {
                colorNumber = 0;
            }

            byte[] pixel = new byte[4];
            byte[] row = new byte[2000];
            if (bpp == 1) {
                for (int y = 0; y < bitmapHeight; y++) {
                    for (int x = 0; x < bitmapWidth; x++) {
                        int value = bitmap.getPixel(x, y);
                        pixel[0] = (byte) (value & 255);
                        pixel[1] = (byte) ((value >> 8) & 255);
                        pixel[2] = (byte) ((value >> 16) & 255);
                        pixel[3] = (byte) ((value >> 24) & 255);
                        byte c0;
                        byte c1;
                        byte c2;
                        if ((pixel[3] & 255) > 90) {
                            c0 = pixel[0];
                            c1 = pixel[1];
                            c2 = pixel[2];
                        } else {
                            c0 = 0;
                            c1 = 0;
                            c2 = 0;
                        }
                        int offset = x * 2;
                        row[offset] = (byte) (((c1 & 255) >> 5) | (c2 & 248));
                        row[offset + 1] = (byte) (((c1 << 3) & 224) | ((c0 & 255) >> 3));
                    }
                    raf.seek(bitmapAddress + ((long) y * 4) + HEADER_BASE);
                    raf.read(buffer, 0, 4);
                    raf.seek(readUInt32(buffer, 0) + HEADER_BASE);
                    raf.write(row, 0, bitmapWidth * 2);
                }
            } else if (bpp == 8) {
                for (int y = 0; y < bitmapHeight; y++) {
                    for (int x = 0; x < bitmapWidth; x++) {
                        int value = bitmap.getPixel(x, y);
                        pixel[0] = (byte) (value & 255);
                        pixel[1] = (byte) ((value >> 8) & 255);
                        pixel[2] = (byte) ((value >> 16) & 255);
                        pixel[3] = (byte) ((value >> 24) & 255);
                        byte c0;
                        byte c1;
                        byte c2;
                        if ((pixel[3] & 255) > 90) {
                            c0 = pixel[0];
                            c1 = pixel[1];
                            c2 = pixel[2];
                        } else {
                            c0 = 0;
                            c1 = 0;
                            c2 = 0;
                        }
                        row[x] = (byte) paletteIndex(colorNumber, c0, c1, c2);
                    }
                    raf.seek(bitmapAddress + ((long) y * 4) + HEADER_BASE);
                    raf.read(buffer, 0, 4);
                    raf.seek(readUInt32(buffer, 0) + HEADER_BASE);
                    raf.write(row, 0, bitmapWidth);
                }
            }
        }
        if (customDialNum > 0) {
            raf.seek(1544);
            buffer[0] = (byte) (customDialNum & 255);
            buffer[1] = (byte) ((customDialNum >> 8) & 255);
            buffer[2] = (byte) ((customDialNum >> 16) & 255);
            raf.write(buffer, 0, 3);
        }
        checkCrc16(raf);
    }
}
