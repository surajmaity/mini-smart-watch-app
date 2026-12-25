package com.onwear.mini.ui;

import android.Manifest;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.onwear.mini.R;
import com.onwear.mini.ble.WatchClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** Finds and pairs a watch. */
public class ScanActivity extends Page {

    private final Map<String, String> found = new LinkedHashMap<>();
    private boolean scanning;
    private String picked;
    private String problem = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("Find watch");
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (picked == null && app.hasBluetoothPermission()) {
            scan();
        }
    }

    @Override
    protected void onStop() {
        client.stopScan();
        scanning = false;
        if (isFinishing() && picked == null) {
            app.connect(); // nothing new chosen: back to the watch we had, if any
        }
        super.onStop();
    }

    private void scan() {
        app.disconnect(); // a connected watch is invisible to a scan
        problem = "";
        picked = null;
        found.clear();
        scanning = true;
        client.startScan((name, address, rssi) -> runOnUiThread(() -> {
            if (found.put(address, name) == null) {
                rebuild();
            }
        }));
        rebuild();
    }

    @Override
    protected void build() {
        if (!app.hasBluetoothPermission()) {
            waiting("Allow nearby devices", "Android asks for this permission so the app can talk to your watch. "
                    + "Your location is not used.", true, false);
            Ui.button(body, "Allow", true, v -> requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT}, 1));
            return;
        }
        if (picked != null) {
            waiting(problem.isEmpty() ? "Connecting to " + found.get(picked) + "…" : "Not connected",
                    problem.isEmpty() ? "Confirm on the watch if it asks." : problem, problem.isEmpty(), problem.isEmpty());
            if (!problem.isEmpty()) {
                Ui.button(body, "Search again", true, v -> scan());
            }
            return;
        }
        if (found.isEmpty()) {
            waiting(scanning ? "Looking for watches…" : "Not connected", !problem.isEmpty() ? problem
                    : "Keep it close and make sure it isn't bound to another app.", scanning, scanning);
        } else {
            Ui.note(body, problem.isEmpty() ? "Tap your watch in the list." : problem);
            LinearLayout card = Ui.card(body);
            for (Map.Entry<String, String> e : found.entrySet()) {
                Ui.row(card, e.getValue(), e.getKey(), "", v -> {
                    client.stopScan();
                    scanning = false;
                    picked = e.getKey();
                    app.pair(e.getKey(), e.getValue());
                    rebuild();
                });
            }
        }
        if (!scanning) {
            Ui.button(body, "Search again", true, v -> scan());
        }
    }

    private void waiting(String title, String below, boolean lit, boolean busy) {
        WatchView watch = new WatchView(this, lit);
        body.addView(watch, Ui.size(Ui.MATCH, Ui.dp(this, 220)));
        Ui.margins(watch, 0, 48, 0, 24);
        TextView t = Ui.title(this, title, 20);
        t.setGravity(Gravity.CENTER);
        body.addView(t, Ui.size(Ui.MATCH, Ui.WRAP));
        TextView b = Ui.text(this, below, 14, R.color.muted);
        b.setGravity(Gravity.CENTER);
        body.addView(b, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(b, 24, 8, 24, 24);
        if (busy) {
            body.addView(new ProgressBar(this), Ui.size(Ui.MATCH, Ui.dp(this, 36)));
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (app.hasBluetoothPermission()) {
            scan();
        } else if (!shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
            // Android no longer shows the question, so only its settings page can help.
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        if (state == WatchClient.State.READY && picked != null) {
            toast("Watch connected");
            finish();
            return;
        }
        if (state == WatchClient.State.ERROR || state == WatchClient.State.DISCONNECTED && picked != null) {
            problem = detail.isEmpty() || detail.startsWith("status") ? "Couldn't connect. Keep the watch close and try again." : detail;
            scanning = false;
        }
        rebuild();
    }
}
