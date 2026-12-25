package com.onwear.mini.ui;

import android.app.Activity;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.ble.WatchClient;

/** A scrolling screen with a back arrow. It is rebuilt from {@link #build} whenever something changes. */
public abstract class Page extends Activity implements WatchClient.Listener {

    interface Job {
        void run() throws Exception;
    }

    protected App app;
    protected WatchClient client;
    protected LinearLayout body;
    protected LinearLayout header;
    private TextView titleView;

    protected abstract void build();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = App.get(this);
        client = app.client();
        LinearLayout root = Ui.column(this);
        header = Ui.line(this);
        header.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        header.addView(Ui.icon(this, R.drawable.ic_back, "Back", v -> onBackPressed()));
        titleView = Ui.title(this, "", 20);
        titleView.setAccessibilityHeading(true);
        header.addView(titleView, Ui.share());
        Ui.margins(titleView, 4, 0, 0, 0);
        root.addView(header, Ui.size(Ui.MATCH, Ui.WRAP));
        Scroll scroll = new Scroll(this);
        body = scroll.body;
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        Ui.edgeToEdge(this, root, body);
        setContentView(root);
    }

    protected void title(String title) {
        setTitle(title);
        titleView.setText(title);
    }

    @Override
    protected void onStart() {
        super.onStart();
        client.addListener(this);
        rebuild();
    }

    @Override
    protected void onStop() {
        client.removeListener(this);
        super.onStop();
    }

    protected final void rebuild() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        body.removeAllViews();
        build();
    }

    /** Shows why a screen that needs the watch is empty. Returns true if it can go on. */
    protected boolean needWatch() {
        if (client.isReady() && client.getInfo() != null) {
            return true;
        }
        Ui.empty(body, R.drawable.ic_watch, "Watch not connected", "Connect your watch to change this.");
        return false;
    }

    /** Talks to the watch in the background, then rebuilds the screen. */
    protected void watch(Job job, String done) {
        App.IO.execute(() -> finishJob(job, done));
    }

    /** Uses the internet or files in the background, then rebuilds the screen. */
    protected void net(Job job, String done) {
        App.NET.execute(() -> finishJob(job, done));
    }

    private void finishJob(Job job, String done) {
        String message = done;
        try {
            job.run();
        } catch (Exception e) {
            android.util.Log.w("Page", "action failed", e);
            message = e.getMessage() == null ? "That didn't work" : e.getMessage();
        }
        String m = message;
        runOnUiThread(() -> {
            if (m != null) {
                toast(m);
            }
            rebuild();
        });
    }

    protected void toast(String message) {
        Toast.makeText(app, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        rebuild();
    }

    @Override
    public void onPacket(int cmd, int key, byte[] data) {
    }
}
