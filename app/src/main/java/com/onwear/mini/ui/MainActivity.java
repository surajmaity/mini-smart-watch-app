package com.onwear.mini.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.ble.Watch;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.ble.WatchCommands;
import com.onwear.mini.ble.WatchInfo;
import com.onwear.mini.data.Db;
import com.onwear.mini.data.Prefs;
import com.onwear.mini.health.HealthSync;
import com.onwear.mini.health.Workout;
import com.onwear.mini.net.Strava;
import com.onwear.mini.net.Weather;

import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** The four tabs: Home, Workouts, Watch, You. */
public class MainActivity extends Activity implements WatchClient.Listener, App.DataListener {

    private static final String[] TABS = {"Home", "Workouts", "Watch", "You"};
    private static final int[] ICONS = {R.drawable.ic_home, R.drawable.ic_run, R.drawable.ic_watch, R.drawable.ic_person};
    private static final int HOME = 0;
    private static final int WORKOUTS = 1;
    private static final int WATCH = 2;

    private App app;
    private WatchClient client;
    private LinearLayout root;
    private LinearLayout nav;
    private final View[] tabs = new View[TABS.length];
    /** Every tab keeps its views and its place; it is built when it is first shown, and again once its content is old. */
    private final Scroll[] pages = new Scroll[TABS.length];
    private final boolean[] old = {true, true, true, true};
    /** The tab being built. */
    private LinearLayout body;
    /** Null until a watch is paired. */
    private HomeView home;
    private int asked;
    private int tab;
    private String problem = "";
    private final Runnable minute = this::everyMinute;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = App.get(this);
        client = app.client();
        tab = state == null ? HOME : state.getInt("tab");

        root = Ui.column(this);
        FrameLayout content = new FrameLayout(this);
        for (int i = 0; i < TABS.length; i++) {
            pages[i] = new Scroll(this);
            pages[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
            content.addView(pages[i], new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        }
        root.addView(content, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        nav = Ui.line(this);
        for (int i = 0; i < TABS.length; i++) {
            nav.addView(tabs[i] = tabButton(i), Ui.share());
        }
        root.addView(nav, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.edgeToEdge(this, root, nav);
        setContentView(root);
        light();
    }

    private View tabButton(int index) {
        LinearLayout b = Ui.column(this);
        b.setGravity(Gravity.CENTER);
        b.setMinimumHeight(Ui.dp(this, 72));
        ImageView icon = new ImageView(this);
        icon.setImageResource(ICONS[index]);
        icon.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        b.addView(icon, Ui.size(Ui.dp(this, 60), Ui.dp(this, 32)));
        TextView label = Ui.text(this, TABS[index], 12, R.color.muted);
        label.setSingleLine();
        b.addView(label, Ui.size(Ui.WRAP, Ui.WRAP));
        Ui.margins(label, 0, 4, 0, 0);
        Ui.press(b);
        b.setOnClickListener(v -> {
            if (tab == index) {
                pages[tab].smoothScrollTo(0, 0);
                return;
            }
            Ui.tick(v);
            pages[tab].setVisibility(View.GONE);
            tab = index;
            light();
            show();
            Scroll page = pages[tab];
            page.setVisibility(View.VISIBLE);
            page.setAlpha(0);
            page.animate().alpha(1).setDuration(160);
        });
        return b;
    }

    /** Colours the chosen tab. */
    private void light() {
        for (int i = 0; i < tabs.length; i++) {
            int color = getColor(i == tab ? R.color.coral : R.color.muted);
            LinearLayout b = (LinearLayout) tabs[i];
            ((ImageView) b.getChildAt(0)).setImageTintList(ColorStateList.valueOf(color));
            b.getChildAt(0).setBackground(i == tab ? Ui.rounded(this, R.color.coral_tint, 16, false) : null);
            ((TextView) b.getChildAt(1)).setTextColor(color);
            b.setSelected(i == tab);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tab", tab);
    }

    @Override
    protected void onStart() {
        super.onStart();
        client.addListener(this);
        app.setDataListener(this);
        rebuild();
        nav.postDelayed(minute, 60_000);
    }

    @Override
    protected void onStop() {
        nav.removeCallbacks(minute);
        client.removeListener(this);
        app.setDataListener(null);
        super.onStop();
    }

    /** "5 min ago" grows old, and at midnight a new day begins. */
    private void everyMinute() {
        nav.postDelayed(minute, 60_000);
        old[HOME] = true;
        show();
    }

    /** Something may have changed anywhere. */
    private void rebuild() {
        Arrays.fill(old, true);
        show();
    }

    /** Brings the tab on the screen up to date. */
    private void show() {
        if (!old[tab]) {
            return;
        }
        old[tab] = false;
        body = pages[tab].body;
        if (tab == HOME) {
            home();
            return;
        }
        if (tab == WORKOUTS) {
            workouts();
            return;
        }
        body.removeAllViews();
        if (tab == WATCH) {
            watch();
        } else {
            you();
        }
    }

    private void heading(String title) {
        TextView t = Ui.title(this, title, 28);
        t.setAccessibilityHeading(true);
        body.addView(t);
        Ui.margins(t, 4, 0, 0, 16);
    }

    private void open(Class<?> screen) {
        startActivity(new Intent(this, screen));
    }

    // ------------------------------------------------------------------ home

    private String status() {
        switch (client.getState()) {
            case READY:
                int[] b = app.battery();
                return (b != null && b[1] == 1 ? "Charging" : "Connected") + (b == null ? "" : ", " + b[0] + "%");
            case CONNECTING: return "Looking for your watch…";
            case CONNECTED: return "Connecting…";
            default: return problem.isEmpty() ? "Not connected" : problem;
        }
    }

    private boolean idle() {
        return client.getState() == WatchClient.State.DISCONNECTED || client.getState() == WatchClient.State.ERROR;
    }

    private void home() {
        if (Prefs.mac(this) == null) {
            home = null;
            pages[HOME].pull = null;
            body.removeAllViews();
            welcome();
            return;
        }
        if (home == null) {
            body.removeAllViews();
            home = new HomeView(this, v -> {
                if (client.isReady()) {
                    app.sync();
                } else {
                    connect();
                }
            });
            body.addView(home, Ui.size(Ui.MATCH, Ui.WRAP));
            pages[HOME].pull = home::pulled;
        }
        homeStatus();
        HomeView to = home;
        int mine = ++asked;
        App.NET.execute(() -> {
            HomeView.Data data = HomeView.Data.load(this);
            runOnUiThread(() -> {
                if (to == home && mine == asked) { // no later answer is on its way
                    to.show(data, client.getInfo());
                }
            });
        });
    }

    private void homeStatus() {
        if (home != null) {
            String sync = app.syncMessage();
            long last = app.lastSync();
            String words = !sync.isEmpty() ? sync : status() + (last == 0 || !idle() && !client.isReady() ? ""
                    : "  ·  Updated\u00A0" + Ui.ago(this, last).replace("Just", "just").replace(' ', '\u00A0'));
            home.status(words, client.isReady(), idle(), HealthSync.isRunning() || sync.equals(App.SYNCING));
        }
    }

    /** A dot, lit while the watch is connected, and some words. */
    private LinearLayout statusLine(String words) {
        LinearLayout line = Ui.line(this);
        View dot = new View(this);
        dot.setBackground(Ui.rounded(this, client.isReady() ? R.color.coral : R.color.coral_mid, 4, false));
        line.addView(dot, Ui.size(Ui.dp(this, 7), Ui.dp(this, 7)));
        TextView t = Ui.text(this, words, 14, R.color.muted);
        line.addView(t, Ui.share());
        Ui.margins(t, 8, 0, 0, 0);
        return line;
    }

    private void welcome() {
        WatchView watch = new WatchView(this, true);
        body.addView(watch, Ui.size(Ui.MATCH, Ui.dp(this, 300)));
        Ui.margins(watch, 0, 56, 0, 28);
        TextView t = Ui.title(this, "Connect your watch", 28);
        t.setGravity(Gravity.CENTER);
        body.addView(t, Ui.size(Ui.MATCH, Ui.WRAP));
        TextView s = Ui.text(this, "Keep it close and make sure it isn't bound to another app.", 16, R.color.muted);
        s.setGravity(Gravity.CENTER);
        body.addView(s, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(s, 24, 10, 24, 28);
        Ui.button(body, "Find watch", true, v -> open(ScanActivity.class));
    }

    private void connect() {
        if (app.hasBluetoothPermission()) {
            app.connect();
        } else {
            open(ScanActivity.class);
        }
        rebuild();
    }

    static long day(int offset) {
        Calendar c = Calendar.getInstance();
        c.set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH) + offset, 0, 0, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    // -------------------------------------------------------------- workouts

    private void workouts() {
        LinearLayout into = body;
        App.NET.execute(() -> {
            List<Workout> all = Db.get(this).workouts();
            runOnUiThread(() -> {
                body = into;
                body.removeAllViews();
                workouts(all);
            });
        });
    }

    private void workouts(List<Workout> all) {
        heading("Workouts");
        if (all.isEmpty()) {
            Ui.empty(body, R.drawable.ic_run, "No workouts yet", "Workouts you record on the watch appear here after a sync.");
            return;
        }
        String month = "";
        LinearLayout card = null;
        // ponytail: builds every row; a ListView once there are hundreds.
        for (Workout w : all) {
            String m = DateUtils.formatDateTime(this, w.start, DateUtils.FORMAT_NO_MONTH_DAY | DateUtils.FORMAT_SHOW_YEAR
                    | DateUtils.FORMAT_SHOW_DATE);
            if (!m.equals(month)) {
                Ui.section(body, m);
                card = Ui.card(body);
                month = m;
            }
            String date = DateUtils.formatDateTime(this, w.start, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
                    | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL | DateUtils.FORMAT_NO_YEAR)
                    .replace(' ', '\u00A0').replace(",\u00A0", ", "); // large type wraps before the time
            Ui.row(card, Ui.badge(this, icon(w), 40), w.name(), date, Ui.value(this, w.km > 0 ? Ui.distance(this, w.km)
                            : Ui.duration(Math.max(1, w.seconds / 60))),
                    v -> startActivity(new Intent(this, WorkoutActivity.class).putExtra("start", w.start)));
        }
    }

    private static int icon(Workout w) {
        switch (w.stravaType()) {
            case "Ride": return R.drawable.ic_bike;
            case "Walk":
            case "Hike": return R.drawable.ic_walk;
            case "WeightTraining": return R.drawable.ic_weights;
            default: return R.drawable.ic_run;
        }
    }

    // ----------------------------------------------------------------- watch

    private void watch() {
        heading("Watch");
        if (Prefs.mac(this) == null) {
            Ui.empty(body, R.drawable.ic_watch, "No watch yet", "Keep it close and make sure it isn't bound to another app.");
            Ui.button(body, "Find watch", true, v -> open(ScanActivity.class));
            return;
        }
        LinearLayout card = Ui.card(body);
        boolean idle = idle();
        LinearLayout hero = Ui.line(this);
        hero.setPadding(Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
        hero.addView(new WatchView(this, client.isReady()), Ui.size(Ui.dp(this, 112), Ui.dp(this, 156)));
        LinearLayout words = Ui.column(this);
        words.addView(Ui.title(this, Prefs.watchName(this), 20));
        LinearLayout line = statusLine(status());
        words.addView(line, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(line, 0, 4, 0, 0);
        int[] battery = app.battery();
        if (battery != null) {
            View bar = Ui.bar(this, battery[0] / 100f);
            words.addView(bar);
            Ui.margins(bar, 0, 12, 0, 0);
        }
        TextView action = Ui.button(words, idle ? "Connect" : "Disconnect", idle, v -> {
            if (idle) {
                connect();
            } else {
                app.disconnect();
            }
        });
        action.setMinHeight(Ui.dp(this, 48));
        Ui.margins(action, 0, 16, 0, 0);
        hero.addView(words, Ui.share());
        Ui.margins(words, 12, 0, 0, 0);
        card.addView(hero, Ui.size(Ui.MATCH, Ui.WRAP));
        card = Ui.card(body);
        Ui.toggle(card, "Stay connected", "Keeps music control, camera and find my phone working when the app is closed. "
                + "Android shows a small notification.", Prefs.stayConnected(this), (b, on) -> stayConnected(on));

        WatchInfo info = client.getInfo();
        if (!client.isReady()) {
            Ui.note(body, "Settings appear once the watch is connected.");
            card = Ui.card(body);
            Ui.row(card, "Remove this watch", null, "", v -> unpair());
            return;
        }

        LinearLayout quick = new LinearLayout(this);
        quickButton(quick, R.drawable.ic_search, "Find", v -> job(() -> Watch.find(client), "Your watch should buzz"));
        quickButton(quick, R.drawable.ic_alarm, "Alarms", v -> open(AlarmsActivity.class));
        quickButton(quick, R.drawable.ic_image, "Faces", v -> open(FacesActivity.class));
        quickButton(quick, R.drawable.ic_camera, "Camera", v -> open(CameraActivity.class));
        body.addView(quick, Ui.size(Ui.MATCH, Ui.WRAP));

        if (info == null) {
            Ui.note(body, "The watch did not send its settings. Disconnect and connect again to retry.");
        } else {
            Ui.section(body, "Reminders");
            card = Ui.card(body);
            period(card, info, WatchInfo.SEDENTARY);
            period(card, info, WatchInfo.DRINK);
            if (info.handWash()) {
                period(card, info, WatchInfo.HAND_WASH);
            }

            Ui.section(body, "Health");
            card = Ui.card(body);
            period(card, info, WatchInfo.HEALTH_MONITOR);
            if (info.heartRateAlert()) {
                byte[] a = info.block(WatchInfo.HEART_RATE_ALERT, 4);
                boolean on = a[2] == 1;
                int bpm = a[3] & 0xFF;
                Ui.row(card, "High heart rate alert", "During exercise", on ? "Above " + bpm : "Off", v -> heartRateAlert(on, bpm));
            }

            Ui.section(body, "Display");
            card = Ui.card(body);
            if (info.dnd()) {
                period(card, info, WatchInfo.DND);
            }
            Ui.row(card, "Raise to wake", null, "Always on", null); // see Watch.keepRaiseToWakeOn
            boolean h12 = Watch.function(info, WatchCommands.FUNCTION_12_HOUR);
            Ui.row(card, "Time format", null, h12 ? "12-hour" : "24-hour", v -> Ui.choose(this, "Time format",
                    new String[]{"24-hour", "12-hour"}, h12 ? 1 : 0,
                    i -> job(() -> Watch.setFunction(client, WatchCommands.FUNCTION_12_HOUR, i == 1), null)));
            boolean right = Watch.function(info, WatchCommands.FUNCTION_RIGHT_HAND);
            Ui.row(card, "Worn on", null, right ? "Right wrist" : "Left wrist", v -> Ui.choose(this, "Worn on",
                    new String[]{"Left wrist", "Right wrist"}, right ? 1 : 0,
                    i -> job(() -> Watch.setFunction(client, WatchCommands.FUNCTION_RIGHT_HAND, i == 1), null)));
            Ui.row(card, "Language", null, languageName(), v -> language());

            if (info.weather() || info.contacts()) {
                Ui.section(body, "Extras");
                card = Ui.card(body);
                if (info.weather()) {
                    String city = Weather.city(this);
                    Ui.row(card, "Weather", Weather.summary(this), city == null ? "Off" : city, v -> open(WeatherActivity.class));
                    Ui.row(card, "Navigation test", null, "", v -> open(NavTestActivity.class));
                }
                if (info.contacts()) {
                    Ui.row(card, "Contacts", null, "", v -> open(ContactsActivity.class));
                }
            }
        }

        Ui.section(body, "Device");
        card = Ui.card(body);
        if (info != null) {
            Ui.row(card, "Firmware", "Model " + info.model(), info.firmware(), null);
        }
        Ui.row(card, "Set time", "Happens by itself whenever the watch connects", "", v -> job(() -> client.send(
                WatchCommands.CMD_SYSTEM, WatchCommands.KEY_TIME, WatchCommands.timePayload(System.currentTimeMillis())),
                "Time set"));
        Ui.row(card, "Restart watch", null, "", v -> Ui.confirm(this, "Restart the watch?", "It reconnects when it is back.",
                "Restart", () -> job(() -> Watch.restart(client), null)));
        Ui.row(card, "Turn off watch", null, "", v -> Ui.confirm(this, "Turn off the watch?",
                "Turn it on again with its button.", "Turn off", () -> job(() -> Watch.turnOff(client), null)));
        Ui.row(card, "Remove this watch", null, "", v -> unpair());
        Ui.row(card, "Factory reset", null, "", v -> Ui.confirm(this, "Erase the watch?",
                "All data and settings on the watch are deleted. This cannot be undone. Health history in this app stays.",
                "Erase", () -> job(() -> {
                    Watch.reset(client);
                    runOnUiThread(app::forgetWatch);
                }, "The watch is resetting")));
    }

    private void quickButton(LinearLayout line, int icon, String label, View.OnClickListener click) {
        LinearLayout b = Ui.column(this);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 14));
        b.setBackground(Ui.rounded(this, R.color.tile, 24, true));
        b.addView(Ui.badge(this, icon, 44));
        TextView t = Ui.text(this, label, 14, R.color.text);
        t.setSingleLine();
        b.addView(t, Ui.size(Ui.WRAP, Ui.WRAP));
        Ui.margins(t, 0, 8, 0, 0);
        b.setOnClickListener(click);
        Ui.press(b);
        boolean first = line.getChildCount() == 0;
        line.addView(b, Ui.share());
        Ui.margins(b, first ? 0 : 8, 0, 0, 0);
    }

    private void period(LinearLayout card, WatchInfo info, int block) {
        Watch.Period p = Watch.period(info, block);
        String value = !p.enabled ? "Off" : p.start == p.end ? "All day" : Ui.time(this, p.start) + " – " + Ui.time(this, p.end);
        Ui.row(card, PeriodActivity.name(block), null, value,
                v -> startActivity(new Intent(this, PeriodActivity.class).putExtra("block", block)));
    }

    private void heartRateAlert(boolean on, int bpm) {
        String[] options = new String[12];
        options[0] = "Off";
        for (int i = 1; i < options.length; i++) {
            options[i] = "Above " + (90 + i * 10) + " bpm";
        }
        Ui.choose(this, "High heart rate alert", options, on ? Math.max(1, Math.min(11, Math.round((bpm - 90) / 10f))) : 0,
                i -> job(() -> Watch.setHeartRateAlert(client, i > 0, i > 0 ? 90 + i * 10 : bpm), null));
    }

    private String languageName() {
        String tag = Prefs.p(this).getString("language", null);
        return tag == null ? "Not set here" : Locale.forLanguageTag(tag).getDisplayName();
    }

    private void language() {
        List<String> tags = WatchCommands.languages();
        tags.sort((a, b) -> Locale.forLanguageTag(a).getDisplayName().compareToIgnoreCase(Locale.forLanguageTag(b).getDisplayName()));
        String[] names = new String[tags.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = Locale.forLanguageTag(tags.get(i)).getDisplayName();
        }
        Ui.choose(this, "Watch language", names, tags.indexOf(Prefs.p(this).getString("language", "")), i -> job(() -> {
            Watch.setLanguage(client, WatchCommands.languageCode(Locale.forLanguageTag(tags.get(i))));
            Prefs.p(this).edit().putString("language", tags.get(i)).apply();
        }, "Languages the watch doesn't have show as English"));
    }

    private void stayConnected(boolean on) {
        if (on && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            // Works without it too; Android then hides the notification, and "find my phone" can only ring.
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        app.setStayConnected(on);
    }

    private void unpair() {
        boolean ready = client.isReady();
        Ui.confirm(this, "Remove this watch?", (ready ? "The watch is unbound and can then be paired again, here or in "
                + "another app." : "The watch is out of reach, so it stays bound. Reset it on the watch itself to pair it again.")
                + " Your health history stays in this app.", "Remove", () -> {
            if (!ready) {
                app.forgetWatch();
                rebuild();
                return;
            }
            job(() -> {
                Watch.unbind(client);
                runOnUiThread(() -> {
                    app.forgetWatch();
                    rebuild();
                });
            }, "Watch removed");
        });
    }

    // ------------------------------------------------------------------- you

    private void you() {
        heading("You");
        Ui.section(body, "Profile");
        LinearLayout card = Ui.card(body);
        boolean known = Prefs.hasProfile(this);
        boolean imperial = Prefs.imperial(this);
        Ui.row(card, "Sex", null, Prefs.p(this).contains("male") ? (Prefs.male(this) ? "Male" : "Female") : "Not set",
                v -> Ui.choose(this, "Sex", new String[]{"Female", "Male"},
                        Prefs.p(this).contains("male") ? (Prefs.male(this) ? 1 : 0) : -1,
                        i -> profile(() -> Prefs.p(this).edit().putBoolean("male", i == 1).apply())));
        int year = Calendar.getInstance().get(Calendar.YEAR);
        Ui.row(card, "Birth year", null, Prefs.p(this).contains("birthYear") ? "" + Prefs.birthYear(this) : "Not set",
                v -> Ui.pickNumber(this, "Birth year", year - 100, year - 5, 1, Prefs.birthYear(this), "",
                        i -> profile(() -> Prefs.p(this).edit().putInt("birthYear", i).apply())));
        Ui.row(card, "Height", null, Prefs.p(this).contains("height") ? (imperial
                        ? Math.round(Prefs.height(this) / 2.54f) / 12 + " ft " + Math.round(Prefs.height(this) / 2.54f) % 12 + " in"
                        : Prefs.height(this) + " cm") : "Not set",
                v -> Ui.pickNumber(this, "Height", 100, 230, 1, Prefs.height(this), "cm",
                        i -> profile(() -> Prefs.p(this).edit().putInt("height", i).apply())));
        Ui.row(card, "Weight", null, Prefs.p(this).contains("weight") ? (imperial
                        ? Math.round(Prefs.weight(this) * 2.2046f) + " lb" : Prefs.weight(this) + " kg") : "Not set",
                v -> Ui.pickNumber(this, "Weight", 25, 220, 1, Prefs.weight(this), "kg",
                        i -> profile(() -> Prefs.p(this).edit().putInt("weight", i).apply())));
        if (!known) {
            Ui.note(body, "Fill in all four so the watch can work out distance and calories correctly.");
        }

        Ui.section(body, "Daily goals");
        card = Ui.card(body);
        Ui.row(card, "Steps", null, Ui.count(Prefs.stepGoal(this)), v -> Ui.pickNumber(this, "Daily steps", 1000, 40000, 500,
                Prefs.stepGoal(this), "", i -> goal("stepGoal", i)));
        Ui.row(card, "Distance", null, Prefs.kmGoal(this) + " km", v -> Ui.pickNumber(this, "Daily distance", 1, 50, 1,
                Prefs.kmGoal(this), "km", i -> goal("kmGoal", i)));
        Ui.row(card, "Energy", null, Prefs.kcalGoal(this) + " kcal", v -> Ui.pickNumber(this, "Daily energy", 50, 3000, 50,
                Prefs.kcalGoal(this), "kcal", i -> goal("kcalGoal", i)));

        Ui.section(body, "Units");
        card = Ui.card(body);
        Ui.row(card, "Distance", null, imperial ? "Miles" : "Kilometres", v -> Ui.choose(this, "Distance",
                new String[]{"Kilometres", "Miles"}, imperial ? 1 : 0,
                i -> unit("imperial", WatchCommands.FUNCTION_IMPERIAL, i == 1)));
        boolean f = Prefs.fahrenheit(this);
        Ui.row(card, "Temperature", null, f ? "Fahrenheit" : "Celsius", v -> Ui.choose(this, "Temperature",
                new String[]{"Celsius", "Fahrenheit"}, f ? 1 : 0,
                i -> unit("fahrenheit", WatchCommands.FUNCTION_FAHRENHEIT, i == 1)));

        Ui.section(body, "Data");
        card = Ui.card(body);
        Ui.row(card, "Strava", "Send workouts to your account", Strava.isConnected(this) ? "Connected" : "Off",
                v -> open(StravaActivity.class));
        Ui.row(card, "Delete health history", "Only in this app", "", v -> Ui.confirm(this, "Delete all health history?",
                "Steps, sleep, measurements and workouts stored in this app are deleted. This cannot be undone.", "Delete",
                () -> job(() -> {
                    Db.get(this).clear();
                    java.io.File[] raw = new java.io.File(getFilesDir(), "health").listFiles();
                    for (java.io.File file : raw == null ? new java.io.File[0] : raw) {
                        file.delete();
                    }
                }, "History deleted")));
        Ui.note(body, "Everything stays on this phone, except what you send to Strava and the city name used for the weather.");
    }

    private void profile(Runnable save) {
        save.run();
        if (Prefs.hasProfile(this) && client.isReady()) {
            job(() -> Watch.sendProfile(this, client), null);
        } else {
            rebuild();
        }
    }

    private void goal(String key, int value) {
        Prefs.p(this).edit().putInt(key, value).apply();
        if (client.isReady()) {
            job(() -> Watch.sendGoals(this, client), null);
        } else {
            rebuild();
            Toast.makeText(this, "Saved. Set it again while connected to update the watch.", Toast.LENGTH_LONG).show();
        }
    }

    private void unit(String key, int bit, boolean on) {
        Prefs.p(this).edit().putBoolean(key, on).apply();
        if (client.isReady()) {
            job(() -> Watch.setFunction(client, bit, on), null);
        } else {
            rebuild();
        }
    }

    // ---------------------------------------------------------------- common

    private void job(Page.Job job, String done) {
        App.IO.execute(() -> {
            String message = done;
            try {
                job.run();
            } catch (Exception e) {
                android.util.Log.w("MainActivity", "action failed", e);
                message = e.getMessage() == null ? "That didn't work" : e.getMessage();
            }
            String m = message;
            runOnUiThread(() -> {
                if (m != null) {
                    Toast.makeText(app, m, Toast.LENGTH_SHORT).show();
                }
                rebuild();
            });
        });
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        problem = state == WatchClient.State.ERROR ? detail : "";
        homeStatus();
        old[WATCH] = true;
        if (tab == WATCH) {
            show();
        }
    }

    @Override
    public void onPacket(int cmd, int key, byte[] data) {
        if (cmd == WatchCommands.CMD_SYSTEM && key == WatchCommands.KEY_CONFIG_CHANGED) {
            // WatchEvents reads the new settings first, on the same queue.
            App.IO.execute(() -> runOnUiThread(this::rebuild));
        }
    }

    @Override
    public void onDataChanged() {
        homeStatus();
        if (!HealthSync.isRunning()) {
            old[HOME] = old[WORKOUTS] = old[WATCH] = true;
            show();
        }
    }
}
