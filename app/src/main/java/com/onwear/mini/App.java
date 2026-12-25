package com.onwear.mini;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.data.Prefs;
import com.onwear.mini.dial.DfuUploader;
import com.onwear.mini.health.HealthSync;
import com.onwear.mini.net.Weather;
import com.onwear.mini.service.ConnectionService;
import com.onwear.mini.service.FindPhone;
import com.onwear.mini.service.WatchEvents;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keeps the watch connected while the app is visible, or always if "Stay connected" is on, and
 * lets go of it shortly after the app was left otherwise.
 */
public final class App extends Application implements WatchClient.Listener, Application.ActivityLifecycleCallbacks {

    private static final String TAG = "App";
    private static final long LEAVE_DELAY_MS = 60_000;
    private static final long RETRY_DELAY_MS = 5_000;
    private static final long ERROR_DELAY_MS = 60_000;
    private static final long SYNC_EVERY_MS = 30 * 60_000;
    private static final long WEATHER_EVERY_MS = 60 * 60_000;

    /** Background work that talks to the watch, one job at a time. */
    public static final ExecutorService IO = Executors.newSingleThreadExecutor();
    /** Internet and file work, so that a slow server never holds up the watch. */
    public static final ExecutorService NET = Executors.newCachedThreadPool();

    public static final String SYNCING = "Syncing…";

    public interface DataListener {
        /** New health data was stored, or the sync state changed. Main thread. */
        void onDataChanged();
    }

    /** The weather on the watch carries directions at the moment, see NavTestActivity. */
    public volatile boolean navigating;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable leave = this::leaveWatch;
    private final Runnable retry = this::reconnect;
    private final Runnable weather = this::updateWeather;
    private WatchClient client;
    private int started;
    private Activity current;
    private DataListener dataListener;
    private boolean wanted;
    private boolean firstTry;
    private long lastSync; // in this run; the time shown to the user is in Prefs
    private String syncMessage = "";
    private int[] battery;

    public static App get(Context context) {
        return (App) context.getApplicationContext();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Prefs.p(this); // starts reading the file, so that the first screen needn't wait for it
        client = WatchClient.get(this);
        client.addListener(this);
        client.addListener(new WatchEvents(this, client));
        registerActivityLifecycleCallbacks(this);
        registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0) == BluetoothAdapter.STATE_ON) {
                    retryIn(1000);
                }
            }
        }, new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
    }

    public WatchClient client() {
        return client;
    }

    public Activity currentActivity() {
        return current;
    }

    public boolean isVisible() {
        return started > 0;
    }

    /** {percent, charging} or null. */
    public int[] battery() {
        return client.isReady() ? battery : null;
    }

    public String syncMessage() {
        return syncMessage;
    }

    /** 0 if never. */
    public long lastSync() {
        return Prefs.p(this).getLong("lastSync", 0);
    }

    public void setDataListener(DataListener l) {
        dataListener = l;
    }

    // ------------------------------------------------------------- connection

    /** Pairs with a watch the user picked. */
    public void pair(String mac, String name) {
        wanted = true;
        handler.removeCallbacks(retry);
        client.connect(mac, name, false);
    }

    /** Connects to the known watch, unless that is already happening. */
    public void connect() {
        wanted = true;
        firstTry = true;
        reconnect();
    }

    public void disconnect() {
        wanted = false;
        handler.removeCallbacks(retry);
        client.disconnect();
    }

    public void forgetWatch() {
        disconnect();
        setStayConnected(false);
        Prefs.setWatch(this, null, null);
        battery = null;
    }

    public void setStayConnected(boolean on) {
        Prefs.setStayConnected(this, on);
        if (on) {
            ConnectionService.start(this);
            connect();
        } else {
            ConnectionService.stop(this);
        }
    }

    public boolean hasBluetoothPermission() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
    }

    private void retryIn(long ms) {
        handler.removeCallbacks(retry);
        handler.postDelayed(retry, ms);
    }

    private void reconnect() {
        handler.removeCallbacks(retry);
        String mac = Prefs.mac(this);
        boolean mayRun = started > 0 || Prefs.stayConnected(this);
        if (!wanted || !mayRun || mac == null || !hasBluetoothPermission()) {
            return;
        }
        if (DfuUploader.isRunning()) {
            retryIn(RETRY_DELAY_MS);
            return;
        }
        WatchClient.State state = client.getState();
        if (state != WatchClient.State.DISCONNECTED && state != WatchClient.State.ERROR) {
            return;
        }
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            return; // the receiver above tries again
        }
        // First a quick attempt, then wait patiently until the watch is back in range.
        client.connect(mac, Prefs.p(this).getString("watchName", null), !firstTry);
        firstTry = false;
    }

    private void leaveWatch() {
        if (started > 0 || Prefs.stayConnected(this)) {
            return;
        }
        if (DfuUploader.isRunning() || HealthSync.isRunning()) {
            handler.postDelayed(leave, LEAVE_DELAY_MS);
            return;
        }
        disconnect();
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        switch (state) {
            case READY:
                onReady();
                break;
            case DISCONNECTED:
                handler.removeCallbacks(weather);
                if (wanted) {
                    retryIn(DfuUploader.isRunning() ? RETRY_DELAY_MS : 1000);
                }
                break;
            case ERROR:
                if (wanted) {
                    retryIn(ERROR_DELAY_MS);
                }
                break;
            default:
                break;
        }
    }

    @Override
    public void onPacket(int cmd, int key, byte[] data) {
    }

    private void onReady() {
        IO.execute(() -> {
            try {
                battery = com.onwear.mini.ble.Watch.battery(client);
                handler.post(this::notifyData);
            } catch (Exception e) {
                Log.w(TAG, "battery", e);
            }
        });
        if (System.currentTimeMillis() - lastSync > SYNC_EVERY_MS) {
            sync();
        }
        updateWeather();
    }

    // ------------------------------------------------------------------ data

    public void sync() {
        if (!client.isReady() || HealthSync.isRunning()) {
            return;
        }
        syncMessage = SYNCING;
        notifyData();
        IO.execute(() -> {
            String message;
            try {
                battery = com.onwear.mini.ble.Watch.battery(client);
                List<String> failed = HealthSync.sync(this, client);
                message = failed.isEmpty() ? "" : "Couldn't sync " + String.join(", ", failed);
                lastSync = System.currentTimeMillis();
                Prefs.p(this).edit().putLong("lastSync", lastSync).apply();
            } catch (Exception e) {
                Log.w(TAG, "sync", e);
                message = "Sync failed: " + e.getMessage();
            }
            String result = message;
            handler.post(() -> {
                syncMessage = result;
                notifyData();
            });
        });
    }

    private void notifyData() {
        if (dataListener != null) {
            dataListener.onDataChanged();
        }
    }

    /** Sends the forecast now and once an hour while connected. */
    public void updateWeather() {
        handler.removeCallbacks(weather);
        if (navigating || !client.isReady() || !Weather.hasCity(this)) {
            return;
        }
        handler.postDelayed(weather, WEATHER_EVERY_MS);
        NET.execute(() -> {
            try {
                Weather.send(this, client);
            } catch (Exception e) {
                Log.w(TAG, "weather", e);
            }
        });
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    public void onActivityStarted(Activity a) {
        current = a;
        FindPhone.stop(this);
        if (started++ == 0) {
            handler.removeCallbacks(leave);
            if (Prefs.mac(this) != null && hasBluetoothPermission()) {
                if (Prefs.stayConnected(this)) {
                    ConnectionService.start(this);
                }
                connect();
            }
        }
    }

    @Override
    public void onActivityStopped(Activity a) {
        if (current == a) {
            current = null;
        }
        if (--started == 0) {
            handler.postDelayed(leave, LEAVE_DELAY_MS);
        }
    }

    @Override
    public void onActivityCreated(Activity a, Bundle b) {
    }

    @Override
    public void onActivityResumed(Activity a) {
        current = a;
    }

    @Override
    public void onActivityPaused(Activity a) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity a, Bundle b) {
    }

    @Override
    public void onActivityDestroyed(Activity a) {
    }
}
