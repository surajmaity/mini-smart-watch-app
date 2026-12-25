package com.onwear.mini.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import com.onwear.mini.R;
import com.onwear.mini.health.Sample;

import java.util.List;

/** One night: three lanes, awake on top, deep sleep at the bottom. */
final class SleepView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Sample> night;
    private final boolean small;

    /** @param small without lanes and times, for a tile */
    SleepView(Context c, List<Sample> night, boolean small) {
        super(c);
        this.small = small;
        this.night = night;
        paint.setTextSize(Ui.sp(c, 12));
    }

    static int color(int status) {
        return status == Sample.DEEP ? R.color.coral : status == Sample.LIGHT ? R.color.coral_mid : R.color.muted;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (night.isEmpty()) {
            return;
        }
        Context c = getContext();
        Sample first = night.get(0);
        long start = first.time - (long) (first.v2 * 60000);
        long end = night.get(night.size() - 1).time;
        float perMs = getWidth() / (float) Math.max(1, end - start);
        float lane = (getHeight() - (small ? 0 : paint.getTextSize() * 2)) / 3f;
        float gap = Ui.dp(c, small ? 2 : 6);
        float round = Ui.dp(c, small ? 2 : 6);
        paint.setColor(c.getColor(R.color.tile));
        for (int i = 0; i < 3 && !small; i++) {
            canvas.drawRoundRect(0, lane * i + gap, getWidth(), lane * (i + 1), round, round, paint);
        }
        for (int i = 0; i < night.size(); i++) {
            // Neighbours of the same stage are one block.
            Sample s = night.get(i);
            int status = (int) s.v1;
            float x1 = Math.max(0, (s.time - start) * perMs - s.v2 * 60000 * perMs);
            while (i + 1 < night.size() && (int) night.get(i + 1).v1 == status) {
                i++;
            }
            float x2 = Math.max((night.get(i).time - start) * perMs, x1 + Ui.dp(c, 2));
            float y = status == Sample.DEEP ? lane * 2 : status == Sample.LIGHT ? lane : 0;
            paint.setColor(c.getColor(color(status)));
            float r = Math.min(round, (x2 - x1) / 2);
            canvas.drawRoundRect(x1, y + gap, x2, y + lane, r, r, paint);
        }
        if (small) {
            return;
        }
        paint.setColor(c.getColor(R.color.muted));
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(Ui.time(c, start), 0, getHeight() - Ui.dp(c, 4), paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(Ui.time(c, end), getWidth(), getHeight() - Ui.dp(c, 4), paint);
    }
}
