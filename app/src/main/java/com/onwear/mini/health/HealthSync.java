package com.onwear.mini.health;

import android.content.Context;
import android.util.Log;

import com.onwear.mini.ble.Protocol;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.ble.WatchCommands;
import com.onwear.mini.ble.WatchInfo;
import com.onwear.mini.data.Db;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Port of OnWear's health history sync (com.htsmart.wristband2.a.e.c#syncData and
 * com.htsmart.wristband2.a.a.t).
 *
 * <p>Sequence: time sync, 5/5 (sync size) -> 5/6 (4-byte big-endian total), then per type
 * 5/1 {type} -> stream 5/7 (start), 5/48 (data chunks), 5/8 (end, 4-byte big-endian length),
 * then 5/32 {0} ack, and at the end 5/33 -> 5/34 for today's totals.
 */
public final class HealthSync {

    private static final String TAG = "HealthSync";
    private static final int CMD = 5;
    private static final int KEY_DATA_REQUEST = 1;
    private static final int KEY_SYNC_SIZE = 5;
    private static final int KEY_SYNC_SIZE_RESP = 6;
    private static final int KEY_DATA_END = 8;
    private static final int KEY_ACK = 32;
    private static final int KEY_TOTALS = 33;
    private static final int KEY_TOTALS_RESP = 34;
    private static final int KEY_DATA_CHUNK = 48;
    private static final int MEASURED = 0x80;
    private static final int RAW_FILES = 60;

    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private HealthSync() {
    }

    public static boolean isRunning() {
        return RUNNING.get();
    }

    /** Blocking. Returns what could not be synced, empty if all went well. */
    public static List<String> sync(Context context, WatchClient client) throws IOException {
        if (!RUNNING.compareAndSet(false, true)) {
            return Collections.emptyList();
        }
        try {
            return run(context, client);
        } finally {
            RUNNING.set(false);
        }
    }

    private static List<String> run(Context context, WatchClient client) throws IOException {
        WatchInfo info = client.getInfo();
        if (!client.isReady()) {
            throw new IOException("Watch is not connected");
        }
        if (info == null) {
            client.refreshInfo();
            info = client.getInfo();
        }
        try {
            client.send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_TIME,
                    WatchCommands.timePayload(System.currentTimeMillis()));
        } catch (IOException e) {
            Log.w(TAG, "time sync before health sync failed", e); // ignored by OnWear too
        }
        byte[] size = client.request(CMD, KEY_SYNC_SIZE, null, CMD, KEY_SYNC_SIZE_RESP, 10000);
        int total = size != null && size.length >= 4 ? Protocol.be32(size) : -1;
        Log.i(TAG, "watch reports " + total + " bytes");

        List<String> failed = new ArrayList<>();
        if (total != 0) {
            for (int type : types(info)) {
                try {
                    syncType(context, client, info, type);
                } catch (IOException e) {
                    Log.w(TAG, "type " + type + " failed", e);
                    if (!client.isReady()) {
                        throw new IOException("The watch disconnected during the sync");
                    }
                    failed.add(name(type));
                }
            }
        }
        int[] totals = HealthParser.totals(client.request(CMD, KEY_TOTALS, null, CMD, KEY_TOTALS_RESP, 10000));
        if (totals != null) {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.set(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH), 0, 0, 0);
            c.set(java.util.Calendar.MILLISECOND, 0);
            Db.get(context).saveTotal(c.getTimeInMillis(), totals);
        }
        return failed;
    }

    /** Same order as com.htsmart.wristband2.a.e.c, limited to the types OnWear shows. */
    private static List<Integer> types(WatchInfo info) {
        List<Integer> out = new ArrayList<>(Arrays.asList(Sample.STEPS, Sample.SLEEP));
        if (info.heartRate()) {
            add(out, Sample.HEART_RATE, info);
        }
        if (info.oxygen()) {
            add(out, Sample.OXYGEN, info);
        }
        if (info.bloodPressure()) {
            add(out, Sample.BLOOD_PRESSURE, info);
        }
        if (info.sport()) {
            out.add(Sample.WORKOUT);
        }
        if (info.stress()) {
            add(out, Sample.STRESS, info);
        }
        return out;
    }

    private static void add(List<Integer> out, int type, WatchInfo info) {
        out.add(type);
        if (info.measurements()) {
            out.add(type | MEASURED);
        }
    }

    private static void syncType(Context context, WatchClient client, WatchInfo info, int type) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int[] expected = {-1};
        CountDownLatch end = new CountDownLatch(1);
        WatchClient.Listener collector = new WatchClient.Listener() {
            @Override
            public void onState(WatchClient.State state, String detail) {
                if (state != WatchClient.State.READY) {
                    end.countDown();
                }
            }

            @Override
            public void onPacket(int cmd, int key, byte[] data) {
                if (cmd == CMD && key == KEY_DATA_CHUNK) {
                    buffer.write(data, 0, data.length);
                } else if (cmd == CMD && key == KEY_DATA_END) {
                    expected[0] = data.length >= 4 ? Protocol.be32(data) : 0;
                    end.countDown();
                }
            }
        };
        client.addListener(collector);
        try {
            client.send(CMD, KEY_DATA_REQUEST, new byte[]{(byte) type});
            if (!end.await(30, TimeUnit.SECONDS) || expected[0] < 0) {
                throw new IOException("no complete answer");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } finally {
            client.removeListener(collector);
        }

        byte[] stream = buffer.toByteArray();
        boolean ok = expected[0] == stream.length;
        if (ok && stream.length > 0) {
            // Raw copy and database first: once acknowledged, the watch may delete its copy.
            saveRaw(new File(context.getFilesDir(), "health"), type, stream);
            store(context, info, type, stream);
        }
        client.send(CMD, KEY_ACK, new byte[]{(byte) (ok ? 0 : 1)});
        if (!ok) {
            throw new IOException("watch announced " + expected[0] + " bytes, got " + stream.length);
        }
    }

    private static void store(Context context, WatchInfo info, int type, byte[] stream) {
        long now = System.currentTimeMillis();
        try {
            if (type == Sample.WORKOUT) {
                Db.get(context).save(Collections.emptyList(), HealthParser.workouts(stream, info.sportHeartRate(), now));
            } else if ((type & MEASURED) != 0) {
                int base = type & ~MEASURED;
                int size = base == Sample.BLOOD_PRESSURE ? (info.airPumpBloodPressure() ? 7 : 6) : 5;
                Db.get(context).save(HealthParser.measurements(base, stream, size, now), Collections.emptyList());
            } else {
                Db.get(context).save(HealthParser.samples(type, stream, info.stepExtra(), info.newSleep(), now),
                        Collections.emptyList());
            }
        } catch (IOException | IndexOutOfBoundsException e) {
            // The raw file is kept, so nothing is lost; asking the watch again would not help.
            Log.w(TAG, "could not read type " + type + ", raw data kept", e);
        }
    }

    private static void saveRaw(File dir, int type, byte[] stream) throws IOException {
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(
                new File(dir, System.currentTimeMillis() + "-type" + type + ".bin"))) {
            out.write(stream);
            out.getFD().sync();
        }
        File[] files = dir.listFiles();
        if (files != null && files.length > RAW_FILES) {
            Arrays.sort(files);
            for (int i = 0; i < files.length - RAW_FILES; i++) {
                files[i].delete();
            }
        }
    }

    private static String name(int type) {
        switch (type & ~MEASURED) {
            case Sample.STEPS: return "steps";
            case Sample.SLEEP: return "sleep";
            case Sample.HEART_RATE: return "heart rate";
            case Sample.OXYGEN: return "blood oxygen";
            case Sample.BLOOD_PRESSURE: return "blood pressure";
            case Sample.WORKOUT: return "workouts";
            default: return "stress";
        }
    }
}
