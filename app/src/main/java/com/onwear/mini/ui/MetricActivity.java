package com.onwear.mini.ui;

import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.data.Db;
import com.onwear.mini.data.Prefs;
import com.onwear.mini.health.HealthParser;
import com.onwear.mini.health.Sample;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/** History of one measurement by day, week or month. */
public class MetricActivity extends Page {

    private static final int DAY = 0;
    private static final int WEEK = 1;
    private static final int MONTH = 2;

    private int type;
    private int range;
    private final Calendar from = Calendar.getInstance();
    private final TextView[] tabs = new TextView[3];
    private View pill;
    private TextView date;
    private View later;
    private LinearLayout content;
    private int asked;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        type = getIntent().getIntExtra("type", Sample.STEPS);
        title(type == Sample.STEPS ? "Steps" : type == Sample.SLEEP ? "Sleep" : type == Sample.HEART_RATE ? "Heart rate"
                : type == Sample.OXYGEN ? "Blood oxygen" : type == Sample.STRESS ? "Stress" : "Blood pressure");
        from.setTimeInMillis(state == null ? MainActivity.day(0) : state.getLong("from"));
        range = state == null ? DAY : state.getInt("range");
        if (state == null && getIntent().getBooleanExtra("week", false)) {
            range = WEEK;
            while (from.get(Calendar.DAY_OF_WEEK) != from.getFirstDayOfWeek()) {
                from.add(Calendar.DAY_OF_MONTH, -1);
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putLong("from", from.getTimeInMillis());
        state.putInt("range", range);
    }

    private void setRange(int r) {
        range = r;
        if (from.getTimeInMillis() > MainActivity.day(0)) {
            from.setTimeInMillis(MainActivity.day(0));
        }
        if (r == WEEK) {
            while (from.get(Calendar.DAY_OF_WEEK) != from.getFirstDayOfWeek()) {
                from.add(Calendar.DAY_OF_MONTH, -1);
            }
        } else if (r == MONTH) {
            from.set(Calendar.DAY_OF_MONTH, 1);
        }
        load();
    }

    private Calendar shifted(int n) {
        Calendar c = (Calendar) from.clone();
        c.add(range == DAY ? Calendar.DAY_OF_MONTH : range == WEEK ? Calendar.WEEK_OF_YEAR : Calendar.MONTH, n);
        return c;
    }

    @Override
    protected void build() {
        FrameLayout choice = new FrameLayout(this);
        choice.setBackground(Ui.rounded(this, R.color.tile, 28, false));
        int inset = Ui.dp(this, 4);
        choice.setPadding(inset, inset, inset, inset);
        LinearLayout under = new LinearLayout(this);
        pill = new View(this);
        pill.setBackground(Ui.rounded(this, R.color.coral, 24, false));
        pill.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL) {
                v.setTranslationX(range * (r - l));
            }
        });
        under.addView(pill, new LinearLayout.LayoutParams(0, Ui.MATCH, 1));
        under.addView(new View(this), new LinearLayout.LayoutParams(0, Ui.MATCH, 2));
        choice.addView(under, new FrameLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 48)));
        LinearLayout line = new LinearLayout(this);
        String[] names = {"Day", "Week", "Month"};
        for (int i = 0; i < names.length; i++) {
            int r = i;
            tabs[i] = Ui.text(this, names[i], 16, R.color.muted);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].setOnClickListener(v -> {
                if (r != range) {
                    Ui.tick(v);
                    setRange(r);
                }
            });
            line.addView(tabs[i], new LinearLayout.LayoutParams(0, Ui.MATCH, 1));
        }
        choice.addView(line, new FrameLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 48)));
        body.addView(choice, Ui.size(Ui.MATCH, Ui.WRAP));

        LinearLayout nav = Ui.line(this);
        nav.addView(arrow(R.drawable.ic_previous, "Earlier", -1));
        date = Ui.title(this, "", 16);
        date.setGravity(Gravity.CENTER);
        nav.addView(date, Ui.share());
        later = arrow(R.drawable.ic_next, "Later", 1);
        nav.addView(later);
        body.addView(nav, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(nav, 0, 12, 0, 20);
        if (content == null) {
            content = Ui.column(this);
        }
        body.addView(content, Ui.size(Ui.MATCH, Ui.WRAP));
        load();
    }

    private View arrow(int icon, String name, int step) {
        View v = Ui.icon(this, icon, name, x -> {
            from.setTimeInMillis(shifted(step).getTimeInMillis());
            load();
        });
        v.setBackground(Ui.rounded(this, R.color.tile, 24, true));
        return v;
    }

    /** Reads the numbers in the background; the ones on the screen stay until the new ones are there. */
    private void load() {
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setSelected(i == range);
            tabs[i].setTextColor(getColor(i == range ? R.color.black : R.color.muted));
        }
        if (pill.getWidth() > 0) {
            pill.animate().translationX(range * pill.getWidth()).setDuration(200);
        }
        Calendar end = shifted(1);
        date.setText(date(end));
        later.setVisibility(end.getTimeInMillis() > MainActivity.day(0) ? View.INVISIBLE : View.VISIBLE);
        int mine = ++asked;
        int shown = range;
        long[] slots = slots(end);
        App.NET.execute(() -> {
            Runnable show = type == Sample.STEPS ? steps(slots, shown) : type == Sample.SLEEP ? sleep(slots, shown)
                    : values(slots, shown);
            runOnUiThread(() -> {
                if (mine == asked) {
                    content.removeAllViews();
                    show.run();
                }
            });
        });
    }

    @Override
    public void onState(com.onwear.mini.ble.WatchClient.State state, String detail) {
        // Nothing here depends on the connection.
    }

    private String date(Calendar end) {
        long start = from.getTimeInMillis();
        if (range == DAY) {
            return start == MainActivity.day(0) ? "Today" : start == MainActivity.day(-1) ? "Yesterday"
                    : DateUtils.formatDateTime(this, start, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY);
        }
        return range == WEEK ? DateUtils.formatDateRange(this, start, end.getTimeInMillis() - 1, DateUtils.FORMAT_ABBREV_MONTH)
                : DateUtils.formatDateTime(this, start, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_NO_MONTH_DAY | DateUtils.FORMAT_SHOW_YEAR);
    }

    // --------------------------------------------------------------- content

    /** Starts of the bars, plus the end of the last one. */
    private long[] slots(Calendar end) {
        List<Long> out = new ArrayList<>();
        Calendar c = (Calendar) from.clone();
        while (c.before(end)) {
            out.add(c.getTimeInMillis());
            c.add(range == DAY ? Calendar.HOUR_OF_DAY : Calendar.DAY_OF_MONTH, 1);
        }
        out.add(end.getTimeInMillis());
        long[] a = new long[out.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = out.get(i);
        }
        return a;
    }

    private String[] labels(long[] slots) {
        String[] out = new String[slots.length - 1];
        Calendar c = Calendar.getInstance();
        for (int i = 0; i < out.length; i++) {
            c.setTimeInMillis(slots[i]);
            if (range == DAY) {
                int h = c.get(Calendar.HOUR_OF_DAY);
                out[i] = h % 6 == 0 ? String.valueOf(h) : null;
            } else if (range == WEEK) {
                out[i] = DateUtils.formatDateTime(this, slots[i], DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_WEEKDAY);
            } else {
                int d = c.get(Calendar.DAY_OF_MONTH);
                out[i] = d == 1 || d % 7 == 1 ? String.valueOf(d) : null;
            }
        }
        return out;
    }

    private String slotName(long[] slots, int i) {
        return range == DAY ? Ui.time(this, slots[i]) + " – " + Ui.time(this, slots[i + 1])
                : DateUtils.formatDateTime(this, slots[i], DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY
                | DateUtils.FORMAT_ABBREV_ALL);
    }

    private TextView headline;
    private TextView caption;
    private String drawn;

    private void headline(String value, String below) {
        headline = Ui.flush(Ui.number(this, big(value), 60));
        headline.setSingleLine();
        content.addView(headline, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(headline, 4, 0, 0, 6);
        caption = Ui.text(this, below, 14, R.color.muted);
        content.addView(caption, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(caption, 4, 0, 0, 20);
    }

    private CharSequence big(String value) {
        return Ui.units(this, value, 0.4f);
    }

    private void chart(float[] low, float[] high, long[] slots, boolean fromZero, float goal, String all, String allBelow,
                       java.util.function.IntFunction<String> describe) {
        ChartView chart = new ChartView(this, low, high, labels(slots), fromZero, goal, i -> {
            headline.setText(big(i < 0 ? all : describe.apply(i)));
            caption.setText(i < 0 ? allBelow : slotName(slots, i));
        });
        chart.setContentDescription(getTitle() + " chart: " + all + ", " + allBelow);
        String now = type + "/" + range + "/" + from.getTimeInMillis();
        if (!now.equals(drawn)) { // not again when only the connection changes
            chart.grow();
            drawn = now;
        }
        content.addView(chart, Ui.size(Ui.MATCH, Ui.dp(this, 250)));
        Ui.margins(chart, 0, 0, 0, 20);
    }

    private void empty() {
        Ui.empty(content, type == Sample.STEPS ? R.drawable.ic_steps : type == Sample.SLEEP ? R.drawable.ic_moon
                : type == Sample.OXYGEN ? R.drawable.ic_drop : R.drawable.ic_heart, "No data", "Nothing was recorded for this time.");
    }

    // Each of these reads and adds up in the background and returns what then puts the result on the screen.

    private Runnable steps(long[] slots, int range) {
        int n = slots.length - 1;
        float[] high = new float[n];
        int days = 0;
        int[] sum = new int[3];
        int best = 0;
        if (range == DAY) {
            for (Sample s : Db.get(this).samples(Sample.STEPS, slots[0], slots[n])) {
                high[index(slots, s.time)] += s.v1;
            }
            sum = Db.get(this).days(new long[]{slots[0], slots[n]})[0];
            days = 1;
        } else {
            int[][] all = Db.get(this).days(slots);
            for (int i = 0; i < n; i++) {
                high[i] = all[i][0];
                best = Math.max(best, all[i][0]);
                days += all[i][0] > 0 ? 1 : 0;
                for (int k = 0; k < 3; k++) {
                    sum[k] += all[i][k];
                }
            }
        }
        if (sum[0] == 0) {
            return this::empty;
        }
        int goal = Prefs.stepGoal(this);
        String all = Ui.count(sum[0] / days);
        String below = range == DAY ? "of " + Ui.count(goal) + " steps" : "Steps a day on average, goal " + Ui.count(goal);
        int[] total = sum;
        int most = best;
        return () -> {
            headline(all, below);
            chart(new float[n], high, slots, true, range == DAY ? 0 : goal, all, below, i -> Ui.count((long) high[i]));
            LinearLayout card = Ui.card(content);
            if (range != DAY) {
                Ui.row(card, "Total", null, Ui.count(total[0]), null);
                Ui.row(card, "Best day", null, Ui.count(most), null);
            }
            Ui.row(card, "Distance", null, Ui.distance(this, total[1] / 1000f), null);
            Ui.row(card, "Energy", null, Ui.count(total[2]) + " kcal", null);
        };
    }

    private Runnable sleep(long[] slots, int range) {
        long end = slots[slots.length - 1];
        List<Sample> all = new ArrayList<>();
        for (Sample s : Db.get(this).samples(Sample.SLEEP, slots[0] - 12 * 3600_000L, end)) {
            long night = HealthParser.night(s.time);
            if (night >= slots[0] && night < end) {
                all.add(s);
            }
        }
        if (range == DAY) {
            // Lying awake before and after does not count as the night.
            while (!all.isEmpty() && all.get(0).v1 == Sample.AWAKE) {
                all.remove(0);
            }
            while (!all.isEmpty() && all.get(all.size() - 1).v1 == Sample.AWAKE) {
                all.remove(all.size() - 1);
            }
        }
        float[] by = new float[4];
        float[] high = new float[slots.length - 1];
        for (Sample s : all) {
            by[(int) s.v1] += s.v2;
            if (range != DAY && s.v1 != Sample.AWAKE) {
                high[index(slots, HealthParser.night(s.time))] += s.v2 / 60;
            }
        }
        int nights = 1;
        if (range != DAY) {
            nights = 0;
            for (float h : high) {
                nights += h > 0 ? 1 : 0;
            }
        }
        float asleep = by[Sample.DEEP] + by[Sample.LIGHT];
        if (asleep == 0) {
            return this::empty;
        }
        int count = nights;
        String total = Ui.duration(Math.round(asleep / nights));
        String below = range == DAY ? "Asleep" : "Asleep a night on average";
        return () -> {
            headline(total, below);
            if (range == DAY) {
                SleepView v = new SleepView(this, all, false);
                v.setContentDescription("Sleep stages from " + Ui.time(this, all.get(0).time) + " to "
                        + Ui.time(this, all.get(all.size() - 1).time));
                content.addView(v, Ui.size(Ui.MATCH, Ui.dp(this, 200)));
                Ui.margins(v, 0, 0, 0, 20);
            } else {
                chart(new float[high.length], high, slots, true, 0, total, below, i -> Ui.duration(Math.round(high[i] * 60)));
            }
            LinearLayout card = Ui.card(content);
            for (int status : new int[]{Sample.DEEP, Sample.LIGHT, Sample.AWAKE}) {
                View dot = new View(this);
                dot.setBackground(Ui.rounded(this, SleepView.color(status), 4, false));
                dot.setLayoutParams(Ui.size(Ui.dp(this, 8), Ui.dp(this, 8)));
                Ui.row(card, dot, status == Sample.DEEP ? "Deep" : status == Sample.LIGHT ? "Light" : "Awake", null,
                        Ui.value(this, Ui.duration(Math.round(by[status] / count))), null);
            }
        };
    }

    /** Heart rate, oxygen, stress and blood pressure. */
    private Runnable values(long[] slots, int range) {
        int n = slots.length - 1;
        float[] low = new float[n];
        float[] high = new float[n];
        Arrays.fill(low, Float.NaN);
        Arrays.fill(high, Float.NaN);
        List<Sample> all = Db.get(this).samples(type, slots[0], slots[n]);
        if (all.isEmpty()) {
            return this::empty;
        }
        boolean pressure = type == Sample.BLOOD_PRESSURE;
        float min = Float.MAX_VALUE;
        float max = 0;
        float sum1 = 0;
        float sum2 = 0;
        for (Sample s : all) {
            int i = index(slots, s.time);
            float bottom = pressure ? s.v2 : s.v1;
            low[i] = Float.isNaN(low[i]) ? bottom : Math.min(low[i], bottom);
            high[i] = Float.isNaN(high[i]) ? s.v1 : Math.max(high[i], s.v1);
            min = Math.min(min, bottom);
            max = Math.max(max, s.v1);
            sum1 += s.v1;
            sum2 += s.v2;
        }
        String unit = type == Sample.HEART_RATE ? " bpm" : type == Sample.OXYGEN ? "%" : "";
        String average = Math.round(sum1 / all.size()) + (pressure ? "/" + Math.round(sum2 / all.size()) : "") + unit;
        String below = pressure ? "mmHg on average" : "On average";
        int least = Math.round(min);
        int most = Math.round(max);
        return () -> {
            headline(average, below);
            chart(low, high, slots, false, 0, average, below, i -> (Math.round(low[i]) == Math.round(high[i])
                    ? "" + Math.round(high[i]) : pressure ? Math.round(high[i]) + "/" + Math.round(low[i])
                    : Math.round(low[i]) + "–" + Math.round(high[i])) + unit);
            if (!pressure) {
                LinearLayout card = Ui.card(content);
                Ui.row(card, "Lowest", null, least + unit, null);
                Ui.row(card, "Highest", null, most + unit, null);
            }
            if (range == DAY) {
                Ui.section(content, "Latest");
                LinearLayout card = Ui.card(content);
                for (int i = all.size() - 1; i >= Math.max(0, all.size() - 12); i--) {
                    Sample s = all.get(i);
                    Ui.row(card, Ui.time(this, s.time), null, Math.round(s.v1) + (pressure ? "/" + Math.round(s.v2) : "") + unit, null);
                }
            }
            Ui.note(content, "Watch measurements are estimates, not medical advice.");
        };
    }

    private static int index(long[] slots, long time) {
        int i = Arrays.binarySearch(slots, time);
        i = i >= 0 ? i : -i - 2;
        return Math.max(0, Math.min(slots.length - 2, i));
    }
}
