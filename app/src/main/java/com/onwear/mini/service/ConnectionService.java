package com.onwear.mini.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.util.Log;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.data.Prefs;
import com.onwear.mini.ui.MainActivity;

/** Keeps the app alive for the watch while "Stay connected" is on. The connection itself lives in App. */
public final class ConnectionService extends Service implements WatchClient.Listener {

    private static final String CHANNEL = "connection";
    private static final int ID = 1;

    public static void start(Context context) {
        if (!App.get(context).hasBluetoothPermission()) {
            return; // Android requires it for this kind of service
        }
        try {
            context.startForegroundService(new Intent(context, ConnectionService.class));
        } catch (RuntimeException e) {
            Log.w("ConnectionService", "not allowed to start now", e); // opening the app starts it again
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, ConnectionService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Watch connection", NotificationManager.IMPORTANCE_MIN));
        WatchClient.get(this).addListener(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } catch (RuntimeException e) {
            Log.w("ConnectionService", "cannot run in the foreground", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        App.get(this).connect();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        WatchClient.get(this).removeListener(this);
        super.onDestroy();
    }

    private Notification notification() {
        boolean ready = WatchClient.get(this).isReady();
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_watch)
                .setContentTitle(ready ? "Connected to " + Prefs.watchName(this) : "Waiting for " + Prefs.watchName(this))
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true)
                .setShowWhen(false)
                .build();
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        getSystemService(NotificationManager.class).notify(ID, notification());
    }

    @Override
    public void onPacket(int cmd, int key, byte[] data) {
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
