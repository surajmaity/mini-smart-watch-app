package com.onwear.mini.ble;

import android.content.Context;

import com.onwear.mini.data.Prefs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** What the app can ask of the watch. Every method blocks; call them off the main thread. */
public final class Watch {

    private Watch() {
    }

    /** A reminder or monitor that runs between two times of day. */
    public static final class Period {
        public boolean enabled;
        /** Minutes after midnight. */
        public int start;
        public int end;
        /** Minutes, 0 if it has none. */
        public int interval;
        /** Sitting reminder only: quiet from 12:00 to 14:00. */
        public boolean lunchBreak;
    }

    private static WatchInfo info(WatchClient c) throws IOException {
        WatchInfo info = c.getInfo();
        if (info == null) {
            throw new IOException("Watch is not connected");
        }
        return info;
    }

    private static void set(WatchClient c, int key, int block, byte[] full, int sendLength) throws IOException {
        c.send(WatchCommands.CMD_SYSTEM, key, java.util.Arrays.copyOf(full, sendLength));
        WatchInfo info = c.getInfo();
        if (info != null) {
            info.setBlock(block, full);
        }
    }

    // Two layouts: {flags, start, end, interval} and {flag, interval, start, end}; all BE16 minutes.

    public static Period period(WatchInfo info, int block) {
        boolean intervalFirst = block == WatchInfo.DRINK || block == WatchInfo.HAND_WASH;
        byte[] b = info.block(block, 9);
        Period p = new Period();
        p.enabled = (b[0] & 1) != 0;
        if (block == WatchInfo.DND) {
            p.enabled = b[0] == 1 || b[1] == 1;
            p.start = WatchCommands.be16(b, 2);
            p.end = b[0] == 1 ? p.start : WatchCommands.be16(b, 4);
            return p;
        }
        p.start = WatchCommands.be16(b, intervalFirst ? 3 : 1);
        p.end = WatchCommands.be16(b, intervalFirst ? 5 : 3);
        if (block != WatchInfo.WRIST_LIGHT) {
            p.interval = WatchCommands.be16(b, intervalFirst ? 1 : 5);
        }
        p.lunchBreak = block == WatchInfo.SEDENTARY && (b[0] & 2) != 0;
        return p;
    }

    public static void setPeriod(WatchClient c, int block, Period p) throws IOException {
        WatchInfo info = info(c);
        byte[] b;
        switch (block) {
            case WatchInfo.DND:
                b = info.block(block, 6);
                // The same start and end means all day.
                b[0] = (byte) (p.enabled && p.start == p.end ? 1 : 0);
                b[1] = (byte) (p.enabled && p.start != p.end ? 1 : 0);
                WatchCommands.putBe16(b, 2, p.start);
                WatchCommands.putBe16(b, 4, p.end);
                set(c, WatchCommands.KEY_DND, block, b, 6);
                break;
            case WatchInfo.WRIST_LIGHT:
                b = info.block(block, 9);
                b[0] = (byte) (p.enabled ? 1 : 0);
                WatchCommands.putBe16(b, 1, p.start);
                WatchCommands.putBe16(b, 3, p.end);
                set(c, WatchCommands.KEY_WRIST_LIGHT, block, b, 9);
                break;
            case WatchInfo.SEDENTARY:
            case WatchInfo.HEALTH_MONITOR:
                boolean sitting = block == WatchInfo.SEDENTARY;
                b = info.block(block, 7);
                b[0] = (byte) ((p.enabled ? 1 : 0) | (sitting && p.lunchBreak ? 2 : 0));
                WatchCommands.putBe16(b, 1, p.start);
                WatchCommands.putBe16(b, 3, p.end);
                WatchCommands.putBe16(b, 5, p.interval);
                boolean withInterval = sitting ? info.sedentaryInterval() : info.healthInterval();
                set(c, sitting ? WatchCommands.KEY_SEDENTARY : WatchCommands.KEY_HEALTH_MONITOR, block, b,
                        withInterval ? 7 : 5);
                break;
            default:
                boolean drink = block == WatchInfo.DRINK;
                int length = drink ? 9 : 7;
                b = info.block(block, length);
                b[0] = (byte) (p.enabled ? 1 : 0);
                WatchCommands.putBe16(b, 1, p.interval);
                WatchCommands.putBe16(b, 3, p.start);
                WatchCommands.putBe16(b, 5, p.end);
                set(c, drink ? WatchCommands.KEY_DRINK : WatchCommands.KEY_HAND_WASH, block, b, length);
                break;
        }
    }

    /**
     * The user wants raise to wake always on. Writes only if the watch says otherwise. The watch takes times
     * from 0 to 1439 and needs start before end, so all day is 00:00 to 23:59.
     */
    public static void keepRaiseToWakeOn(WatchClient c) throws IOException {
        Period p = period(info(c), WatchInfo.WRIST_LIGHT);
        if (!p.enabled || p.start != 0 || p.end != 24 * 60 - 1) {
            p.enabled = true;
            p.start = 0;
            p.end = 24 * 60 - 1;
            setPeriod(c, WatchInfo.WRIST_LIGHT, p);
        }
    }

    /** Alert during exercise above {@code bpm}; the resting alert keeps its value. */
    public static void setHeartRateAlert(WatchClient c, boolean on, int bpm) throws IOException {
        byte[] b = info(c).block(WatchInfo.HEART_RATE_ALERT, 4);
        b[2] = (byte) (on ? 1 : 0);
        b[3] = (byte) bpm;
        set(c, WatchCommands.KEY_HEART_RATE_ALERT, WatchInfo.HEART_RATE_ALERT, b, 4);
    }

    public static boolean function(WatchInfo info, int bit) {
        return (info.block(WatchInfo.FUNCTION, 2)[1] & (1 << bit)) != 0;
    }

    public static void setFunction(WatchClient c, int bit, boolean on) throws IOException {
        byte[] b = info(c).block(WatchInfo.FUNCTION, 2);
        b[1] = (byte) (on ? b[1] | (1 << bit) : b[1] & ~(1 << bit));
        set(c, WatchCommands.KEY_FUNCTION, WatchInfo.FUNCTION, b, 2);
    }

    /** {percent, 1 if charging} */
    public static int[] battery(WatchClient c) throws IOException {
        byte[] r = c.request(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_BATTERY, null,
                WatchCommands.CMD_SYSTEM, WatchCommands.KEY_BATTERY_RESP, 10000);
        if (r.length < 3) {
            throw new IOException("Unexpected battery reply");
        }
        return new int[]{r[2] & 0xFF, r[0] == 1 ? 1 : 0};
    }

    public static List<Alarm> alarms(WatchClient c) throws IOException {
        return Alarm.parse(c.request(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_ALARMS_GET, null,
                WatchCommands.CMD_SYSTEM, WatchCommands.KEY_ALARMS_RESP, 10000));
    }

    public static void setAlarms(WatchClient c, List<Alarm> alarms) throws IOException {
        command(c, WatchCommands.KEY_ALARMS_SET, Alarm.format(alarms));
    }

    /** {name, number} pairs. */
    public static List<String[]> contacts(WatchClient c) throws IOException {
        Map<Integer, String[]> found = new TreeMap<>();
        CountDownLatch done = new CountDownLatch(1);
        WatchClient.Listener l = new WatchClient.Listener() {
            @Override
            public void onState(WatchClient.State state, String detail) {
            }

            @Override
            public void onPacket(int cmd, int key, byte[] data) {
                if (cmd == WatchCommands.CMD_SYSTEM && key == WatchCommands.KEY_CONTACTS_RESP
                        && found.size() >= WatchCommands.parseContacts(data, found)) {
                    done.countDown();
                }
            }
        };
        c.addListener(l);
        try {
            command(c, WatchCommands.KEY_CONTACTS_GET, null);
            if (!done.await(10, TimeUnit.SECONDS)) {
                throw new IOException("No answer from the watch");
            }
            return new ArrayList<>(found.values());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } finally {
            c.removeListener(l);
        }
    }

    public static void setContacts(WatchClient c, List<String[]> contacts) throws IOException {
        for (byte[] payload : WatchCommands.contactsPayloads(contacts)) {
            command(c, WatchCommands.KEY_CONTACTS_SET, payload);
        }
    }

    public static void setLanguage(WatchClient c, int code) throws IOException {
        command(c, WatchCommands.KEY_LANGUAGE, new byte[]{(byte) code, 0, 0, 0});
    }

    public static void sendProfile(Context ctx, WatchClient c) throws IOException {
        command(c, WatchCommands.KEY_USER, WatchCommands.userPayload(Prefs.male(ctx), Prefs.age(ctx),
                Prefs.height(ctx), Prefs.weight(ctx)));
    }

    public static void sendGoals(Context ctx, WatchClient c) throws IOException {
        command(c, WatchCommands.KEY_GOALS, WatchCommands.goalsPayload(Prefs.stepGoal(ctx), Prefs.kmGoal(ctx),
                Prefs.kcalGoal(ctx)));
    }

    public static void find(WatchClient c) throws IOException {
        command(c, WatchCommands.KEY_FIND_WATCH, null);
    }

    public static void restart(WatchClient c) throws IOException {
        command(c, WatchCommands.KEY_RESTART, null);
    }

    public static void turnOff(WatchClient c) throws IOException {
        command(c, WatchCommands.KEY_TURN_OFF, null);
    }

    /** Erases the watch. */
    public static void reset(WatchClient c) throws IOException {
        command(c, WatchCommands.KEY_RESET, null);
    }

    public static void unbind(WatchClient c) throws IOException {
        byte[] r = c.request(WatchCommands.CMD_AUTH, WatchCommands.KEY_UNBIND, null,
                WatchCommands.CMD_AUTH, WatchCommands.KEY_UNBIND_RESP, 10000);
        if (r.length > 0 && r[0] != 0) {
            throw new IOException("The watch refused, code " + r[0]);
        }
    }

    /** Opens or closes the remote shutter on the watch. */
    public static void camera(WatchClient c, boolean open) throws IOException {
        c.send(WatchCommands.CMD_MEDIA, WatchCommands.KEY_CAMERA, new byte[]{(byte) (open ? 0 : 1)});
    }

    private static void command(WatchClient c, int key, byte[] data) throws IOException {
        c.send(WatchCommands.CMD_SYSTEM, key, data);
    }
}
