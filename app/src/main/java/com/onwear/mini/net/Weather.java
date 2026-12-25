package com.onwear.mini.net;

import android.content.Context;

import com.onwear.mini.ble.Watch;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.ble.WatchCommands;
import com.onwear.mini.ble.WatchCommands.Forecast;
import com.onwear.mini.ble.WatchInfo;
import com.onwear.mini.data.Prefs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Forecast of one city the user picked, from Open-Meteo (no account, no phone location). Blocking. */
public final class Weather {

    public static final class City {
        public final String name;
        public final String region;
        public final double latitude;
        public final double longitude;

        City(String name, String region, double latitude, double longitude) {
            this.name = name;
            this.region = region;
            this.latitude = latitude;
            this.longitude = longitude;
        }
    }

    private Weather() {
    }

    public static boolean hasCity(Context c) {
        return Prefs.p(c).contains("city");
    }

    public static String city(Context c) {
        return Prefs.p(c).getString("city", null);
    }

    /** The last forecast as text, for example "24°, clear". */
    public static String summary(Context c) {
        return Prefs.p(c).getString("weatherText", "");
    }

    public static void setCity(Context c, City city) {
        if (city == null) {
            Prefs.p(c).edit().remove("city").remove("weatherText").apply();
        } else {
            Prefs.p(c).edit().putString("city", city.name).putString("latitude", "" + city.latitude)
                    .putString("longitude", "" + city.longitude).remove("weatherText").apply();
        }
    }

    public static List<City> search(String name) throws Exception {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("name", name);
        q.put("count", "10");
        q.put("language", Locale.getDefault().getLanguage());
        JSONArray results = Http.json("https://geocoding-api.open-meteo.com/v1/search?" + Http.encode(q), null, null)
                .optJSONArray("results");
        List<City> out = new ArrayList<>();
        for (int i = 0; results != null && i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            String region = r.optString("admin1", "");
            String country = r.optString("country", "");
            out.add(new City(r.getString("name"), region + (region.isEmpty() || country.isEmpty() ? "" : ", ") + country,
                    r.getDouble("latitude"), r.getDouble("longitude")));
        }
        return out;
    }

    public static void send(Context c, WatchClient client) throws Exception {
        String city = city(c);
        WatchInfo info = client.getInfo();
        if (city == null || info == null || !info.weather()) {
            return;
        }
        Map<String, String> q = new LinkedHashMap<>();
        q.put("latitude", Prefs.p(c).getString("latitude", "0"));
        q.put("longitude", Prefs.p(c).getString("longitude", "0"));
        q.put("current", "temperature_2m,weather_code");
        q.put("daily", "weather_code,temperature_2m_max,temperature_2m_min");
        q.put("forecast_days", "7");
        q.put("timezone", "auto");
        JSONObject r = Http.json("https://api.open-meteo.com/v1/forecast?" + Http.encode(q), null, null);
        JSONObject current = r.getJSONObject("current");
        int now = (int) Math.round(current.getDouble("temperature_2m"));
        int wmo = current.getInt("weather_code");
        JSONObject daily = r.getJSONObject("daily");
        JSONArray codes = daily.getJSONArray("weather_code");
        List<Forecast> days = new ArrayList<>();
        for (int i = 0; i < codes.length(); i++) {
            days.add(new Forecast((int) Math.round(daily.getJSONArray("temperature_2m_min").getDouble(i)),
                    (int) Math.round(daily.getJSONArray("temperature_2m_max").getDouble(i)), watchCode(codes.getInt(i))));
        }
        Forecast today = new Forecast(days.get(0).low, days.get(0).high, watchCode(wmo));
        int shown = Prefs.fahrenheit(c) ? Math.round(now * 1.8f + 32) : now;
        Prefs.p(c).edit().putString("weatherText", shown + "°, " + text(wmo)).apply();
        if (info.weatherSwitch() && !Watch.function(info, WatchCommands.FUNCTION_WEATHER)) {
            Watch.setFunction(client, WatchCommands.FUNCTION_WEATHER, true);
        }
        client.send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_WEATHER, WatchCommands.weatherPayload(
                city, System.currentTimeMillis(), now, today, days.subList(1, days.size()), info.weatherForecast()));
    }

    /**
     * WMO code to the watch's code: 1 sunny, 2 cloudy, 3 overcast, 4 shower, 5 thunder, 6 light rain,
     * 7 rain, 8 sleet, 9 light snow, 10 snow, 11 sandstorm, 12 fog. Derived from TbSdk.getCode and
     * CRPSdk.getWeatherCode, which translate the same server codes.
     */
    static int watchCode(int wmo) {
        switch (wmo) {
            case 0:
            case 1: return 1;
            case 2: return 2;
            case 3: return 3;
            case 45:
            case 48: return 12;
            case 51:
            case 53:
            case 55:
            case 61: return 6;
            case 63:
            case 65: return 7;
            case 56:
            case 57:
            case 66:
            case 67: return 8;
            case 71:
            case 77:
            case 85: return 9;
            case 73:
            case 75:
            case 86: return 10;
            case 80:
            case 81:
            case 82: return 4;
            case 95:
            case 96:
            case 99: return 5;
            default: return 0;
        }
    }

    private static String text(int wmo) {
        String[] names = {"unknown", "clear", "partly cloudy", "overcast", "showers", "thunderstorm", "light rain",
                "rain", "sleet", "light snow", "snow", "sandstorm", "fog"};
        return names[watchCode(wmo)];
    }
}
