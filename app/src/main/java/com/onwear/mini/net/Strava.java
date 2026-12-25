package com.onwear.mini.net;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.onwear.mini.data.Db;
import com.onwear.mini.data.Prefs;
import com.onwear.mini.health.Workout;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Uploads workouts with the user's own Strava API application. */
public final class Strava {

    /** Strava always accepts "localhost" as callback domain. */
    private static final String REDIRECT = "onwearmini://localhost/strava";

    private Strava() {
    }

    public static boolean isConnected(Context c) {
        return Prefs.p(c).contains("stravaRefresh");
    }

    public static String clientId(Context c) {
        return Prefs.p(c).getString("stravaId", "");
    }

    /** The page where the user allows access; Strava then returns to the app. */
    public static Intent authorize(Context c, String id, String secret) {
        String state = UUID.randomUUID().toString();
        Prefs.p(c).edit().putString("stravaId", id).putString("stravaSecret", secret)
                .putString("stravaState", state).apply();
        return new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.strava.com/oauth/mobile/authorize").buildUpon()
                .appendQueryParameter("client_id", id)
                .appendQueryParameter("redirect_uri", REDIRECT)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("approval_prompt", "auto")
                .appendQueryParameter("scope", "activity:write")
                .appendQueryParameter("state", state)
                .build());
    }

    /** Finishes the sign-in. Blocking. */
    public static void finish(Context c, Uri callback) throws Exception {
        String state = Prefs.p(c).getString("stravaState", null);
        Prefs.p(c).edit().remove("stravaState").apply();
        if (state == null || !state.equals(callback.getQueryParameter("state"))) {
            throw new Exception("This sign-in was not started here. Try again.");
        }
        String code = callback.getQueryParameter("code");
        String scope = callback.getQueryParameter("scope");
        if (code == null) {
            throw new Exception("Strava access was not allowed");
        }
        if (scope == null || !scope.contains("activity:write")) {
            throw new Exception("Allow uploading activities on the Strava page");
        }
        token(c, "authorization_code", "code", code);
    }

    public static void disconnect(Context c) {
        Prefs.p(c).edit().remove("stravaRefresh").remove("stravaAccess").remove("stravaExpires")
                .remove("stravaSecret").apply();
    }

    /** Blocking. */
    public static void upload(Context c, Workout w) throws Exception {
        String access = Prefs.p(c).getString("stravaAccess", "");
        if (System.currentTimeMillis() / 1000 > Prefs.p(c).getLong("stravaExpires", 0) - 60) {
            access = token(c, "refresh_token", "refresh_token", Prefs.p(c).getString("stravaRefresh", ""));
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("name", w.name());
        form.put("sport_type", w.stravaType());
        form.put("start_date_local", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(new Date(w.start)));
        form.put("elapsed_time", "" + w.seconds);
        if (w.km > 0) {
            form.put("distance", "" + Math.round(w.km * 1000));
        }
        int bpm = w.averageBpm();
        form.put("description", Math.round(w.kcal) + " kcal" + (bpm > 0 ? ", average heart rate " + bpm + " bpm" : ""));
        Http.json("https://www.strava.com/api/v3/activities", form, access);
        Db.get(c).markOnStrava(w.start);
    }

    private static String token(Context c, String grant, String key, String value) throws Exception {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", clientId(c));
        form.put("client_secret", Prefs.p(c).getString("stravaSecret", ""));
        form.put("grant_type", grant);
        form.put(key, value);
        JSONObject r = Http.json("https://www.strava.com/oauth/token", form, null);
        Prefs.p(c).edit().putString("stravaAccess", r.getString("access_token"))
                .putString("stravaRefresh", r.getString("refresh_token"))
                .putLong("stravaExpires", r.getLong("expires_at")).apply();
        return r.getString("access_token");
    }
}
