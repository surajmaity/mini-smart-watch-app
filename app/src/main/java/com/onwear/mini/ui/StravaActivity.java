package com.onwear.mini.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;

import com.onwear.mini.R;
import com.onwear.mini.net.Strava;

/** Connects the user's own Strava API application. */
public class StravaActivity extends Page {

    private boolean busy;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("Strava");
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        Uri uri = intent.getData();
        if (uri == null) {
            return;
        }
        intent.setData(null);
        busy = true;
        net(() -> {
            try {
                Strava.finish(this, uri);
            } finally {
                busy = false;
            }
        }, "Strava connected");
    }

    @Override
    protected void build() {
        if (busy) {
            Ui.note(body, "Connecting to Strava…");
            return;
        }
        if (Strava.isConnected(this)) {
            Ui.note(body, "Connected. Open a workout and tap “Send to Strava”.");
            Ui.button(body, "Disconnect", false, v -> {
                Strava.disconnect(this);
                rebuild();
            });
            return;
        }
        Ui.note(body, "Strava needs your own free API key:\n\n1. Open strava.com/\u2060settings/\u2060api and create an application.\n"
                + "2. Enter “localhost” as Authorization Callback Domain.\n3. Copy the Client ID and Client Secret here.");
        Ui.button(body, "Open Strava's API page", false, v -> view(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.strava.com/settings/api"))));
        EditText id = field("Client ID", Strava.clientId(this));
        id.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText secret = field("Client secret", "");
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secret.setTypeface(id.getTypeface()); // passwords default to monospace
        Ui.button(body, "Connect", true, v -> {
            String i = id.getText().toString().trim();
            String s = secret.getText().toString().trim();
            if (i.isEmpty() || s.isEmpty()) {
                toast("Enter both the client ID and the client secret");
                return;
            }
            view(Strava.authorize(this, i, s));
        });
        Ui.note(body, "The key stays on this phone and is only sent to Strava.");
    }

    private EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setSingleLine();
        e.setTextSize(16);
        e.setHint(hint);
        e.setText(value);
        e.setHintTextColor(getColor(R.color.muted));
        e.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
        e.setBackground(Ui.rounded(this, R.color.tile, 24, false));
        body.addView(e, Ui.size(Ui.MATCH, Ui.dp(this, 56)));
        Ui.margins(e, 0, 4, 0, 6);
        return e;
    }

    private void view(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            toast("No browser on this phone");
        }
    }

    @Override
    public void onState(com.onwear.mini.ble.WatchClient.State state, String detail) {
        // Nothing here depends on the watch, and rebuilding would clear the fields.
    }
}
