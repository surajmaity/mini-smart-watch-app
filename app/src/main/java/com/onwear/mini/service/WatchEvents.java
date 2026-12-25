package com.onwear.mini.service;

import android.content.Intent;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;

import com.onwear.mini.App;
import com.onwear.mini.ble.Watch;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.ble.WatchCommands;
import com.onwear.mini.ui.CameraActivity;

/** Buttons pressed on the watch: music, find phone, camera; from a/e/c.java, class h0. */
public final class WatchEvents implements WatchClient.Listener {

    private final App app;
    private final WatchClient client;
    private final Handler main = new Handler(Looper.getMainLooper());

    public WatchEvents(App app, WatchClient client) {
        this.app = app;
        this.client = client;
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
    }

    @Override
    public void onPacket(int cmd, int key, byte[] data) {
        if (cmd == WatchCommands.CMD_MEDIA) {
            switch (key) {
                case WatchCommands.KEY_MUSIC:
                    music(data.length > 0 ? data[0] : -1);
                    break;
                case WatchCommands.KEY_SHUTTER:
                    main.post(CameraActivity::takePicture);
                    break;
                case WatchCommands.KEY_CAMERA_WAKE:
                    main.post(this::openCamera);
                    break;
                case WatchCommands.KEY_CAMERA_EXIT:
                    main.post(CameraActivity::closeFromWatch);
                    break;
                default:
                    break;
            }
        } else if (cmd == WatchCommands.CMD_SYSTEM) {
            switch (key) {
                case WatchCommands.KEY_FIND_PHONE:
                    main.post(() -> FindPhone.start(app));
                    run(() -> client.send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_FIND_PHONE_REPLY, null));
                    break;
                case WatchCommands.KEY_FIND_PHONE_STOP:
                    main.post(() -> FindPhone.stop(app));
                    break;
                case WatchCommands.KEY_WEATHER_REQUEST:
                    main.post(app::updateWeather);
                    break;
                case WatchCommands.KEY_CONFIG_CHANGED:
                    run(() -> {
                        client.refreshInfo();
                        Watch.keepRaiseToWakeOn(client); // also when it was switched off on the watch
                    });
                    break;
                default:
                    break;
            }
        }
    }

    /** Android only lets a visible app open a screen. */
    private void openCamera() {
        if (app.isVisible() && app.currentActivity() != null) {
            app.currentActivity().startActivity(new Intent(app, CameraActivity.class));
        }
    }

    private void music(int action) {
        AudioManager audio = app.getSystemService(AudioManager.class);
        switch (action) {
            case 0:
            case 1:
            case 2:
                press(audio, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                break;
            case 3:
                press(audio, KeyEvent.KEYCODE_MEDIA_NEXT);
                break;
            case 4:
                press(audio, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                break;
            case 5:
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                break;
            case 6:
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                break;
            default:
                break;
        }
    }

    private static void press(AudioManager audio, int code) {
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    private interface Job {
        void run() throws Exception;
    }

    private static void run(Job job) {
        App.IO.execute(() -> {
            try {
                job.run();
            } catch (Exception e) {
                Log.w("WatchEvents", "reply failed", e);
            }
        });
    }
}
