package com.onwear.mini.data;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;
import java.util.Locale;

/** Everything the app remembers besides health history. */
public final class Prefs {

    private static final String NAME = "mini_onwear";

    private Prefs() {
    }

    public static SharedPreferences p(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static String mac(Context c) {
        return p(c).getString("mac", null);
    }

    /** The watch that accepted us; null forgets it. */
    public static void setWatch(Context c, String mac, String name) {
        p(c).edit().putString("mac", mac).putString("watchName", name).apply();
    }

    public static String watchName(Context c) {
        return p(c).getString("watchName", "Your watch");
    }

    public static String identity(Context c) {
        return p(c).getString("identity", "123456789");
    }

    public static boolean stayConnected(Context c) {
        return p(c).getBoolean("stayConnected", false);
    }

    public static void setStayConnected(Context c, boolean on) {
        p(c).edit().putBoolean("stayConnected", on).apply();
    }

    public static int stepGoal(Context c) {
        return p(c).getInt("stepGoal", 8000);
    }

    public static int kmGoal(Context c) {
        return p(c).getInt("kmGoal", 5);
    }

    public static int kcalGoal(Context c) {
        return p(c).getInt("kcalGoal", 300);
    }

    /** False until the user filled in the profile; the watch then keeps its own defaults. */
    public static boolean hasProfile(Context c) {
        return p(c).contains("birthYear") && p(c).contains("height") && p(c).contains("weight") && p(c).contains("male");
    }

    public static boolean male(Context c) {
        return p(c).getBoolean("male", true);
    }

    public static int birthYear(Context c) {
        return p(c).getInt("birthYear", 1995);
    }

    public static int age(Context c) {
        return Calendar.getInstance().get(Calendar.YEAR) - birthYear(c);
    }

    /** cm */
    public static int height(Context c) {
        return p(c).getInt("height", 170);
    }

    /** kg */
    public static int weight(Context c) {
        return p(c).getInt("weight", 65);
    }

    public static boolean imperial(Context c) {
        return p(c).getBoolean("imperial", Locale.getDefault().getCountry().equals("US"));
    }

    public static boolean fahrenheit(Context c) {
        return p(c).getBoolean("fahrenheit", Locale.getDefault().getCountry().equals("US"));
    }
}
