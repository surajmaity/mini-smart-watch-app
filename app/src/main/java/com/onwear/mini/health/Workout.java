package com.onwear.mini.health;

import java.util.ArrayList;
import java.util.List;

/** A workout recorded on the watch. */
public final class Workout {

    public static final class Part {
        public int seconds;
        public int steps;
        public float km;
        public float kcal;
        public int bpm;
    }

    public long start;
    /** HTSmart sport type; the name only depends on the group, see {@link #name}. */
    public int sport;
    public int seconds;
    public float km;
    public float kcal;
    public int steps;
    public boolean onStrava;
    public List<Part> parts = new ArrayList<>();

    /** Names of the SPORT_* constants in com.htsmart.wristband2.bean.data.SportData. */
    public String name() {
        switch (sport) {
            case 1: return "Cycling";
            case 5: return "Outdoor run";
            case 9: return "Treadmill";
            case 13: return "Walk";
            case 17: return "Climbing";
            case 21: return "Basketball";
            case 25: return "Swimming";
            case 29: return "Badminton";
            case 33: return "Football";
            case 37: return "Elliptical";
            case 41: return "Yoga";
            case 45: return "Table tennis";
            case 49: return "Jump rope";
            case 53: return "Rowing";
            case 57:
            case 61:
            case 97: return "Indoor cycling";
            case 65:
            case 85: return "Free workout";
            case 69: return "Tennis";
            case 73: return "Baseball";
            case 77: return "Rugby";
            case 81: return "Cricket";
            case 89: return "Strength training";
            case 93: return "Indoor walk";
            case 101: return "Dumbbells";
            case 105: return "Dance";
            case 109: return "Hula hoop";
            case 113: return "Golf";
            case 117: return "Long jump";
            case 121: return "Sit-ups";
            case 125: return "Volleyball";
            case 173: return "Pilates";
            case 213: return "Bowling";
            case 341: return "Snowboarding";
            default: return "Workout";
        }
    }

    /** Strava's sport_type for this workout. */
    public String stravaType() {
        switch (sport) {
            case 1:
            case 57:
            case 61:
            case 97: return "Ride";
            case 5:
            case 9: return "Run";
            case 13:
            case 93: return "Walk";
            case 17: return "Hike";
            case 25: return "Swim";
            case 29: return "Badminton";
            case 33: return "Soccer";
            case 37: return "Elliptical";
            case 41: return "Yoga";
            case 45: return "TableTennis";
            case 53: return "Rowing";
            case 89:
            case 101: return "WeightTraining";
            case 69: return "Tennis";
            case 113: return "Golf";
            case 125: return "Volleyball";
            case 173: return "Pilates";
            case 341: return "Snowboard";
            default: return "Workout";
        }
    }

    public int averageBpm() {
        int sum = 0;
        int n = 0;
        for (Part p : parts) {
            if (p.bpm > 0) {
                sum += p.bpm;
                n++;
            }
        }
        return n == 0 ? 0 : Math.round((float) sum / n);
    }
}
