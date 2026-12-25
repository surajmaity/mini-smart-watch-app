package com.onwear.mini.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.onwear.mini.R;
import com.onwear.mini.ble.WatchInfo;
import com.onwear.mini.data.Db;
import com.onwear.mini.data.Prefs;
import com.onwear.mini.health.HealthParser;
import com.onwear.mini.health.Sample;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Today at a glance. Built once; new values change the texts and pictures that show them, the rest stays. */
final class HomeView extends LinearLayout {

    private static final int[] TYPES = {Sample.HEART_RATE, Sample.SLEEP, Sample.OXYGEN, Sample.BLOOD_PRESSURE, Sample.STRESS};
    private static final String[] NAMES = {"Heart rate", "Sleep", "Blood oxygen", "Blood pressure", "Stress"};
    private static final int[] ICONS = {R.drawable.ic_heart, R.drawable.ic_moon, R.drawable.ic_drop, R.drawable.ic_heart,
            R.drawable.ic_heart};

    /** What the database knows about today and the last week. */
    static final class Data {
        private int[][] days;
        private final Sample[] last = new Sample[TYPES.length];
        private final List<List<Sample>> today = new ArrayList<>();
        /** Up to the last time asleep. */
        private List<Sample> night = new ArrayList<>();
        private int asleep;

        /** Not on the main thread. */
        static Data load(Context c) {
            Db db = Db.get(c);
            Data d = new Data();
            long today = MainActivity.day(0);
            long tomorrow = MainActivity.day(1);
            long[] days = new long[8];
            for (int i = 0; i < days.length; i++) {
                days[i] = MainActivity.day(i - 6);
            }
            d.days = db.days(days);
            for (int i = 0; i < TYPES.length; i++) {
                d.last[i] = TYPES[i] == Sample.SLEEP ? null : db.latest(TYPES[i]);
                d.today.add(d.last[i] == null ? List.of() : db.samples(TYPES[i], today, tomorrow));
            }
            float minutes = 0;
            int end = 0;
            for (Sample s : db.samples(Sample.SLEEP, today - 12 * 3600_000L, tomorrow)) {
                if (HealthParser.night(s.time) != today || d.night.isEmpty() && s.v1 == Sample.AWAKE) {
                    continue;
                }
                d.night.add(s);
                if (s.v1 != Sample.AWAKE) {
                    minutes += s.v2;
                    end = d.night.size();
                }
            }
            d.night = d.night.subList(0, end);
            d.asleep = Math.round(minutes);
            return d;
        }
    }

    private final View dot;
    private final TextView status;
    private final FrameLayout sync;
    private final ImageView arrows;
    private final ValueAnimator turning;
    private final FrameLayout rings;
    private final RingView ring;
    private final TextView steps;
    private final TextView share;
    private final TextView[] amounts = new TextView[3];
    private final TextView[] goals = new TextView[3];
    private final LinearLayout tiles;
    private final Ui.Tile[] tile = new Ui.Tile[TYPES.length];
    private final TextView average;
    private final WeekView week;
    private final View weekCard;
    private final TextView hint;
    private final int size;
    private boolean[] visible = new boolean[TYPES.length];
    private ValueAnimator counting;
    /** Steps, metres, kcal: on the screen now, and where they are heading. */
    private final float[] shown = new float[3];
    private float[] target = new float[3];
    private String words = "";
    private boolean wasFar;

    HomeView(Context c, OnClickListener onSync) {
        super(c);
        setOrientation(VERTICAL);
        LinearLayout top = Ui.line(c);
        LinearLayout left = Ui.column(c);
        TextView day = Ui.title(c, "Today", 28);
        day.setAccessibilityHeading(true);
        left.addView(day);
        LinearLayout line = Ui.line(c);
        dot = new View(c);
        line.addView(dot, Ui.size(Ui.dp(c, 7), Ui.dp(c, 7)));
        status = Ui.text(c, "", 14, R.color.muted);
        line.addView(status, Ui.share());
        Ui.margins(status, 8, 0, 0, 0);
        left.addView(line, Ui.size(Ui.MATCH, Ui.WRAP));
        top.addView(left, Ui.share());
        Ui.margins(left, 4, 0, 8, 0);
        sync = new FrameLayout(c);
        arrows = Ui.image(c, R.drawable.ic_sync, R.color.text);
        sync.addView(arrows, new FrameLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24), Gravity.CENTER));
        sync.setBackground(Ui.rounded(c, R.color.tile, 24, true));
        sync.setOnClickListener(onSync);
        Ui.press(sync);
        top.addView(sync, Ui.size(Ui.dp(c, 48), Ui.dp(c, 48)));
        addView(top, Ui.size(Ui.MATCH, Ui.WRAP));
        turning = ValueAnimator.ofFloat(0, 360);
        turning.setDuration(1100);
        turning.setInterpolator(new LinearInterpolator());
        turning.setRepeatCount(ValueAnimator.INFINITE);
        turning.addUpdateListener(a -> arrows.setRotation((float) a.getAnimatedValue()));

        size = Math.min(Ui.dp(c, 310), c.getResources().getDisplayMetrics().widthPixels * 4 / 5);
        rings = new FrameLayout(c);
        ring = new RingView(c);
        rings.addView(ring, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        LinearLayout inside = Ui.column(c);
        inside.setGravity(Gravity.CENTER_HORIZONTAL);
        inside.addView(Ui.image(c, R.drawable.ic_steps, R.color.coral), Ui.size(Ui.dp(c, 24), Ui.dp(c, 24)));
        steps = Ui.number(c, "", 40);
        steps.setGravity(Gravity.CENTER);
        inside.addView(steps, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(steps, 0, 6, 0, 4);
        share = Ui.text(c, "", 14, R.color.muted);
        share.setGravity(Gravity.CENTER);
        inside.addView(share, Ui.size(Ui.MATCH, Ui.WRAP));
        rings.addView(inside, new FrameLayout.LayoutParams((int) RingView.hole(size), Ui.WRAP, Gravity.CENTER));
        rings.setOnClickListener(v -> metric(Sample.STEPS, false));
        addView(rings, Ui.size(Ui.MATCH, size));
        Ui.margins(rings, 0, 8, 0, 14);

        LinearLayout three = new LinearLayout(c);
        String[] names = {"Steps", "Distance", "Energy"};
        for (int i = 0; i < 3; i++) {
            LinearLayout part = Ui.column(c);
            TextView n = Ui.title(c, names[i], 14);
            n.setTextColor(c.getColor(RingView.COLORS[i]));
            amounts[i] = Ui.title(c, "", 20);
            amounts[i].setFontFeatureSettings("tnum");
            goals[i] = Ui.text(c, "", 12, R.color.muted);
            for (TextView t : new TextView[]{n, amounts[i], goals[i]}) {
                t.setGravity(Gravity.CENTER);
                t.setSingleLine();
                part.addView(t, Ui.size(Ui.MATCH, Ui.WRAP)); // a fixed width, so that counting needs no new layout
            }
            Ui.margins(amounts[i], 0, 2, 0, 2);
            three.addView(part, Ui.share());
        }
        addView(three, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(three, 0, 0, 0, 24);

        hint = Ui.text(c, "Your numbers appear here after the first sync.", 14, R.color.muted);
        hint.setGravity(Gravity.CENTER);
        addView(hint, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(hint, 4, 0, 4, 24);
        tiles = Ui.column(c);
        addView(tiles, Ui.size(Ui.MATCH, Ui.WRAP));

        LinearLayout card = Ui.column(c);
        card.setBackground(Ui.rounded(c, R.color.tile, 24, true));
        int pad = Ui.dp(c, 18);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout head = new LinearLayout(c);
        head.addView(Ui.text(c, "Steps, last 7 days", 14, R.color.muted), Ui.share());
        average = Ui.text(c, "", 14, R.color.muted);
        average.setFontFeatureSettings("tnum");
        head.addView(average);
        card.addView(head, Ui.size(Ui.MATCH, Ui.WRAP));
        week = new WeekView(c);
        card.addView(week, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(week, 0, 16, 0, 0);
        card.setOnClickListener(v -> metric(Sample.STEPS, true));
        Ui.press(card);
        weekCard = card;
        addView(card, Ui.size(Ui.MATCH, Ui.WRAP));
        setAlpha(0); // until there is something to show
    }

    private void metric(int type, boolean lastWeek) {
        getContext().startActivity(new Intent(getContext(), MetricActivity.class).putExtra("type", type).putExtra("week", lastWeek));
    }

    // ---------------------------------------------------------------- status

    /** @param idle neither connected nor trying to */
    void status(String words, boolean ready, boolean idle, boolean syncing) {
        this.words = words;
        status.setText(words);
        dot.setBackground(Ui.rounded(getContext(), ready ? R.color.coral : R.color.coral_mid, 4, false));
        sync.setContentDescription(idle ? "Connect" : "Sync now");
        if (syncing && !turning.isStarted()) {
            turning.start();
        } else if (!syncing && turning.isStarted()) {
            turning.end();
            arrows.setRotation(0);
        }
    }

    /** The arrows follow the finger; far enough, letting go starts what they stand for. */
    void pulled(float part, boolean released) {
        boolean far = part >= 1;
        if (far && !wasFar) {
            Ui.tick(this);
        }
        wasFar = far && !released;
        status.setText(far && !released ? "Let go to " + (sync.getContentDescription().equals("Connect") ? "connect" : "sync") : words);
        if (!turning.isStarted()) {
            arrows.setRotation(released ? 0 : Math.min(1, part) * 180);
        }
        if (released && far) {
            sync.performClick();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        turning.end();
        super.onDetachedFromWindow();
    }

    // ---------------------------------------------------------------- values

    void show(Data d, WatchInfo info) {
        Context c = getContext();
        int[] today = d.days[6];
        int[] goal = {Prefs.stepGoal(c), Prefs.kmGoal(c), Prefs.kcalGoal(c)};
        goals[0].setText("of " + Ui.count(goal[0]));
        goals[1].setText("of " + (Prefs.imperial(c) ? Ui.distance(c, goal[1]) : goal[1] + " km"));
        goals[2].setText("of " + Ui.count(goal[2]));
        int percent = (int) (today[0] * 100L / goal[0]);
        share.setText(percent >= 100 ? "Goal reached" : today[0] == 0 ? "No steps yet" : percent + "% of goal");
        share.setTextColor(c.getColor(percent >= 100 ? R.color.coral : R.color.muted));
        Ui.fit(steps, Ui.count(today[0]), 40, RingView.hole(size) * 0.8f);
        Ui.fit(share, share.getText().toString(), 14, RingView.hole(size) * 0.68f);
        float third = c.getResources().getDisplayMetrics().widthPixels / 3f - Ui.dp(c, 12);
        for (int i = 0; i < 3; i++) {
            Ui.fit(amounts[i], amount(i, today), 20, third);
        }
        rings.setContentDescription("Today: " + Ui.count(today[0]) + " of " + Ui.count(goal[0]) + " steps, "
                + Ui.distance(c, today[1] / 1000f) + " of " + Ui.distance(c, goal[1]) + ", " + today[2] + " of " + goal[2] + " kcal");
        count(new float[]{today[0], today[1], today[2]});
        tiles(d, info);

        int sum = 0;
        int days = 0;
        for (int[] day : d.days) {
            sum += day[0];
            days += day[0] > 0 ? 1 : 0;
        }
        average.setText(days == 0 ? "" : Ui.count(sum / days) + " a day");
        week.set(d.days, goal[0]);
        weekCard.setContentDescription("Steps, last 7 days" + (days == 0 ? "" : ": " + average.getText() + " on average"));
        boolean empty = days == 0 && Arrays.equals(d.last, new Sample[TYPES.length]) && d.asleep == 0;
        hint.setVisibility(empty ? VISIBLE : GONE);
        if (getAlpha() == 0) {
            animate().alpha(1).setDuration(180);
        }
    }

    /** Lets the rings and their numbers run to new values together. */
    private void count(float[] to) {
        if (Arrays.equals(to, target) && steps.length() > 0) {
            draw(); // the goals may have changed
            return;
        }
        target = to;
        if (counting != null) {
            counting.cancel();
        }
        float[] from = shown.clone();
        counting = ValueAnimator.ofFloat(0, 1);
        counting.setDuration(900);
        counting.setInterpolator(new DecelerateInterpolator(2));
        counting.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            for (int i = 0; i < 3; i++) {
                shown[i] = from[i] + (to[i] - from[i]) * f;
            }
            draw();
        });
        counting.start();
    }

    private void draw() {
        Context c = getContext();
        ring.set(0, shown[0] / Prefs.stepGoal(c));
        ring.set(1, shown[1] / 1000 / Prefs.kmGoal(c));
        ring.set(2, shown[2] / Prefs.kcalGoal(c));
        int[] now = {Math.round(shown[0]), Math.round(shown[1]), Math.round(shown[2])};
        steps.setText(Ui.count(now[0]));
        for (int i = 0; i < 3; i++) {
            amounts[i].setText(amount(i, now));
        }
    }

    private CharSequence amount(int i, int[] of) {
        return i == 0 ? Ui.count(of[0]) : Ui.units(getContext(), i == 1 ? Ui.distance(getContext(), of[1] / 1000f)
                : Ui.count(of[2]) + " kcal", 0.7f);
    }

    private void tiles(Data d, WatchInfo info) {
        boolean[] now = {d.last[0] != null || info == null || info.heartRate(), true, d.last[2] != null || info != null && info.oxygen(),
                d.last[3] != null || info != null && info.bloodPressure(), d.last[4] != null || info != null && info.stress()};
        if (!Arrays.equals(now, visible)) {
            visible = now;
            tiles.removeAllViews();
            Ui.Tiles add = new Ui.Tiles(tiles);
            for (int i = 0; i < TYPES.length; i++) {
                int type = TYPES[i];
                tile[i] = now[i] ? add.add(ICONS[i], NAMES[i], v -> metric(type, false)) : null;
            }
        }
        Context c = getContext();
        for (int i = 0; i < TYPES.length; i++) {
            if (tile[i] == null) {
                continue;
            }
            Sample s = d.last[i];
            if (TYPES[i] == Sample.SLEEP) {
                boolean none = d.asleep == 0;
                tile[i].set(none ? "–" : d.asleep / 60 + ":" + String.format(Locale.US, "%02d", d.asleep % 60), none ? "" : "h",
                        none ? "No data yet" : "Last night");
                tile[i].picture(none ? null : new SleepView(c, d.night, true), 28);
            } else if (s == null) {
                tile[i].set("–", "", "No data yet");
                tile[i].picture(null, 0);
            } else {
                String value = Math.round(s.v1) + (TYPES[i] == Sample.BLOOD_PRESSURE ? "/" + Math.round(s.v2) : "");
                tile[i].set(value, TYPES[i] == Sample.HEART_RATE ? "bpm" : TYPES[i] == Sample.OXYGEN ? "%" : "", Ui.ago(c, s.time));
                tile[i].picture(d.today.get(i).size() < 2 ? null : new SparkView(c, d.today.get(i)), 28);
            }
        }
    }
}
