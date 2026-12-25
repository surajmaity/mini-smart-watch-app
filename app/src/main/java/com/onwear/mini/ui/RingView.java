package com.onwear.mini.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.View;

import com.onwear.mini.R;

/** Progress as rings inside each other that get lighter towards their glowing ends. Past the goal they go round again. */
final class RingView extends View {

    /** Steps, distance, energy, from the outside in. */
    static final int[] COLORS = {R.color.coral, R.color.distance, R.color.energy};
    private static final int[] DEEP = {R.color.coral_deep, R.color.distance_deep, R.color.energy_deep};
    private static final int[] LIGHT = {R.color.coral_light, R.color.distance_light, R.color.energy_light};
    private static final float THICK = 0.054f;
    private static final float GLOW = 1.25f;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint[] arc = new Paint[COLORS.length];
    private final Paint[] glow = new Paint[COLORS.length];
    private final Paint[] tip = new Paint[COLORS.length];
    private final int[] tracks = new int[COLORS.length];
    private final float[] shown = new float[COLORS.length];

    RingView(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < COLORS.length; i++) {
            tracks[i] = c.getColor(COLORS[i]) & 0xFFFFFF | 0x24000000;
            arc[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            arc[i].setStyle(Paint.Style.STROKE);
            arc[i].setStrokeCap(Paint.Cap.ROUND);
            glow[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            tip[i] = new Paint(arc[i]);
            tip[i].setColor(c.getColor(LIGHT[i]));
        }
    }

    /** The width of the empty middle, for a view as wide as {@code size}. */
    static float hole(float size) {
        return size - 2 * size * THICK * (0.5f + inset(COLORS.length - 1));
    }

    /** From the edge of the view to the middle of a ring, in ring widths; the first bit is room for the glow. */
    private static float inset(int ring) {
        return 1.3f + ring * 1.36f;
    }

    /** @param fraction of the goal, more than 1 past it */
    void set(int ring, float fraction) {
        if (shown[ring] != fraction) {
            shown[ring] = fraction;
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float thick = w * THICK;
        float middle = w / 2f;
        track.setStrokeWidth(thick);
        shadow.setShader(new RadialGradient(0, 0, thick * 1.1f, new int[]{0x90000000, 0x90000000, 0}, new float[]{0, 0.4f, 1},
                Shader.TileMode.CLAMP));
        for (int i = 0; i < COLORS.length; i++) {
            int deep = getContext().getColor(DEEP[i]);
            int light = getContext().getColor(LIGHT[i]);
            SweepGradient s = new SweepGradient(middle, middle, new int[]{deep, getContext().getColor(COLORS[i]), light, light},
                    new float[]{0, 0.5f, 0.95f, 1});
            Matrix m = new Matrix(); // the seam goes before the round start
            m.setRotate((float) -Math.toDegrees(Math.asin(thick * 0.55f / radius(i))), middle, middle);
            s.setLocalMatrix(m);
            arc[i].setShader(s);
            arc[i].setStrokeWidth(thick);
            tip[i].setStrokeWidth(thick);
            glow[i].setShader(new RadialGradient(0, 0, thick * GLOW, new int[]{light & 0xFFFFFF | 0x60000000,
                    light & 0xFFFFFF | 0x22000000, light & 0xFFFFFF}, new float[]{0.3f, 0.6f, 1}, Shader.TileMode.CLAMP));
        }
    }

    private float radius(int ring) {
        return getWidth() * (0.5f - THICK * inset(ring));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float middle = getWidth() / 2f;
        float thick = getWidth() * THICK;
        for (int i = 0; i < shown.length; i++) {
            float r = radius(i);
            track.setColor(tracks[i]);
            canvas.drawCircle(middle, middle, r, track);
            if (shown[i] <= 0) {
                continue;
            }
            float sweep = Math.min(1, shown[i]) * 360;
            canvas.save();
            canvas.rotate(-90 + Math.max(0, shown[i] - 1) * 360, middle, middle);
            canvas.drawArc(middle - r, middle - r, middle + r, middle + r, 0, sweep, false, arc[i]);
            canvas.rotate(sweep, middle, middle);
            canvas.translate(middle + r, middle); // the end of the ring; ahead is down
            canvas.drawCircle(0, 0, thick * GLOW, glow[i]);
            if (sweep > 345) { // the end lies on top of the start, with a shadow ahead of it
                canvas.save();
                canvas.clipRect(-thick / 2, 0, thick / 2, thick * 2);
                canvas.drawCircle(0, 0, thick * 1.1f, shadow);
                canvas.restore();
                canvas.drawArc(-2 * r, -r, 0, r, -9, 9, false, tip[i]);
            }
            canvas.restore();
        }
    }
}
