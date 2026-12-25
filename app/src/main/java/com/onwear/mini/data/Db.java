package com.onwear.mini.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.onwear.mini.health.Sample;
import com.onwear.mini.health.Workout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Everything synced from the watch. Re-synced values replace themselves, so syncing twice is harmless. */
public final class Db extends SQLiteOpenHelper {

    private static Db instance;

    public static synchronized Db get(Context context) {
        if (instance == null) {
            instance = new Db(context.getApplicationContext());
        }
        return instance;
    }

    private Db(Context context) {
        super(context, "health.db", null, 1);
        setWriteAheadLoggingEnabled(true); // the screen can read while a sync writes
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.execSQL("PRAGMA synchronous=FULL"); // save() promises that nothing is lost
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE sample(type INTEGER, time INTEGER, v1 REAL, v2 REAL, v3 REAL,"
                + " PRIMARY KEY(type, time)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE total(day INTEGER PRIMARY KEY, steps INTEGER, metres INTEGER, kcal INTEGER)");
        db.execSQL("CREATE TABLE workout(start INTEGER PRIMARY KEY, sport INTEGER, seconds INTEGER, km REAL,"
                + " kcal REAL, steps INTEGER, strava INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE part(workout INTEGER, i INTEGER, seconds INTEGER, steps INTEGER, km REAL,"
                + " kcal REAL, bpm INTEGER, PRIMARY KEY(workout, i)) WITHOUT ROWID");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    /** Returns once the values are safely stored; the watch may delete its copy afterwards. */
    public void save(List<Sample> samples, List<Workout> workouts) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Sample s : samples) {
                db.execSQL("REPLACE INTO sample VALUES(?,?,?,?,?)", new Object[]{s.type, s.time, s.v1, s.v2, s.v3});
            }
            for (Workout w : workouts) {
                // Keeps the Strava mark if this workout was synced before.
                db.execSQL("REPLACE INTO workout VALUES(?,?,?,?,?,?,"
                                + " COALESCE((SELECT strava FROM workout WHERE start=?), 0))",
                        new Object[]{w.start, w.sport, w.seconds, w.km, w.kcal, w.steps, w.start});
                for (int i = 0; i < w.parts.size(); i++) {
                    Workout.Part p = w.parts.get(i);
                    db.execSQL("REPLACE INTO part VALUES(?,?,?,?,?,?,?)",
                            new Object[]{w.start, i, p.seconds, p.steps, p.km, p.kcal, p.bpm});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void saveTotal(long day, int[] t) {
        getWritableDatabase().execSQL("REPLACE INTO total VALUES(?,?,?,?)", new Object[]{day, t[0], t[1], t[2]});
    }

    public List<Sample> samples(int type, long from, long to) {
        List<Sample> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT time, v1, v2, v3 FROM sample WHERE type=? AND time>=? AND time<? ORDER BY time",
                new String[]{"" + type, "" + from, "" + to})) {
            while (c.moveToNext()) {
                out.add(new Sample(type, c.getLong(0), c.getFloat(1), c.getFloat(2), c.getFloat(3)));
            }
        }
        return out;
    }

    public Sample latest(int type) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT time, v1, v2, v3 FROM sample WHERE type=? ORDER BY time DESC LIMIT 1",
                new String[]{"" + type})) {
            return c.moveToNext()
                    ? new Sample(type, c.getLong(0), c.getFloat(1), c.getFloat(2), c.getFloat(3)) : null;
        }
    }

    /**
     * Steps, metres and kcal of each day. A day's total from the watch wins over the sum of its
     * samples, because it also counts the last few minutes.
     *
     * @param days when they start, plus the end of the last one
     */
    public int[][] days(long[] days) {
        int n = days.length - 1;
        String[] range = {"" + days[0], "" + days[n]};
        float[][] sum = new float[n][3];
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT time, v1, v2, v3 FROM sample WHERE type=1 AND time>=? AND time<? ORDER BY time", range)) {
            for (int d = 0; c.moveToNext(); ) {
                while (c.getLong(0) >= days[d + 1]) {
                    d++;
                }
                for (int k = 0; k < 3; k++) {
                    sum[d][k] += c.getFloat(k + 1);
                }
            }
        }
        int[][] out = new int[n][3];
        for (int d = 0; d < n; d++) {
            for (int k = 0; k < 3; k++) {
                out[d][k] = Math.round(sum[d][k]);
            }
        }
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT day, steps, metres, kcal FROM total WHERE day>=? AND day<?", range)) {
            while (c.moveToNext()) {
                int d = Arrays.binarySearch(days, c.getLong(0));
                if (d >= 0 && c.getInt(1) >= out[d][0]) {
                    out[d] = new int[]{c.getInt(1), c.getInt(2), c.getInt(3)};
                }
            }
        }
        return out;
    }

    /** Newest first, without parts. */
    public List<Workout> workouts() {
        List<Workout> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT start, sport, seconds, km, kcal, steps, strava FROM workout ORDER BY start DESC", null)) {
            while (c.moveToNext()) {
                out.add(workout(c));
            }
        }
        return out;
    }

    public Workout workout(long start) {
        Workout w;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT start, sport, seconds, km, kcal, steps, strava FROM workout WHERE start=?",
                new String[]{"" + start})) {
            if (!c.moveToNext()) {
                return null;
            }
            w = workout(c);
        }
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT seconds, steps, km, kcal, bpm FROM part WHERE workout=? ORDER BY i",
                new String[]{"" + start})) {
            while (c.moveToNext()) {
                Workout.Part p = new Workout.Part();
                p.seconds = c.getInt(0);
                p.steps = c.getInt(1);
                p.km = c.getFloat(2);
                p.kcal = c.getFloat(3);
                p.bpm = c.getInt(4);
                w.parts.add(p);
            }
        }
        return w;
    }

    private static Workout workout(Cursor c) {
        Workout w = new Workout();
        w.start = c.getLong(0);
        w.sport = c.getInt(1);
        w.seconds = c.getInt(2);
        w.km = c.getFloat(3);
        w.kcal = c.getFloat(4);
        w.steps = c.getInt(5);
        w.onStrava = c.getInt(6) != 0;
        return w;
    }

    public void markOnStrava(long start) {
        ContentValues v = new ContentValues();
        v.put("strava", 1);
        getWritableDatabase().update("workout", v, "start=?", new String[]{"" + start});
    }

    public void clear() {
        SQLiteDatabase db = getWritableDatabase();
        for (String table : new String[]{"sample", "total", "workout", "part"}) {
            db.delete(table, null, null);
        }
    }
}
