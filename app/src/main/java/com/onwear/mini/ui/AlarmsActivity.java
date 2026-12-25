package com.onwear.mini.ui;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.onwear.mini.R;
import com.onwear.mini.ble.Alarm;
import com.onwear.mini.ble.Watch;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.ble.WatchCommands;

import java.text.DateFormatSymbols;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** The watch's alarms, up to five. */
public class AlarmsActivity extends Page {

    private List<Alarm> alarms;
    private Alarm editing;
    private View add;
    /** Android 13+ asks for a callback instead of onBackPressed; only registered while editing. */
    private Object backCallback;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        add = Ui.icon(this, R.drawable.ic_add, "Add alarm", v -> add());
        header.addView(add);
    }

    @Override
    protected void onStart() {
        super.onStart();
        load();
    }

    private void load() {
        if (client.isReady()) {
            watch(() -> {
                List<Alarm> read = Watch.alarms(client);
                runOnUiThread(() -> alarms = read);
            }, null);
        }
    }

    private void add() {
        Alarm a = new Alarm();
        boolean[] used = new boolean[8];
        for (Alarm x : alarms) {
            used[x.id] = true;
        }
        while (used[a.id]) {
            a.id++;
        }
        a.hour = 7;
        a.enabled = true;
        editing = a;
        rebuild();
    }

    private void save() {
        editing = null;
        List<Alarm> copy = new ArrayList<>(alarms);
        for (Alarm a : copy) {
            a.schedule(Calendar.getInstance());
        }
        watch(() -> {
            try {
                Watch.setAlarms(client, copy);
            } finally {
                List<Alarm> read = Watch.alarms(client); // show what the watch really has
                runOnUiThread(() -> alarms = read);
            }
        }, null);
    }

    @Override
    @SuppressLint("GestureBackNavigation") // the header's arrow and Android 12
    public void onBackPressed() {
        if (editing != null) {
            stopEditing();
        } else {
            super.onBackPressed();
        }
    }

    private void stopEditing() {
        editing = null;
        load(); // drops unsaved changes
        rebuild();
    }

    private void updateBack() {
        if (Build.VERSION.SDK_INT < 33 || (editing != null) == (backCallback != null)) {
            return;
        }
        if (editing != null) {
            OnBackInvokedCallback callback = this::stopEditing;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            backCallback = callback;
        } else {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
    }

    @Override
    protected void build() {
        updateBack();
        title(editing == null ? "Alarms" : "Alarm");
        add.setVisibility(editing == null && client.isReady() && alarms != null && !alarms.isEmpty() && alarms.size() < Alarm.MAX
                ? View.VISIBLE : View.INVISIBLE);
        if (!needWatch()) {
            return;
        }
        if (alarms == null) {
            Ui.note(body, "Reading alarms…");
        } else if (editing != null) {
            edit(editing);
        } else if (alarms.isEmpty()) {
            Ui.empty(body, R.drawable.ic_alarm, "No alarms", "The watch buzzes even when your phone is away.");
            Ui.button(body, "Add alarm", true, v -> add());
        } else {
            for (Alarm a : alarms) {
                LinearLayout card = Ui.card(body);
                LinearLayout row = Ui.line(this);
                row.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 14));
                LinearLayout words = Ui.column(this);
                TextView time = Ui.flush(Ui.number(this, Ui.time(this, a.hour * 60 + a.minute), 40));
                time.setTextColor(getColor(a.enabled ? R.color.text : R.color.muted));
                words.addView(time);
                TextView days = Ui.text(this, (a.label.isEmpty() ? "" : a.label + ", ") + days(a.repeat), 14, R.color.muted);
                words.addView(days);
                Ui.margins(days, 0, 6, 0, 0);
                row.addView(words, Ui.share());
                Switch s = Ui.switchView(this, a.enabled, "Alarm " + Ui.time(this, a.hour * 60 + a.minute));
                s.setOnCheckedChangeListener((b, on) -> {
                    a.enabled = on;
                    save();
                });
                row.addView(s);
                row.setBackground(Ui.rounded(this, R.color.tile, 24, true));
                row.setOnClickListener(v -> {
                    editing = a;
                    rebuild();
                });
                card.addView(row, Ui.size(Ui.MATCH, Ui.WRAP));
            }
        }
    }

    private void edit(Alarm a) {
        TextView time = Ui.flush(Ui.number(this, Ui.time(this, a.hour * 60 + a.minute), 60));
        time.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), 0, Ui.dp(this, 6));
        time.setOnClickListener(v -> Ui.pickTime(this, a.hour * 60 + a.minute, t -> {
            a.hour = t / 60;
            a.minute = t % 60;
            rebuild();
        }));
        body.addView(time, Ui.size(Ui.MATCH, Ui.WRAP));
        TextView tap = Ui.text(this, "Tap the time to change it", 14, R.color.muted);
        body.addView(tap);
        Ui.margins(tap, 4, 0, 0, 20);
        LinearLayout card = Ui.card(body);
        Ui.row(card, "Repeat", null, days(a.repeat), v -> {
            boolean[] on = new boolean[7];
            String[] names = new String[7];
            for (int i = 0; i < 7; i++) {
                on[i] = (a.repeat & (1 << i)) != 0;
                names[i] = new DateFormatSymbols().getWeekdays()[(i + 1) % 7 + 1];
            }
            new AlertDialog.Builder(this).setTitle("Repeat")
                    .setMultiChoiceItems(names, on, (d, i, checked) -> a.repeat = checked ? a.repeat | (1 << i) : a.repeat & ~(1 << i))
                    .setPositiveButton("Done", null)
                    .setOnDismissListener(d -> rebuild())
                    .show();
        });
        Ui.row(card, "Label", null, a.label.isEmpty() ? "None" : a.label, v -> {
            EditText text = new EditText(this);
            text.setSingleLine();
            text.setText(a.label);
            text.setHint("Wake up");
            text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
            LinearLayout box = Ui.column(this);
            box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
            box.addView(text);
            new AlertDialog.Builder(this).setTitle("Label").setView(box)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Save", (d, w) -> {
                        a.label = text.getText().toString().trim();
                        rebuild();
                    }).show();
        });
        Ui.button(body, "Save", true, v -> {
            if (!alarms.contains(a)) {
                alarms.add(a);
            }
            a.enabled = true;
            save();
        });
        if (alarms.contains(a)) {
            Ui.button(body, "Delete alarm", false, v -> {
                alarms.remove(a);
                save();
            });
        }
    }

    private static String days(int repeat) {
        if (repeat == 0) {
            return "Once";
        }
        if (repeat == 0x7F) {
            return "Every day";
        }
        if (repeat == 0x1F) {
            return "Weekdays";
        }
        if (repeat == 0x60) {
            return "Weekends";
        }
        StringBuilder sb = new StringBuilder();
        String[] names = new DateFormatSymbols().getShortWeekdays();
        for (int i = 0; i < 7; i++) {
            if ((repeat & (1 << i)) != 0) {
                sb.append(sb.length() == 0 ? "" : ", ").append(names[(i + 1) % 7 + 1]);
            }
        }
        return sb.toString();
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        super.onState(state, detail);
        if (state == WatchClient.State.READY && alarms == null) {
            load();
        }
    }

    @Override
    public void onPacket(int cmd, int key, byte[] data) {
        if (cmd == WatchCommands.CMD_SYSTEM && key == WatchCommands.KEY_ALARMS_CHANGED) {
            runOnUiThread(() -> {
                if (editing == null) {
                    load();
                }
            });
        }
    }
}
