package com.onwear.mini.ui;

import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.onwear.mini.R;
import com.onwear.mini.net.Weather;

import java.util.List;

/** Picks the city whose weather the watch shows. */
public class WeatherActivity extends Page {

    private EditText input;
    private List<Weather.City> results;
    private String query = "";
    private boolean searching;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("Weather");
    }

    @Override
    protected void build() {
        String city = Weather.city(this);
        if (city != null) {
            LinearLayout card = Ui.card(body);
            Ui.row(card, city, Weather.summary(this), "", null);
            Ui.row(card, "Turn weather off", null, "", v -> {
                Weather.setCity(this, null);
                rebuild();
            });
        }
        Ui.section(body, city == null ? "City" : "Change city");
        input = new EditText(this);
        input.setSingleLine();
        input.setTextSize(16);
        input.setText(query);
        input.setSelection(query.length());
        input.setHint("Kolkata");
        input.setHintTextColor(getColor(R.color.muted));
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
        input.setBackground(Ui.rounded(this, R.color.tile, 24, false));
        input.setOnEditorActionListener((v, action, event) -> {
            search();
            return true;
        });
        body.addView(input, Ui.size(Ui.MATCH, Ui.dp(this, 56)));
        Ui.margins(input, 0, 0, 0, 4);
        Ui.button(body, searching ? "Searching…" : "Search", city == null, v -> search());
        if (results != null && results.isEmpty()) {
            Ui.note(body, "No city with that name.");
        } else if (results != null) {
            LinearLayout card = Ui.card(body);
            for (Weather.City c : results) {
                Ui.row(card, c.name, c.region, "", v -> {
                    Weather.setCity(this, c);
                    results = null;
                    query = "";
                    net(() -> Weather.send(this, client), client.isReady() ? "Weather sent to the watch" : null);
                    runOnUiThread(() -> app.updateWeather());
                });
            }
        }
        Ui.note(body, "The forecast comes from Open-Meteo, updated every hour while the watch is connected. "
                + "Your phone's location is not used.");
    }

    private void search() {
        String name = input.getText().toString().trim();
        if (name.isEmpty() || searching) {
            return;
        }
        query = name;
        searching = true;
        rebuild();
        net(() -> {
            try {
                List<Weather.City> found = Weather.search(name);
                runOnUiThread(() -> results = found);
            } finally {
                runOnUiThread(() -> searching = false);
            }
        }, null);
    }
}
