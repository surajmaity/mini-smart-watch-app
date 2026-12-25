package com.onwear.mini.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import com.onwear.mini.R;
import com.onwear.mini.health.Sample;

import java.util.List;

/** The course of a value as a small line, without axes. Needs at least two samples. */
final class SparkView extends View {

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private final Path area = new Path();
    private final List<Sample> samples;
    private final float pad;
    private float lastX;
    private float lastY;

    SparkView(Context c, List<Sample> samples) {
        super(c);
        this.samples = samples;
        pad = Ui.dp(c, 3);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(Ui.dp(c, 2));
        stroke.setColor(c.getColor(R.color.coral));
        dot.setColor(c.getColor(R.color.coral_light));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float min = Float.MAX_VALUE;
        float max = 0;
        for (Sample s : samples) {
            min = Math.min(min, s.v1);
            max = Math.max(max, s.v1);
        }
        long start = samples.get(0).time;
        long length = Math.max(1, samples.get(samples.size() - 1).time - start);
        float range = Math.max(4, max - min);
        float left = stroke.getStrokeWidth() / 2;
        line.reset();
        for (Sample s : samples) {
            lastX = left + (w - left - pad) * (s.time - start) / length;
            lastY = pad + (h - 2 * pad) * (1 - (s.v1 - min) / range);
            if (line.isEmpty()) {
                line.moveTo(lastX, lastY);
            } else {
                line.lineTo(lastX, lastY);
            }
        }
        area.set(line);
        area.lineTo(lastX, h);
        area.lineTo(left, h);
        area.close();
        int coral = getContext().getColor(R.color.coral);
        fill.setShader(new LinearGradient(0, 0, 0, h, coral & 0x50FFFFFF, coral & 0x00FFFFFF, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawPath(area, fill);
        canvas.drawPath(line, stroke);
        canvas.drawCircle(lastX, lastY, pad, dot);
    }
}
