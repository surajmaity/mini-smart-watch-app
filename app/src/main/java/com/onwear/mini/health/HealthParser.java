package com.onwear.mini.health;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;

/**
 * Port of com.htsmart.wristband2.packet.SyncDataParser. A stream is a list of blocks: an 8-byte
 * header (item count, start time, interval in minutes) followed by fixed-size items.
 */
public final class HealthParser {

    private HealthParser() {
    }

    private static final class Block {
        int count;
        long time;
        long interval;
    }

    /** Today's totals (05/21 -> 05/22): steps, metres, kcal. */
    public static int[] totals(byte[] b) {
        if (b == null || b.length < 12) {
            return null;
        }
        // Distance is in cm and energy in cal, the same units as the goals.
        return new int[]{be32(b, 0), be32(b, 4) / 100, be32(b, 8) / 1000};
    }

    /** Values the watch records by itself, at a fixed interval. */
    public static List<Sample> samples(int type, byte[] s, boolean stepExtra, boolean newSleep, long now)
            throws IOException {
        if (type == Sample.SLEEP) {
            return sleep(s, newSleep, now);
        }
        int size = type == Sample.STEPS ? (stepExtra ? 6 : 2) : type == Sample.BLOOD_PRESSURE ? 2 : 1;
        List<Sample> out = new ArrayList<>();
        int off = 0;
        while (s.length - off >= 8) {
            Block block = header(s, off);
            off += 8;
            for (int i = 0; i < block.count && off + size <= s.length; i++, off += size) {
                long time = block.time + i * block.interval;
                if (time >= now) {
                    continue;
                }
                if (type == Sample.STEPS) {
                    int steps = be16(s, off);
                    if (steps > 0 && steps < 3001) {
                        out.add(new Sample(type, time, steps, stepExtra ? be16(s, off + 2) / 100f : 0,
                                stepExtra ? be16(s, off + 4) / 1000f : 0));
                    }
                } else {
                    int v1 = s[off] & 0xFF;
                    int v2 = size == 2 ? s[off + 1] & 0xFF : 0;
                    if (v1 > 0 && (size == 1 || v2 > 0)) {
                        out.add(new Sample(type, time, v1, v2, 0));
                    }
                }
            }
        }
        return out;
    }

    /** Values the user measured by hand on the watch; each item has its own time. */
    public static List<Sample> measurements(int type, byte[] s, int size, long now) throws IOException {
        List<Sample> out = new ArrayList<>();
        int off = 0;
        while (s.length - off >= 8) {
            int count = be16(s, off);
            off += 8;
            for (int i = 0; i < count && off + size <= s.length; i++, off += size) {
                long time = secondsTime(s, off);
                int v1 = s[off + 4] & 0xFF;
                int v2 = type == Sample.BLOOD_PRESSURE ? s[off + 5] & 0xFF : 0;
                if (time < now && v1 > 0 && (type != Sample.BLOOD_PRESSURE || v2 > 0)) {
                    out.add(new Sample(type, time, v1, v2, 0));
                }
            }
        }
        return out;
    }

    /**
     * An item says how the time up to it was spent. Old format: one status byte per interval.
     * New format: time and status, whenever the status may have changed.
     */
    private static List<Sample> sleep(byte[] s, boolean newFormat, long now) throws IOException {
        List<Sample> out = new ArrayList<>();
        int off = 0;
        long previous = 0;
        while (s.length - off >= 8) {
            Block block = header(s, off);
            off += 8;
            int size = newFormat ? 5 : 1;
            for (int i = 0; i < block.count && off + size <= s.length; i++, off += size) {
                long time = newFormat ? minutesTime(s, off) : block.time + i * block.interval;
                int status = s[off + size - 1] & 0xFF;
                if (newFormat && status == 0) {
                    status = Sample.AWAKE;
                }
                if (time >= now || status < 1 || status > 3) {
                    continue;
                }
                long length = newFormat ? time - previous : block.interval;
                if (newFormat) {
                    // The first item of a night only marks when it began.
                    boolean sameNight = previous > 0 && night(previous) == night(time) && length > 0;
                    if (!sameNight) {
                        length = 0;
                    }
                    previous = time;
                }
                if (length > 0) {
                    out.add(new Sample(Sample.SLEEP, time, status, length / 60000f, 0));
                }
            }
        }
        return out;
    }

    /** Local midnight of the day a night belongs to: sleep after noon counts for the next day. */
    public static long night(long time) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(time);
        if (c.get(Calendar.HOUR_OF_DAY) > 12) {
            c.add(Calendar.DAY_OF_MONTH, 1);
        }
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static List<Workout> workouts(byte[] s, boolean heartRate, long now) throws IOException {
        int size = heartRate ? 13 : 12;
        List<Workout> out = new ArrayList<>();
        int off = 0;
        while (s.length - off >= 8) {
            Block block = header(s, off);
            off += 8;
            Workout w = new Workout();
            w.start = block.time;
            boolean rising = true;
            int sum = 0;
            int last = 0;
            for (int i = 0; i < block.count && off + size <= s.length; i++, off += size) {
                int sport = be16(s, off);
                if (w.sport == 0) {
                    w.sport = sport;
                }
                if (sport != w.sport) {
                    continue;
                }
                Workout.Part p = new Workout.Part();
                p.seconds = be16(s, off + 2);
                p.steps = be16(s, off + 4);
                p.km = be16(s, off + 6) / 1000f;
                p.kcal = be16(s, off + 8) / 1000f;
                p.bpm = heartRate ? s[off + 12] & 0xFF : 0;
                w.parts.add(p);
                w.steps += p.steps;
                w.km += p.km;
                w.kcal += p.kcal;
                rising &= w.parts.size() == 1 || p.seconds > last;
                sum += p.seconds;
                last = p.seconds;
            }
            // ponytail: the SDK uses the last item's duration as the total, so items seem to count from
            // the start; if they don't strictly rise they must be separate lengths. Verify on a real workout.
            w.seconds = rising ? last : sum;
            if (w.sport != 0 && w.start < now) {
                out.add(w);
            }
        }
        return out;
    }

    private static Block header(byte[] s, int off) throws IOException {
        Block b = new Block();
        b.count = be16(s, off);
        b.time = minutesTime(s, off + 2);
        b.interval = be16(s, off + 6) * 60000L;
        if (b.count > 0 && b.time < 0) {
            throw new IOException("bad block header at " + off);
        }
        return b;
    }

    /** SyncDataParser.parser4BytesTimeStamp: year 6 bits, month 4, day 5, minute of day 16. */
    private static long minutesTime(byte[] b, int off) {
        int minutes = be16(b, off + 2);
        return time(((b[off] & 0x7E) >> 1) + 2000, ((b[off] & 1) << 3) | ((b[off + 1] >> 5) & 7),
                b[off + 1] & 0x1F, minutes / 60, minutes % 60, 0);
    }

    /** SyncDataParser.parserTime4Bytes, the format of WatchCommands.timePayload. */
    private static long secondsTime(byte[] b, int off) {
        return time(((b[off] & 0xFC) >> 2) + 2000, ((b[off] & 3) << 2) | ((b[off + 1] & 0xC0) >> 6),
                (b[off + 1] & 0x3E) >> 1, ((b[off + 1] & 1) << 4) | ((b[off + 2] & 0xF0) >> 4),
                ((b[off + 2] & 0xF) << 2) | ((b[off + 3] & 0xC0) >> 6), b[off + 3] & 0x3F);
    }

    private static long time(int year, int month, int day, int hour, int minute, int second) {
        if (month < 1 || month > 12 || day < 1 || hour > 23) {
            return -1;
        }
        return new GregorianCalendar(year, month - 1, day, hour, minute, second).getTimeInMillis();
    }

    private static int be16(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static int be32(byte[] b, int off) {
        return (be16(b, off) << 16) | be16(b, off + 2);
    }
}
