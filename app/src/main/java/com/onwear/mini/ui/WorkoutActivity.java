package com.onwear.mini.ui;

import android.content.Intent;
import android.text.format.DateUtils;
import android.widget.TextView;

import com.onwear.mini.R;
import com.onwear.mini.data.Db;
import com.onwear.mini.health.Sample;
import com.onwear.mini.health.Workout;
import com.onwear.mini.net.Strava;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One workout. */
public class WorkoutActivity extends Page {

    private Workout w;
    private boolean uploading;

    @Override
    protected void build() {
        w = Db.get(this).workout(getIntent().getLongExtra("start", 0));
        if (w == null) {
            finish();
            return;
        }
        title(w.name());
        String time = w.seconds >= 3600
                ? String.format(Locale.US, "%d:%02d:%02d", w.seconds / 3600, w.seconds / 60 % 60, w.seconds % 60)
                : String.format(Locale.US, "%d:%02d", w.seconds / 60, w.seconds % 60);
        TextView big = Ui.flush(Ui.number(this, time, 60));
        body.addView(big);
        Ui.margins(big, 4, 12, 0, 6);
        TextView date = Ui.text(this, DateUtils.formatDateTime(this, w.start, DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_SHOW_WEEKDAY), 14, R.color.muted);
        body.addView(date);
        Ui.margins(date, 4, 0, 0, 20);

        boolean miles = com.onwear.mini.data.Prefs.imperial(this);
        Ui.Tiles tiles = new Ui.Tiles(body);
        if (w.km > 0) {
            String[] distance = Ui.distance(this, w.km).split(" ");
            tiles.add(R.drawable.ic_place, "Distance", null).set(distance[0], distance[1], null);
            int pace = Math.round(w.seconds / (miles ? w.km * 0.62137f : w.km));
            tiles.add(R.drawable.ic_timer, "Pace", null).set(String.format(Locale.US, "%d:%02d", pace / 60, pace % 60),
                    miles ? "/mi" : "/km", null);
        }
        tiles.add(R.drawable.ic_energy, "Energy", null).set(Ui.count(Math.round(w.kcal)), "kcal", null);
        if (w.steps > 0) {
            tiles.add(R.drawable.ic_steps, "Steps", null).set(Ui.count(w.steps), "", null);
        }
        if (w.averageBpm() > 0) {
            List<Sample> beats = new ArrayList<>();
            float min = Float.MAX_VALUE;
            float max = 0;
            for (int i = 0; i < w.parts.size(); i++) {
                int bpm = w.parts.get(i).bpm;
                if (bpm > 0) {
                    beats.add(new Sample(Sample.HEART_RATE, i, bpm, 0, 0));
                    min = Math.min(min, bpm);
                    max = Math.max(max, bpm);
                }
            }
            Ui.Tile tile = tiles.add(R.drawable.ic_heart, "Heart rate", null).set(w.averageBpm() + "", "bpm on average",
                    "From " + Math.round(min) + " to " + Math.round(max));
            tile.picture(beats.size() < 2 ? null : new SparkView(this, beats), 96);
        }

        if (w.onStrava) {
            Ui.note(body, "Sent to Strava.");
        } else if (uploading) {
            Ui.note(body, "Sending to Strava…");
        } else {
            Ui.button(body, "Send to Strava", true, v -> {
                if (!Strava.isConnected(this)) {
                    startActivity(new Intent(this, StravaActivity.class));
                    return;
                }
                uploading = true;
                rebuild();
                net(() -> {
                    try {
                        Strava.upload(this, w);
                    } finally {
                        uploading = false;
                    }
                }, "Sent to Strava");
            });
        }
    }

    @Override
    public void onState(com.onwear.mini.ble.WatchClient.State state, String detail) {
        // Nothing here depends on the connection.
    }
}
