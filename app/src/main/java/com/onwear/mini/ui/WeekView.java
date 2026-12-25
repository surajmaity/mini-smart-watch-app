package com.onwear.mini.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.format.DateUtils;
import android.view.View;

import com.onwear.mini.R;

/** Seven days as columns, the last one today. Days that reached the goal are brighter. */
final class WeekView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint today = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String[] names = new String[7];
    private final int[] counts = new int[7];
    private final float height;
    private int goal = 1;

    WeekView(Context c) {
        super(c);
        height = Ui.dp(c, 76);
        words.setTextSize(Ui.sp(c, 12));
        words.setTextAlign(Paint.Align.CENTER);
        today.setShader(new LinearGradient(0, 0, 0, height, c.getColor(R.color.coral_light), c.getColor(R.color.coral),
                Shader.TileMode.CLAMP));
    }

    /** @param days steps first in each */
    void set(int[][] days, int goal) {
        this.goal = goal;
        for (int i = 0; i < 7; i++) {
            counts[i] = days[i][0];
            names[i] = DateUtils.formatDateTime(getContext(), MainActivity.day(i - 6),
                    DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_WEEKDAY);
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round(height + Ui.dp(getContext(), 8) + words.getFontSpacing()));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Context c = getContext();
        int most = goal;
        for (int n : counts) {
            most = Math.max(most, n);
        }
        float half = Ui.dp(c, 6);
        float slot = getWidth() / 7f;
        for (int i = 0; i < 7 && names[i] != null; i++) {
            float x = slot * (i + 0.5f);
            paint.setColor(c.getColor(R.color.coral_tint));
            canvas.drawRoundRect(x - half, 0, x + half, height, half, half, paint);
            if (counts[i] > 0) {
                paint.setColor(c.getColor(counts[i] >= goal ? R.color.coral : R.color.coral_mid));
                canvas.drawRoundRect(x - half, height - Math.max(2 * half, height * counts[i] / most), x + half, height, half, half,
                        i == 6 ? today : paint);
            }
            words.setColor(c.getColor(i == 6 ? R.color.text : R.color.muted));
            canvas.drawText(names[i], x, getHeight() - words.descent(), words);
        }
    }
}
