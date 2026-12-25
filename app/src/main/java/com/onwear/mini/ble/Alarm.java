package com.onwear.mini.ble;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** One watch alarm, in the wire format of com.htsmart.wristband2.a.e.a (02/02, 02/04). */
public final class Alarm {

    public static final int MAX = 5;

    /** 0 to 4. */
    public int id;
    public int hour;
    public int minute;
    /** Bit 0 = Monday ... bit 6 = Sunday; 0 = once. */
    public int repeat;
    public boolean enabled;
    public String label = "";
    private int year;
    private int month; // 1-12
    private int day;

    public static List<Alarm> parse(byte[] b) {
        List<Alarm> out = new ArrayList<>();
        int off = 0;
        while (b != null && off < b.length) {
            int len = b[off] & 0xFF;
            int p = off + 1;
            if (len < 5 || p + len > b.length) {
                break;
            }
            Alarm a = new Alarm();
            a.year = ((b[p] >> 2) & 63) + 2000;
            a.month = ((b[p] << 2) & 15) | ((b[p + 1] >> 6) & 3);
            a.day = (b[p + 1] >> 1) & 31;
            a.hour = ((b[p + 1] << 4) & 16) | ((b[p + 2] >> 4) & 15);
            a.minute = ((b[p + 2] << 2) & 63) | ((b[p + 3] >> 6) & 3);
            a.id = (b[p + 3] >> 3) & 7;
            a.enabled = (b[p + 4] & 0x80) != 0;
            a.repeat = b[p + 4] & 0x7F;
            a.label = new String(b, p + 5, len - 5, StandardCharsets.UTF_8);
            if (a.enabled && a.repeat == 0 && a.date().getTimeInMillis() < System.currentTimeMillis()) {
                a.enabled = false; // a one-time alarm that already rang
            }
            out.add(a);
            off = p + len;
        }
        return out;
    }

    private Calendar date() {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(year, month - 1, day, hour, minute);
        return c;
    }

    /** Sets the date to the next time this alarm rings. */
    public void schedule(Calendar now) {
        Calendar c = (Calendar) now.clone();
        if (repeat == 0 && enabled && hour * 60 + minute <= c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)) {
            c.add(Calendar.DAY_OF_MONTH, 1);
        }
        year = c.get(Calendar.YEAR);
        month = c.get(Calendar.MONTH) + 1;
        day = c.get(Calendar.DAY_OF_MONTH);
    }

    public static byte[] format(List<Alarm> alarms) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (Alarm a : alarms) {
            byte[] label = WatchCommands.utf8(a.label, 32);
            int y = a.year - 2000;
            out.write(label.length + 5);
            out.write((y << 2) | (a.month >> 2));
            out.write((a.month << 6) | (a.day << 1) | (a.hour >> 4));
            out.write((a.hour << 4) | (a.minute >> 2));
            out.write((a.minute << 6) | (a.id << 3));
            out.write(a.repeat | (a.enabled ? 0x80 : 0));
            out.write(label, 0, label.length);
        }
        return out.toByteArray();
    }
}
