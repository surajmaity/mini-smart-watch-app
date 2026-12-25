package com.onwear.mini.ui;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.onwear.mini.App;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.ble.WatchCommands;
import com.onwear.mini.ble.WatchInfo;
import com.onwear.mini.data.Prefs;
import com.onwear.mini.dial.DfuUploader;
import com.onwear.mini.dial.DialDrawer.Shape;
import com.onwear.mini.dial.FaceDesign;
import com.onwear.mini.dial.FaceFile;
import com.onwear.mini.dial.FaceStore;

import java.io.File;
import java.io.IOException;

/** The one upload that can run. It goes on when its screen is closed. Main thread, except where noted. */
final class FaceUpload {

    enum Phase { IDLE, PREPARING, TOO_LARGE, SENDING, DONE, FAILED }

    static Phase phase = Phase.IDLE;
    static String key;
    static int percent;
    static String message = "";
    static Runnable listener;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private FaceUpload() {
    }

    static boolean isRunning() {
        return phase == Phase.PREPARING || phase == Phase.SENDING;
    }

    static void clear() {
        if (!isRunning()) {
            phase = Phase.IDLE;
            key = null;
        }
    }

    /** @param anySize also if it is larger than what is known to work */
    static void start(App app, String face, boolean anySize) {
        if (isRunning()) {
            return;
        }
        key = face;
        percent = 0;
        set(Phase.PREPARING, "Preparing the face");
        App.NET.execute(() -> {
            try {
                File f = new FaceStore(app).file(face);
                if (!anySize && f.length() > FaceDesign.KNOWN_SIZE) {
                    post(Phase.TOO_LARGE, "This face has " + f.length() / 1024 + " KB. The largest one known to work on your "
                            + "watch has " + FaceDesign.KNOWN_SIZE / 1024 + " KB, so the watch may refuse it and show one of its own.");
                    return;
                }
                verify(app.client(), f);
                post(Phase.PREPARING, "Switching the watch to update mode");
                App.IO.execute(() -> send(app, f)); // after whatever is being said to the watch right now
            } catch (Exception e) {
                Log.w("FaceUpload", "not sent", e);
                post(Phase.FAILED, reason(e));
            }
        });
    }

    private static String reason(Exception e) {
        return e.getMessage() == null ? "That didn't work" : e.getMessage();
    }

    private static void send(App app, File f) {
        try {
            new DfuUploader().upload(app, app.client(), Prefs.mac(app), f, new DfuUploader.Progress() {
                @Override
                public void onProgress(int p) {
                    percent = p;
                    set(Phase.SENDING, p < 100 ? "Keep the watch next to the phone" : "The watch is checking the face");
                }

                @Override
                public void onDone() {
                    // Whether the watch likes the face only shows on the watch: it always reports face number 0.
                    percent = 100;
                    new FaceStore(app).setOnWatch(key);
                    set(Phase.DONE, "The watch restarts and then shows it");
                }

                @Override
                public void onError(String reason) {
                    set(Phase.FAILED, reason);
                }
            });
        } catch (Exception e) {
            Log.w("FaceUpload", "not sent", e);
            post(Phase.FAILED, reason(e));
        }
    }

    private static void post(Phase p, String text) {
        MAIN.post(() -> set(p, text));
    }

    private static void set(Phase p, String text) {
        phase = p;
        message = text;
        if (listener != null) {
            listener.run();
        }
    }

    /** The face is complete and made for this watch's screen. Background. */
    private static void verify(WatchClient client, File f) throws IOException {
        FaceFile face = FaceFile.read(f);
        Shape s = readShape(client);
        if (face.background.width != s.width() || face.background.height != s.height()) {
            throw new IOException("This face is made for a " + face.background.width + " × " + face.background.height
                    + " screen, your watch has " + s.width() + " × " + s.height());
        }
    }

    /** As in a/e/c.java, class z: newer watches report their screen, older ones a number from a list. */
    private static Shape readShape(WatchClient client) throws IOException {
        WatchInfo info = client.getInfo();
        if (info != null && info.lcdShape()) {
            byte[] b = client.request(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_LCD_SHAPE, null,
                    WatchCommands.CMD_SYSTEM, WatchCommands.KEY_LCD_SHAPE_RESP, 10000);
            if (b.length < 7) {
                throw new IOException("Unexpected screen size reply");
            }
            int width = WatchCommands.be16(b, 2);
            return b[1] != 0 ? Shape.createCircle(width)
                    : Shape.createRectangle(width, WatchCommands.be16(b, 4), b[6] & 0xFF);
        }
        // {product 2, serial 2, face number 2 (0 even with a face installed), version 2, screen, tool version 2}
        byte[] b = client.request(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_DIAL_INFO, null,
                WatchCommands.CMD_SYSTEM, WatchCommands.KEY_DIAL_INFO_RESP, 10000);
        Shape s = b.length < 11 ? null : Shape.createFromLcd(b[8] & 0xFF);
        if (s == null) {
            throw new IOException("Unknown watch screen");
        }
        return s;
    }
}
