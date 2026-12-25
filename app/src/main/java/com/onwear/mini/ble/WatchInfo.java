package com.onwear.mini.ble;

import java.util.HashMap;
import java.util.Map;

/**
 * The watch's configuration (02/20 -> 02/21): version, capability flags and current settings,
 * from com.htsmart.wristband2.bean.WristbandConfig and WristbandVersion.
 *
 * <p>Layout: repeated [key][length][data]. Setting blocks are kept as raw bytes, so unknown
 * bytes survive when a setting is changed and written back.
 */
public final class WatchInfo {

    public static final int FUNCTION = 26;
    public static final int HEALTH_MONITOR = 36;
    public static final int SEDENTARY = 39;
    public static final int DRINK = 42;
    public static final int WRIST_LIGHT = 45;
    public static final int HEART_RATE_ALERT = 72;
    public static final int DND = 78;
    public static final int HAND_WASH = 100;
    private static final int VERSION = 17;

    private final byte[] version;
    private final Map<Integer, byte[]> blocks = new HashMap<>();

    private WatchInfo(byte[] version) {
        this.version = version;
    }

    /** Returns null if the data is not a configuration. */
    public static WatchInfo parse(byte[] b) {
        if (b == null || b.length < 40 || b[0] != VERSION || (b[1] & 0xFF) < 38) {
            return null;
        }
        byte[] version = new byte[38];
        System.arraycopy(b, 2, version, 0, 38);
        WatchInfo info = new WatchInfo(version);
        int off = 0;
        while (off + 2 <= b.length) {
            int key = b[off] & 0xFF;
            int len = b[off + 1] & 0xFF;
            off += 2;
            if (off + len > b.length) {
                break;
            }
            byte[] data = new byte[len];
            System.arraycopy(b, off, data, 0, len);
            info.blocks.put(key, data);
            off += len;
        }
        return info;
    }

    /** A copy of a setting block, zero-padded to {@code length}. */
    public synchronized byte[] block(int key, int length) {
        byte[] out = new byte[length];
        byte[] have = blocks.get(key);
        if (have != null) {
            System.arraycopy(have, 0, out, 0, Math.min(length, have.length));
        }
        return out;
    }

    public synchronized boolean has(int key) {
        return blocks.containsKey(key);
    }

    public synchronized void setBlock(int key, byte[] data) {
        blocks.put(key, data.clone());
    }

    private boolean flag(int index, int bit) {
        return (version[index] & (1 << bit)) != 0;
    }

    public boolean heartRate() {
        return flag(9, 0);
    }

    public boolean oxygen() {
        return flag(9, 1);
    }

    public boolean bloodPressure() {
        return flag(9, 2);
    }

    public boolean weather() {
        return flag(9, 4);
    }

    public boolean sport() {
        return flag(9, 6);
    }

    public boolean sportHeartRate() {
        return flag(8, 1);
    }

    public boolean stress() {
        return flag(8, 5);
    }

    /** Values measured by hand on the watch can be synced too. */
    public boolean measurements() {
        return flag(7, 6);
    }

    public boolean airPumpBloodPressure() {
        return flag(7, 5);
    }

    public boolean stepExtra() {
        return flag(37, 3);
    }

    public boolean heartRateAlert() {
        return flag(37, 4);
    }

    public boolean dnd() {
        return flag(36, 0);
    }

    public boolean newSleep() {
        return flag(36, 4);
    }

    public boolean contacts() {
        return flag(36, 7);
    }

    public boolean healthInterval() {
        return flag(35, 2);
    }

    public boolean sedentaryInterval() {
        return flag(35, 3);
    }

    public boolean weatherForecast() {
        return flag(35, 4);
    }

    public boolean handWash() {
        return flag(35, 5);
    }

    public boolean weatherSwitch() {
        return flag(35, 7);
    }

    public boolean lcdShape() {
        return flag(33, 2);
    }

    /** For example "1.23", formatted the way OnWear shows it. */
    public String firmware() {
        StringBuilder hex = hex(24, 4);
        try {
            StringBuilder s = new StringBuilder(String.valueOf(Integer.parseInt(hex.toString())));
            return s.length() > 1 ? s.insert(1, '.').toString() : s.toString();
        } catch (NumberFormatException e) {
            return hex.toString();
        }
    }

    public String model() {
        return hex(0, 6).toString().replaceFirst("^0+", "");
    }

    private StringBuilder hex(int off, int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = off; i < off + len; i++) {
            sb.append(Character.forDigit((version[i] >> 4) & 0xF, 16)).append(Character.forDigit(version[i] & 0xF, 16));
        }
        return sb;
    }
}
