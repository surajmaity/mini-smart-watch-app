package com.onwear.mini.ui;

import android.os.Bundle;
import android.widget.LinearLayout;

import com.onwear.mini.ble.Watch;
import com.onwear.mini.ble.WatchInfo;

/** A setting that is active between two times: reminders, health monitoring, do not disturb. */
public class PeriodActivity extends Page {

    private int block;

    static String name(int block) {
        switch (block) {
            case WatchInfo.SEDENTARY: return "Time to move";
            case WatchInfo.DRINK: return "Drink water";
            case WatchInfo.HAND_WASH: return "Wash hands";
            case WatchInfo.HEALTH_MONITOR: return "Automatic measuring";
            default: return "Do not disturb";
        }
    }

    private static String about(int block) {
        switch (block) {
            case WatchInfo.SEDENTARY: return "The watch buzzes when you have been sitting for a while.";
            case WatchInfo.DRINK: return "The watch reminds you to drink.";
            case WatchInfo.HAND_WASH: return "The watch reminds you to wash your hands.";
            case WatchInfo.HEALTH_MONITOR: return "Measures heart rate and more by itself. Measuring often uses more battery.";
            default: return "The watch stays quiet. The same start and end time means all day.";
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        block = getIntent().getIntExtra("block", WatchInfo.DND);
        title(name(block));
    }

    @Override
    protected void build() {
        Ui.note(body, about(block));
        if (!needWatch()) {
            return;
        }
        WatchInfo info = client.getInfo();
        Watch.Period p = Watch.period(info, block);
        LinearLayout card = Ui.card(body);
        Ui.toggle(card, name(block), null, p.enabled, (b, on) -> {
            p.enabled = on;
            if (on && p.start == 0 && p.end == 0 && block != WatchInfo.DND) {
                p.start = 8 * 60;
                p.end = 22 * 60;
            }
            if (on && p.interval == 0) {
                p.interval = 60;
            }
            save(p);
        });
        if (!p.enabled) {
            return;
        }
        Ui.row(card, "From", null, Ui.time(this, p.start), v -> Ui.pickTime(this, p.start, t -> {
            p.start = t;
            save(p);
        }));
        Ui.row(card, "To", null, Ui.time(this, p.end), v -> Ui.pickTime(this, p.end, t -> {
            p.end = t;
            save(p);
        }));
        boolean interval = block == WatchInfo.DRINK || block == WatchInfo.HAND_WASH
                || block == WatchInfo.SEDENTARY && info.sedentaryInterval()
                || block == WatchInfo.HEALTH_MONITOR && info.healthInterval();
        if (interval) {
            boolean monitor = block == WatchInfo.HEALTH_MONITOR;
            int[] minutes = monitor ? new int[]{5, 10, 15, 30, 60, 120} : new int[]{30, 60, 90, 120, 150, 180};
            String[] names = new String[minutes.length];
            int selected = -1;
            for (int i = 0; i < minutes.length; i++) {
                names[i] = Ui.duration(minutes[i]);
                selected = minutes[i] == p.interval ? i : selected;
            }
            int s = selected;
            Ui.row(card, "Every", null, Ui.duration(p.interval), v -> Ui.choose(this, "Every", names, s, i -> {
                p.interval = minutes[i];
                save(p);
            }));
        }
        if (block == WatchInfo.SEDENTARY) {
            Ui.toggle(card, "Pause at lunch", "No reminders around midday", p.lunchBreak, (b, on) -> {
                p.lunchBreak = on;
                save(p);
            });
        }
    }

    private void save(Watch.Period p) {
        watch(() -> Watch.setPeriod(client, block, p), null);
    }
}
