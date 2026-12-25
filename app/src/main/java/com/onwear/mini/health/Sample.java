package com.onwear.mini.health;

/**
 * One value from the watch. {@link #type} is the watch's own data type id.
 *
 * <ul>
 *   <li>STEPS: v1 steps, v2 distance in m, v3 kcal (0 if the watch does not report them)</li>
 *   <li>SLEEP: v1 status (1 deep, 2 light, 3 awake), v2 minutes spent in it, ending at {@link #time}</li>
 *   <li>HEART_RATE: v1 bpm</li>
 *   <li>OXYGEN: v1 percent</li>
 *   <li>BLOOD_PRESSURE: v1 systolic, v2 diastolic</li>
 *   <li>STRESS: v1 0 to 255</li>
 * </ul>
 */
public final class Sample {

    public static final int STEPS = 1;
    public static final int SLEEP = 2;
    public static final int HEART_RATE = 3;
    public static final int OXYGEN = 4;
    public static final int BLOOD_PRESSURE = 5;
    public static final int WORKOUT = 16;
    public static final int STRESS = 18;

    public static final int DEEP = 1;
    public static final int LIGHT = 2;
    public static final int AWAKE = 3;

    public final int type;
    public final long time;
    public final float v1;
    public final float v2;
    public final float v3;

    public Sample(int type, long time, float v1, float v2, float v3) {
        this.type = type;
        this.time = time;
        this.v1 = v1;
        this.v2 = v2;
        this.v3 = v3;
    }
}
