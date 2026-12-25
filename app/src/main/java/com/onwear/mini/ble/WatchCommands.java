package com.onwear.mini.ble;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/** Keys and payloads of the HTSmart commands we use, from com.htsmart.wristband2.a.e.a. */
public final class WatchCommands {

    public static final int CMD_SYSTEM = 2;
    public static final int KEY_TIME = 1;
    public static final int KEY_ALARMS_SET = 2;
    public static final int KEY_ALARMS_GET = 3;
    public static final int KEY_ALARMS_RESP = 4;
    public static final int KEY_USER = 5;
    public static final int KEY_GOALS = 6;
    public static final int KEY_FUNCTION = 24;
    public static final int KEY_BATTERY = 0x1B;
    public static final int KEY_BATTERY_RESP = 0x1C;
    public static final int KEY_CONFIG = 32;
    public static final int KEY_CONFIG_RESP = 33;
    public static final int KEY_HEALTH_MONITOR = 34;
    public static final int KEY_SEDENTARY = 37;
    public static final int KEY_DRINK = 40;
    public static final int KEY_WRIST_LIGHT = 0x2B;
    public static final int KEY_WEATHER_REQUEST = 53;
    public static final int KEY_WEATHER = 54;
    public static final int KEY_LANGUAGE = 58;
    public static final int KEY_FIND_WATCH = 0x3B;
    public static final int KEY_FIND_PHONE = 60;
    public static final int KEY_FIND_PHONE_REPLY = 61;
    public static final int KEY_RESET = 64;
    public static final int KEY_TURN_OFF = 65;
    public static final int KEY_RESTART = 66;
    public static final int KEY_HEART_RATE_ALERT = 70;
    public static final int KEY_DND = 0x4C;
    public static final int KEY_SDK_FUNCTION = 80;
    public static final int KEY_CONFIG_CHANGED = 81;
    public static final int KEY_DIAL_INFO = 82;
    public static final int KEY_DIAL_INFO_RESP = 83;
    public static final int KEY_CONTACTS_SET = 84;
    public static final int KEY_CONTACTS_GET = 85;
    public static final int KEY_CONTACTS_RESP = 86;
    public static final int KEY_HAND_WASH = 98;
    public static final int KEY_ALARMS_CHANGED = 109;
    public static final int KEY_FIND_PHONE_STOP = 124;
    public static final int KEY_LCD_SHAPE = 125;
    public static final int KEY_LCD_SHAPE_RESP = 126;
    public static final int KEY_BOND = 134;

    public static final int CMD_AUTH = 3;
    public static final int KEY_BIND = 0x11;
    public static final int KEY_BIND_RESP = 0x12;
    public static final int KEY_LOGIN = 0x13;
    public static final int KEY_LOGIN_RESP = 0x14;
    public static final int KEY_UNBIND = 0x15;
    public static final int KEY_UNBIND_RESP = 0x16;

    public static final int CMD_MEDIA = 7;
    public static final int KEY_SHUTTER = 1;
    public static final int KEY_CAMERA = 2;
    public static final int KEY_MUSIC = 3;
    public static final int KEY_CAMERA_WAKE = 4;
    public static final int KEY_CAMERA_EXIT = 5;

    /** Bits of the 2-byte function block (last byte, bit 0 first). */
    public static final int FUNCTION_RIGHT_HAND = 0;
    public static final int FUNCTION_12_HOUR = 2;
    public static final int FUNCTION_IMPERIAL = 3;
    public static final int FUNCTION_FAHRENHEIT = 4;
    public static final int FUNCTION_WEATHER = 5;

    public static final int MAX_CONTACTS = 10;

    private WatchCommands() {
    }

    /** 4-byte packed date/time, from com.htsmart.wristband2.a.e.a.a(long). */
    public static byte[] timePayload(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        int year = c.get(Calendar.YEAR) - 2000;
        int month = c.get(Calendar.MONTH) + 1;
        int day = c.get(Calendar.DAY_OF_MONTH);
        int hour = c.get(Calendar.HOUR_OF_DAY);
        int minute = c.get(Calendar.MINUTE);
        int second = c.get(Calendar.SECOND);
        return new byte[]{
                (byte) ((year << 2) | (month >> 2)),
                (byte) ((month << 6) | (day << 1) | (hour >> 4)),
                (byte) ((hour << 4) | (minute >> 2)),
                (byte) ((minute << 6) | second)
        };
    }

    public static byte[] userPayload(boolean male, int age, float heightCm, float weightKg) {
        int h = (int) (heightCm * 10) / 5;
        int w = (int) (weightKg * 10) / 5;
        return new byte[]{
                (byte) ((male ? 0x80 : 0) | (age & 0x7F)),
                (byte) (h >> 1),
                (byte) ((h << 7) | (w >> 3)),
                (byte) (w << 5)
        };
    }

    /** Distance goes out in cm, energy in cal. */
    public static byte[] goalsPayload(int steps, int km, int kcal) {
        byte[] b = new byte[12];
        putBe32(b, 0, steps);
        putBe32(b, 4, km * 100000);
        putBe32(b, 8, kcal * 1000);
        return b;
    }

    /** A day of weather; codes are the watch's own, see net.Weather. */
    public static final class Forecast {
        public final int low;
        public final int high;
        public final int code;

        public Forecast(int low, int high, int code) {
            this.low = low;
            this.high = high;
            this.code = code;
        }
    }

    public static byte[] weatherPayload(String city, long now, int current, Forecast today,
                                        List<Forecast> next, boolean withForecast) {
        if (!withForecast) {
            byte[] name = utf8(city, 30);
            byte[] b = new byte[35];
            putWeather(b, current, today, name);
            return b;
        }
        byte[] name = utf8(city, 64);
        byte[] b = new byte[5 + name.length + 4 + 1 + next.size() * 3];
        putWeather(b, current, today, name);
        int off = 5 + name.length;
        System.arraycopy(timePayload(now), 0, b, off, 4);
        off += 4;
        b[off++] = (byte) next.size();
        for (Forecast f : next) {
            b[off++] = (byte) f.low;
            b[off++] = (byte) f.high;
            b[off++] = (byte) f.code;
        }
        return b;
    }

    private static void putWeather(byte[] b, int current, Forecast today, byte[] name) {
        b[0] = (byte) current;
        b[1] = (byte) today.low;
        b[2] = (byte) today.high;
        b[3] = (byte) today.code;
        b[4] = (byte) name.length;
        System.arraycopy(name, 0, b, 5, name.length);
    }

    /** {name, number} pairs, split over several packets when long. */
    public static List<byte[]> contactsPayloads(List<String[]> contacts) {
        List<byte[]> out = new ArrayList<>();
        byte[] buf = new byte[277];
        int off = 1;
        for (int i = 0; i < contacts.size(); i++) {
            byte[] name = utf8(contacts.get(i)[0], 32);
            byte[] number = utf8(contacts.get(i)[1], 20);
            if (off + 3 + name.length + number.length >= buf.length) {
                out.add(Arrays.copyOf(buf, off));
                off = 1;
            }
            buf[off++] = (byte) i;
            buf[off++] = (byte) number.length;
            System.arraycopy(number, 0, buf, off, number.length);
            off += number.length;
            buf[off++] = (byte) name.length;
            System.arraycopy(name, 0, buf, off, name.length);
            off += name.length;
        }
        out.add(Arrays.copyOf(buf, off));
        for (byte[] b : out) {
            b[0] = (byte) contacts.size();
        }
        return out;
    }

    /** Adds the contacts of one packet to {@code into}; returns how many the watch holds in total. */
    public static int parseContacts(byte[] b, java.util.Map<Integer, String[]> into) {
        if (b == null || b.length < 1) {
            return 0;
        }
        int off = 1;
        while (off + 2 <= b.length) {
            int index = b[off++] & 0xFF;
            int n = b[off++] & 0xFF;
            if (off + n + 1 > b.length) {
                break;
            }
            String number = new String(b, off, n, StandardCharsets.UTF_8);
            off += n;
            int m = b[off++] & 0xFF;
            if (off + m > b.length) {
                break;
            }
            into.put(index, new String[]{new String(b, off, m, StandardCharsets.UTF_8), number});
            off += m;
        }
        return b[0] & 0xFF;
    }

    /** UTF-8, cut at a character boundary so that at most {@code max} bytes remain. */
    public static byte[] utf8(String s, int max) {
        byte[] b = s == null ? new byte[0] : s.getBytes(StandardCharsets.UTF_8);
        if (b.length <= max) {
            return b;
        }
        int end = max;
        while (end > 0 && (b[end] & 0xC0) == 0x80) {
            end--;
        }
        return Arrays.copyOf(b, end);
    }

    public static int be16(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    public static void putBe16(byte[] b, int off, int v) {
        b[off] = (byte) (v >> 8);
        b[off + 1] = (byte) v;
    }

    private static void putBe32(byte[] b, int off, int v) {
        putBe16(b, off, v >> 16);
        putBe16(b, off + 2, v);
    }

    /** {name, code} of the languages OnWear can set; 0 is the watch's default. */
    private static final String LANGUAGES = "en3 de4 ru5 es6 pt7 fr8 ja9 ar10 nl11 it12 bn13 hr14 cs15 da16 el17 he18 hi19 "
            + "hu20 id21 ko22 ms23 fa24 pl25 ro26 sr27 sv28 th29 tr30 ur31 vi32 ca33 lv34 lt35 nb36 sk37 sl38 bg39 uk40 "
            + "tl41 fi42 af43 rm44 my45 km46 am47 be48 et49 sw50 zu51 az52 hy53 ka54 lo55 mn56 ne57 kk58 gl59 is60 kn61 "
            + "ky62 ml63 mr64 ta65 mk66 te67 uz68 eu69 si70 sq71";

    /** Language tags in {@link #languageCode} order. */
    public static List<String> languages() {
        List<String> out = new ArrayList<>();
        for (String s : LANGUAGES.split(" ")) {
            out.add(s.substring(0, 2));
        }
        out.add("zh-CN");
        out.add("zh-TW");
        return out;
    }

    public static int languageCode(java.util.Locale locale) {
        String lang = new java.util.Locale(locale.getLanguage()).toLanguageTag();
        if (lang.equals("zh")) {
            return locale.getCountry().equals("CN") ? 1 : 2;
        }
        if (lang.equals("fil")) {
            lang = "tl";
        }
        for (String s : LANGUAGES.split(" ")) {
            if (s.startsWith(lang) && Character.isDigit(s.charAt(lang.length()))) {
                return Integer.parseInt(s.substring(lang.length()));
            }
        }
        return 0;
    }
}
