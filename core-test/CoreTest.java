import com.onwear.mini.ble.Alarm;
import com.onwear.mini.ble.Protocol;
import com.onwear.mini.ble.WatchCommands;
import com.onwear.mini.ble.WatchInfo;
import com.onwear.mini.dial.DialImage;
import com.onwear.mini.dial.FaceBuilder;
import com.onwear.mini.dial.FaceFile;
import com.onwear.mini.health.HealthParser;
import com.onwear.mini.health.Sample;
import com.onwear.mini.health.Workout;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

public class CoreTest {
    static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        // Standard CRC-16/ARC check value.
        check(Protocol.crc16("123456789".getBytes()) == 0xBB3D, "CRC check value");
        // First entry of the decompiled SDK table for index 1 is 49345 (0xC0C1).
        // (CRC table is private, but the check value above pins the algorithm.)

        byte[] payload = Protocol.commandPacket(2, 1, new byte[]{1, 2, 3, 4});
        byte[] frame = Protocol.dataFrame(7, payload);
        Protocol.Header h = Protocol.header(frame);
        check(h != null && !h.ack && h.length == payload.length && h.seq == 7, "header");
        check(h.crc == Protocol.crc16(payload), "frame crc");

        List<Protocol.Packet> packets = Protocol.packets(payload);
        check(packets.size() == 1, "one packet");
        Protocol.Packet p = packets.get(0);
        check(p.cmd == 2 && p.key == 1 && p.data.length == 4 && p.data[3] == 4, "packet round-trip");

        byte[] ack = Protocol.ackFrame(false, 7);
        Protocol.Header ah = Protocol.header(ack);
        check(ah.ack && !ah.error && ah.seq == 7, "ack frame");

        // The watch sends lengths big endian.
        check(Protocol.be32(new byte[]{0, 0, 1, 44}) == 300, "be32");

        // A frame split over two notifications: only the first chunk has a header.
        byte[] big = Protocol.commandPacket(5, 48, new byte[300]);
        big[100] = (byte) 0xAB; // payload bytes may look like a header
        byte[] bigFrame = Protocol.dataFrame(9, big);
        byte[] first = Arrays.copyOfRange(bigFrame, 0, 100);
        byte[] rest = Arrays.copyOfRange(bigFrame, 100, bigFrame.length);
        Protocol.Reassembler rx = new Protocol.Reassembler();
        check(rx.feed(first) == null && rx.busy(), "first chunk waits");
        check(Protocol.isAck(ack) && !Protocol.isAck(rest), "ack detection mid-frame");
        check(Arrays.equals(rx.feed(rest), big) && !rx.busy() && rx.seq() == 9, "reassembled");
        check(Arrays.equals(rx.feed(frame), payload), "single-chunk frame still works");

        // Damaged frames are reported and do not poison the next one.
        byte[] bad = frame.clone();
        bad[bad.length - 1] ^= 1;
        check(fails(rx, bad) && !rx.busy(), "crc mismatch");
        rx.feed(first);
        check(fails(rx, bigFrame) && !rx.busy(), "overflow");
        check(Arrays.equals(rx.feed(frame), payload), "recovers after errors");

        // Dial BIN: 512-byte MP header, then the 12-byte DFU header, then the image.
        byte[] head = new byte[DialImage.OFFSET + DialImage.HEADER_SIZE];
        byte[] mp = {1, 0, 2, 9, 9, 2, 0, 4, 1, 1, 1, 1, 3, 0, 1, 'x', 4, 0, 4, (byte) 0x88, 0x13, 0, 0};
        System.arraycopy(mp, 0, head, 0, mp.length);
        head[512] = 5;
        head[514] = 0x22; // id position on older chips
        head[515] = 0x22;
        head[516] = 0x34; // id position on the watch's chip family
        head[517] = 0x12;
        DialImage image = DialImage.parse(head, 512 + 5000, 5);
        check(image.imageId == 0x1234 && image.size == 5000 && image.header[0] == 5, "dial header, chip 5");
        check(DialImage.parse(head, 512 + 5000, 6).imageId == 0x2222, "dial header, chip 6");
        check(dialFails(head, 512 + 4999, 5), "truncated dial");
        check(dialFails(head, 512 + 5000, 3), "unsupported chip");
        check(dialFails(new byte[head.length], 100000, 5), "not a dial file");

        watchInfo();
        commands();
        health();
        for (String file : args) {
            face(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(file)), file);
        }
        System.out.println("CoreTest OK: frames, dial header, watch info, commands, health");
    }

    /** Real face files, given as arguments. */
    static void face(byte[] b, String name) throws Exception {
        FaceFile f = FaceFile.parse(b);
        DialImage i = DialImage.parse(Arrays.copyOf(b, 524), b.length, b[512] & 0xFF);
        check(i.size == b.length - 512, "the whole file after the first header is sent");
        check(f.background.width == 240 && f.background.height == 280, "background size");
        System.out.println(name + ": preview " + f.preview.width + "x" + f.preview.height
                + ", movable clock: " + f.movableClock);
        FaceFile.Picture[] all = new FaceFile.Picture[FaceBuilder.IMAGES];
        for (int k = 0; k < all.length; k++) {
            all[k] = FaceFile.picture(b, k);
        }
        Map<Integer, int[]> moved = new HashMap<>();
        moved.put(76, new int[]{33, 44});
        byte[] again = FaceBuilder.build(Arrays.copyOf(b, FaceBuilder.HEADER), all, moved, Map.of(210, 1));
        FaceFile.parse(again);
        check(again.length <= b.length && again[1536 + 76] == 33 && again[1536 + 78] == 44 && again[1536 + 210] == 1, "rebuilt face");
        for (int k = 0; k < all.length; k++) {
            check(Arrays.equals(all[k].pixels, FaceFile.picture(again, k).pixels), "rebuilt picture " + k);
        }
        all[109] = new FaceFile.Picture(3, 1, new int[]{0xFF000000, 0, 0xFFFFFFFF}); // black, gap, white
        int[] digit = FaceFile.picture(FaceBuilder.build(Arrays.copyOf(b, FaceBuilder.HEADER), all, moved, Map.of()), 109).pixels;
        check(digit[0] >>> 24 == 255 && digit[1] == 0 && digit[2] == 0xFFFFFFFF, "black digits stay visible, gaps stay open");
        byte[] bad = b.clone();
        bad[b.length / 2] ^= 1;
        check(faceFails(bad) && faceFails(Arrays.copyOf(b, b.length - 100)), "damaged face");
        bad = b.clone();
        bad[b.length - 1] = 0;
        int crc = crc16OfFace(bad);
        bad[518] = (byte) crc;
        bad[519] = (byte) (crc >> 8);
        check(faceFails(bad), "a face without its end marker");
        bad = b.clone();
        System.arraycopy("TBUI".getBytes(), 0, bad, 1536, 4);
        check(faceFails(bad) && faceFails(new byte[5000]), "other files");
    }

    static int crc16OfFace(byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] data = Arrays.copyOfRange(b, 512, b.length);
        Arrays.fill(data, 372, 404, (byte) 0xFF);
        out.write(data, 12, 740);
        out.write(data, 1008, data.length - 1008);
        return com.onwear.mini.ble.Protocol.crc16(out.toByteArray());
    }

    static boolean faceFails(byte[] b) {
        try {
            FaceFile.parse(b);
            return false;
        } catch (IOException expected) {
            return true;
        }
    }

    static void watchInfo() {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] version = new byte[38];
        version[4] = 0x06;
        version[5] = 0x26; // model 626
        version[9] = 0x13; // heart rate, oxygen, weather
        version[27] = 0x12; // firmware 12 -> "1.2"
        version[37] = 0x08; // steps with distance and energy
        version[36] = 0x11; // do not disturb, new sleep format
        b.write(17);
        b.write(38);
        b.write(version, 0, 38);
        b.write(new byte[]{39, 7, 3, 2, 28, 4, (byte) 176, 0, 60}, 0, 9); // sitting: 09:00-20:00, 60 min, lunch pause
        b.write(new byte[]{78, 6, 0, 1, 5, 40, 1, (byte) 164}, 0, 8); // do not disturb 22:00-07:00
        WatchInfo i = WatchInfo.parse(b.toByteArray());
        check(i.heartRate() && i.oxygen() && !i.bloodPressure() && i.weather() && !i.sport(), "capabilities");
        check(i.stepExtra() && i.dnd() && i.newSleep() && !i.contacts() && !i.handWash(), "extended capabilities");
        check(i.model().equals("626") && i.firmware().equals("1.2"), "version " + i.model() + " " + i.firmware());
        byte[] s = i.block(WatchInfo.SEDENTARY, 9);
        check(s[0] == 3 && WatchCommands.be16(s, 1) == 540 && WatchCommands.be16(s, 5) == 60 && s[8] == 0, "block is padded");
        check(WatchCommands.be16(i.block(WatchInfo.DND, 6), 2) == 22 * 60, "dnd start");
        check(WatchInfo.parse(new byte[50]) == null && WatchInfo.parse(null) == null, "not a configuration");
    }

    static void commands() {
        // Alarms survive the trip to the watch and back.
        Alarm a = new Alarm();
        a.id = 3;
        a.hour = 23;
        a.minute = 59;
        a.repeat = 0x1F;
        a.enabled = true;
        a.label = "Wake up";
        Alarm once = new Alarm();
        once.hour = 0;
        once.minute = 1;
        once.enabled = true;
        Calendar now = Calendar.getInstance();
        a.schedule(now);
        once.schedule(now); // has passed today, so it must move to tomorrow and stay on
        List<Alarm> back = Alarm.parse(Alarm.format(Arrays.asList(a, once)));
        check(back.size() == 2 && back.get(0).id == 3 && back.get(0).hour == 23 && back.get(0).minute == 59
                && back.get(0).repeat == 0x1F && back.get(0).enabled && back.get(0).label.equals("Wake up"), "alarm round-trip");
        check(back.get(1).enabled && back.get(1).minute == 1, "one-time alarm moves to tomorrow");

        // 175.5 cm = 351 half cm, 70 kg = 140 half kg
        byte[] u = WatchCommands.userPayload(true, 30, 175.5f, 70);
        int bits = ((u[1] & 0xFF) << 16) | ((u[2] & 0xFF) << 8) | (u[3] & 0xFF);
        check((u[0] & 0xFF) == (0x80 | 30) && bits >> 15 == 351 && ((bits >> 5) & 0x3FF) == 140, "profile");
        byte[] g = WatchCommands.goalsPayload(8000, 5, 300);
        check(Protocol.be32(g) == 8000 && Protocol.be32(Arrays.copyOfRange(g, 4, 8)) == 500000
                && Protocol.be32(Arrays.copyOfRange(g, 8, 12)) == 300000, "goals");

        WatchCommands.Forecast f = new WatchCommands.Forecast(-3, 5, 9);
        byte[] w = WatchCommands.weatherPayload("Köln", 0, -1, f, Arrays.asList(f, f), true);
        check(w.length == 5 + 5 + 4 + 1 + 6 && w[0] == -1 && w[1] == -3 && w[2] == 5 && w[3] == 9 && w[4] == 5
                && w[14] == 2 && w[20] == 9, "weather with forecast");
        check(WatchCommands.weatherPayload("Köln", 0, 1, f, Arrays.asList(f), false).length == 35, "short weather");
        check(WatchCommands.utf8("aaaä", 4).length == 3, "text is cut between characters");

        List<String[]> people = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            people.add(new String[]{"A person with a long name " + i, "+49 170 12345678" + i});
        }
        List<byte[]> packets = WatchCommands.contactsPayloads(people);
        TreeMap<Integer, String[]> read = new TreeMap<>();
        int total = 0;
        for (byte[] p : packets) {
            check(p.length <= 277, "contact packet size");
            total = WatchCommands.parseContacts(p, read);
        }
        check(packets.size() > 1 && total == 10 && read.size() == 10 && read.get(9)[0].endsWith("9")
                && read.get(9)[1].equals(people.get(9)[1]), "contacts round-trip");
        check(WatchCommands.contactsPayloads(new ArrayList<>()).get(0).length == 1, "no contacts");

        check(WatchCommands.languageCode(Locale.ENGLISH) == 3 && WatchCommands.languageCode(new Locale("hi")) == 19
                && WatchCommands.languageCode(new Locale("id")) == 21 && WatchCommands.languageCode(new Locale("he")) == 18
                && WatchCommands.languageCode(Locale.SIMPLIFIED_CHINESE) == 1
                && WatchCommands.languageCode(new Locale("xx")) == 0, "languages");
        for (String tag : WatchCommands.languages()) {
            check(WatchCommands.languageCode(Locale.forLanguageTag(tag)) > 0, "language " + tag);
        }
    }

    /** Block header: 2 items, 2026-12-19 at the given time, 5 minute interval. */
    static byte[] block(int items, int hour, int minute, byte... data) {
        int m = hour * 60 + minute;
        byte[] b = new byte[8 + data.length];
        b[1] = (byte) items;
        System.arraycopy(minutes(19, m), 0, b, 2, 4);
        b[7] = 5;
        System.arraycopy(data, 0, b, 8, data.length);
        return b;
    }

    static byte[] minutes(int day, int m) {
        return new byte[]{(26 << 1) | (12 >> 3), (byte) ((12 << 5) | day), (byte) (m >> 8), (byte) m};
    }

    static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p, 0, p.length);
        }
        return out.toByteArray();
    }

    static void health() throws Exception {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(2026, Calendar.DECEMBER, 20, 18, 0);
        long now = c.getTimeInMillis();
        c.set(2026, Calendar.DECEMBER, 19, 10, 0);
        long ten = c.getTimeInMillis();

        List<Sample> s = HealthParser.samples(Sample.STEPS, join(block(2, 10, 0, (byte) 1, (byte) 44, (byte) 0, (byte) 5),
                block(1, 12, 0, (byte) 0, (byte) 7)), false, false, now);
        check(s.size() == 3 && s.get(0).time == ten && s.get(0).v1 == 300 && s.get(1).time == ten + 300000
                && s.get(2).v1 == 7, "steps");
        s = HealthParser.samples(Sample.STEPS, block(1, 10, 0, (byte) 1, (byte) 44, (byte) 78, (byte) 32, (byte) 46, (byte) 224),
                true, false, now);
        check(s.size() == 1 && s.get(0).v1 == 300 && s.get(0).v2 == 200 && s.get(0).v3 == 12, "steps with distance and energy");
        s = HealthParser.samples(Sample.BLOOD_PRESSURE, block(1, 10, 0, (byte) 120, (byte) 80), false, false, now);
        check(s.get(0).v1 == 120 && s.get(0).v2 == 80, "blood pressure");
        check(HealthParser.samples(Sample.HEART_RATE, block(1, 10, 0, (byte) 70), false, false, ten).isEmpty(), "no future values");

        // Old sleep format: one status per 5 minutes.
        s = HealthParser.samples(Sample.SLEEP, block(3, 23, 0, (byte) 2, (byte) 1, (byte) 3), false, false, now);
        check(s.size() == 3 && s.get(1).v1 == Sample.DEEP && s.get(1).v2 == 5, "old sleep format");
        // New format: asleep 23:00, light until 23:30, deep until 01:00.
        byte[] night = block(3, 23, 0, join(minutes(19, 23 * 60), new byte[]{2}, minutes(19, 23 * 60 + 30), new byte[]{2},
                minutes(20, 60), new byte[]{1}));
        s = HealthParser.samples(Sample.SLEEP, night, false, true, now);
        check(s.size() == 2 && s.get(0).v1 == Sample.LIGHT && s.get(0).v2 == 30 && s.get(1).v1 == Sample.DEEP
                && s.get(1).v2 == 90, "new sleep format");
        check(HealthParser.night(s.get(0).time) == HealthParser.night(s.get(1).time), "one night across midnight");

        byte[] measured = join(WatchCommands.timePayload(ten), new byte[]{66});
        s = HealthParser.measurements(Sample.HEART_RATE, block(1, 10, 0, measured), 5, now);
        check(s.size() == 1 && s.get(0).time == ten && s.get(0).v1 == 66, "measured by hand");

        // Outdoor run, two parts, durations counted from the start.
        byte[] part1 = {0, 5, 0, 60, 0, 100, 0, (byte) 200, 39, 16, 0, 0, (byte) 120};
        byte[] part2 = {0, 5, 0, 120, 0, 110, 1, 44, 39, 16, 0, 0, (byte) 140};
        List<Workout> w = HealthParser.workouts(block(2, 10, 0, join(part1, part2)), true, now);
        check(w.size() == 1 && w.get(0).name().equals("Outdoor run") && w.get(0).seconds == 120 && w.get(0).steps == 210
                && Math.abs(w.get(0).km - 0.5f) < 0.001f && Math.round(w.get(0).kcal) == 20 && w.get(0).averageBpm() == 130, "workout");
        part2[3] = 60; // equal durations cannot be running totals
        check(HealthParser.workouts(block(2, 10, 0, join(part1, part2)), true, now).get(0).seconds == 120, "separate durations");

        check(Arrays.equals(HealthParser.totals(new byte[]{0, 0, 31, 64, 0, 7, (byte) 161, 32, 0, 4, (byte) 147, (byte) 224}),
                new int[]{8000, 5000, 300}), "totals");
    }

    static boolean dialFails(byte[] head, long fileLength, int icType) {
        try {
            DialImage.parse(head, fileLength, icType);
            return false;
        } catch (IOException expected) {
            return true;
        }
    }

    static boolean fails(Protocol.Reassembler rx, byte[] chunk) {
        try {
            rx.feed(chunk);
            return false;
        } catch (IOException expected) {
            return true;
        }
    }
}
