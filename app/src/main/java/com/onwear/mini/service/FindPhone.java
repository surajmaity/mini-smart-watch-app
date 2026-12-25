package com.onwear.mini.service;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.ui.MainActivity;

/** Rings the phone when the watch looks for it. Main thread only. */
public final class FindPhone {

    private static final String CHANNEL = "find_phone";
    private static final int ID = 2;
    private static final long RING_MS = 30_000;

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static MediaPlayer player;
    private static AlertDialog dialog;

    private FindPhone() {
    }

    public static void start(Context context) {
        stop(context);
        player = new MediaPlayer();
        try {
            // The alarm stream is audible even when the ringer is silent.
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            player.setDataSource(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
            player.setLooping(true);
            player.prepare();
            player.start();
        } catch (Exception e) {
            Log.w("FindPhone", "no ringtone, vibrating only", e);
        }
        context.getSystemService(Vibrator.class)
                .vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 400}, 0));
        HANDLER.postDelayed(() -> stop(context), RING_MS);

        Activity activity = App.get(context).currentActivity();
        if (activity != null) {
            dialog = new AlertDialog.Builder(activity)
                    .setTitle("Your watch is looking for this phone")
                    .setPositiveButton("Stop ringing", null)
                    .setOnDismissListener(d -> stop(context))
                    .show();
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Find my phone", NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(null, null);
        manager.createNotificationChannel(channel);
        manager.notify(ID, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_watch)
                .setContentTitle("Your watch is looking for this phone")
                .setContentText("Tap to stop ringing")
                // Opening the app stops the ringing, see App.onActivityStarted.
                .setContentIntent(PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build());
    }

    public static void stop(Context context) {
        if (player == null) {
            return;
        }
        HANDLER.removeCallbacksAndMessages(null);
        player.release();
        player = null;
        context.getSystemService(Vibrator.class).cancel();
        context.getSystemService(NotificationManager.class).cancel(ID);
        if (dialog != null) {
            AlertDialog d = dialog;
            dialog = null;
            try {
                d.dismiss();
            } catch (IllegalArgumentException ignored) {
                // its screen is already gone
            }
        }
    }
}
