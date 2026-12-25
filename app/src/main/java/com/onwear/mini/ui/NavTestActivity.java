package com.onwear.mini.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;
import android.widget.TextView;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.ble.Watch;
import com.onwear.mini.ble.WatchCommands;
import com.onwear.mini.ble.WatchInfo;
import com.onwear.mini.dial.FaceStore;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;

/**
 * Tries out navigation on the arrow face: the direction travels as the weather code and the distance as the temperature,
 * see FIRMWARE.md. The face comes from facetool/nav_face.py.
 */
public class NavTestActivity extends Page {

    private static final String TAG = "NavTest";
    private static final String FACE = "Arrow test";
    private static final String[] NAMES = {"Straight", "Left", "Slight left", "Sharp left", "Right", "Slight right", "Sharp right",
            "Keep left", "Keep right", "U-turn", "Roundabout", "Off route", "Arrived"};
    /** {code, tens of metres}, one step every three seconds. */
    private static final int[][] DRIVE = {{1, 60}, {1, 40}, {1, 20}, {2, 15}, {2, 10}, {2, 5}, {2, 1}, {5, 30}, {5, 20}, {5, 10}, {5, 5}, {5, 1},
            {11, 25}, {11, 12}, {11, 5}, {11, 1}, {12, 7}, {10, 5}, {1, 127}, {1, 50}, {13, 1}};
    /** The watch turns its screen off by itself, so it is woken this many tens of metres before a turn. */
    private static final int WAKE_AT = 5;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int code = 1;
    private int tens = 25;
    private int step = -1;
    private boolean wake = true;
    private String status = "Nothing sent yet.";
    private TextView statusView;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("Navigation test");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected void onStart() {
        app.navigating = true;
        super.onStart();
    }

    @Override
    protected void onStop() {
        handler.removeCallbacksAndMessages(null);
        step = -1;
        app.navigating = false;
        app.updateWeather(); // the real weather again
        super.onStop();
    }

    @Override
    protected void build() {
        Ui.row(Ui.card(body), "1. Arrow face", "Send it to the watch first", "", v -> openFace());
        if (!needWatch()) {
            return;
        }
        WatchInfo info = client.getInfo();
        if (Watch.function(info, WatchCommands.FUNCTION_FAHRENHEIT)) {
            Ui.note(body, "The watch is set to Fahrenheit, so it may change the distance. Set it to Celsius for this test.");
        }
        Ui.section(body, "2. Short drive");
        Ui.button(body, step < 0 ? "Start" : "Stop", true, v -> {
            handler.removeCallbacksAndMessages(null);
            step = step < 0 ? 0 : -1;
            rebuild();
            if (step == 0) {
                drive();
            }
        });
        statusView = Ui.text(this, status, 14, R.color.muted);
        body.addView(statusView, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.toggle(Ui.card(body), "Wake before each turn", "Buzzes at 50 m, with the command that finds the watch", wake,
                (b, on) -> wake = on);
        if (step >= 0) {
            return; // choosing a direction would end the drive
        }
        Ui.section(body, "3. One direction");
        Ui.chips(body, NAMES, code - 1, i -> {
            code = i + 1;
            sendSoon();
        });
        Ui.slider(body, "Distance", 1, 127, tens, v -> {
            tens = v;
            sendSoon();
        });
        Ui.button(body, "Buzz the watch", false, v -> watch(this::buzz, null));
        Ui.note(body, "The watch shows these as its weather until you leave this screen.");
        StringBuilder hex = new StringBuilder();
        for (byte b : info.block(17, 38)) {
            hex.append(String.format("%02x", b));
        }
        Log.i(TAG, "version block " + hex);
    }

    private void openFace() {
        net(() -> {
            File out = new File(new FaceStore(this).files(), FACE);
            try (InputStream in = getResources().openRawResource(R.raw.nav_test)) {
                Files.copy(in, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            startActivity(new Intent(this, FaceActivity.class).putExtra("key", "file:" + FACE));
        }, null);
    }

    private void drive() {
        if (step < 0 || step >= DRIVE.length) {
            step = -1;
            rebuild();
            return;
        }
        code = DRIVE[step][0];
        tens = DRIVE[step][1];
        step++;
        send();
        if (wake && tens == WAKE_AT) { // after the arrow, so that the screen comes on with the right one
            App.IO.execute(() -> {
                try {
                    buzz();
                } catch (Exception e) {
                    log("Buzz not sent: " + e.getMessage());
                }
            });
        }
        handler.postDelayed(this::drive, 3000);
    }

    private void buzz() throws java.io.IOException {
        client.send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_FIND_WATCH, null);
        log("Buzz received by the watch");
    }

    /** Also in a file, because the phone's own log only reaches back a minute or two. */
    private void log(String line) {
        Log.i(TAG, line);
        try {
            Files.write(new File(getFilesDir(), "navtest.log").toPath(), (java.time.LocalTime.now() + " " + line + "\n").getBytes(),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (java.io.IOException e) {
            Log.w(TAG, "log", e);
        }
    }

    /** Waits until the finger rests, so that a slider does not flood the watch. */
    private void sendSoon() {
        handler.removeCallbacksAndMessages(null);
        step = -1;
        handler.postDelayed(this::send, 250);
    }

    private void send() {
        int c = code;
        int t = tens;
        App.IO.execute(() -> {
            String result;
            long start = System.currentTimeMillis();
            try {
                WatchInfo info = client.getInfo();
                if (info == null) {
                    throw new java.io.IOException("Watch not connected");
                }
                if (info.weatherSwitch() && !Watch.function(info, WatchCommands.FUNCTION_WEATHER)) {
                    Watch.setFunction(client, WatchCommands.FUNCTION_WEATHER, true);
                }
                client.send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_WEATHER, WatchCommands.weatherPayload("Test Street", start, t,
                        new WatchCommands.Forecast(t, t, c), Collections.emptyList(), info.weatherForecast()));
                result = NAMES[c - 1] + ", " + t * 10 + " m: received by the watch after " + (System.currentTimeMillis() - start) + " ms";
            } catch (Exception e) {
                result = "Not sent: " + e.getMessage();
            }
            log(result);
            status = result;
            String shown = result;
            runOnUiThread(() -> {
                if (statusView != null) {
                    statusView.setText(shown);
                }
            });
        });
    }
}
