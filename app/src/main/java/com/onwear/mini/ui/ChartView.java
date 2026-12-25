package com.onwear.mini.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

import com.onwear.mini.R;

import java.util.function.IntConsumer;

/**
 * Bars from {@code low} to {@code high}; NaN leaves a gap. Touching a bar selects it, touching it again lets go.
 * Amounts (steps, sleep) start at zero, ranges (heart rate) float.
 */
final class ChartView extends View {

    private final Paint grid = new Paint();
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint goalLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] low;
    private final float[] high;
    private final String[] labels;
    private final boolean fromZero;
    private final float bottom;
    private final float top;
    private final float step;
    private final float goal;
    private final String[] scale;
    private final float scaleWidth;
    private final IntConsumer onSelect;
    private int selected = -1;
    private int before = -1;
    private float grown = 1;
    private float downX;
    private float downY;
    private boolean dragging;
    private int touched;
    private final Runnable rest = () -> select(touched);

    /** @param labels one per bar, null where nothing should be written below it */
    ChartView(Context c, float[] low, float[] high, String[] labels, boolean fromZero, float goal, IntConsumer onSelect) {
        super(c);
        this.low = low;
        this.high = high;
        this.labels = labels;
        this.fromZero = fromZero;
        this.goal = goal;
        this.onSelect = onSelect;
        float min = Float.MAX_VALUE;
        float max = 0;
        for (int i = 0; i < high.length; i++) {
            if (!Float.isNaN(high[i])) {
                min = Math.min(min, low[i]);
                max = Math.max(max, high[i]);
            }
        }
        max = Math.max(max, goal);
        step = step(fromZero ? max : Math.max(10, max - min));
        bottom = fromZero || min == Float.MAX_VALUE ? 0 : (float) Math.floor(min / step) * step;
        top = Math.max(bottom + step, (float) Math.ceil(max / step) * step);

        grid.setStrokeWidth(Math.max(1, Ui.dp(c, 0.5f)));
        words.setTextSize(Ui.sp(c, 12));
        words.setFontFeatureSettings("tnum");
        goalLine.setColor(c.getColor(R.color.muted));
        goalLine.setStyle(Paint.Style.STROKE);
        goalLine.setStrokeWidth(Ui.dp(c, 1));
        goalLine.setPathEffect(new DashPathEffect(new float[]{Ui.dp(c, 3), Ui.dp(c, 4)}, 0));
        scale = new String[Math.round((top - bottom) / step) + 1];
        float widest = goal > 0 ? words.measureText("Goal") : 0;
        for (int i = 0; i < scale.length; i++) {
            scale[i] = Ui.count(Math.round(bottom + i * step));
            widest = Math.max(widest, words.measureText(scale[i]));
        }
        scaleWidth = widest + Ui.dp(c, 12);
    }

    /** Lets the bars rise once when the chart appears. */
    void grow() {
        ValueAnimator a = ValueAnimator.ofFloat(0, 1);
        a.setDuration(500);
        a.setInterpolator(new DecelerateInterpolator(2));
        a.addUpdateListener(v -> {
            grown = (float) v.getAnimatedValue();
            invalidate();
        });
        a.start();
    }

    /** A round distance between grid lines, for three or four of them. */
    private static float step(float range) {
        float raw = Math.max(1, range / 4);
        float power = (float) Math.pow(10, Math.floor(Math.log10(raw)));
        for (float f : new float[]{1, 2, 5}) {
            if (raw <= f * power) {
                return f * power;
            }
        }
        return 10 * power;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        bar.setShader(new LinearGradient(0, y(top), 0, y(bottom), getContext().getColor(R.color.coral_light),
                getContext().getColor(R.color.coral_deep), Shader.TileMode.CLAMP));
    }

    private float y(float v) {
        float above = words.getTextSize() / 2; // half of the topmost number
        return above + (getHeight() - above - words.getTextSize() * 2) * (1 - (v - bottom) / (top - bottom));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Context c = getContext();
        float right = getWidth() - scaleWidth;
        float middle = words.getTextSize() * 0.36f; // from the middle of a digit to its baseline
        words.setColor(c.getColor(R.color.muted));
        words.setTextAlign(Paint.Align.RIGHT);
        grid.setColor(c.getColor(R.color.line));
        for (int i = 0; i < scale.length; i++) {
            float y = y(bottom + i * step);
            canvas.drawLine(0, y, right, y, grid);
            if (goal <= 0 || Math.abs(y - y(goal)) > words.getTextSize() * 1.2f) {
                canvas.drawText(scale[i], getWidth(), y + middle, words);
            }
        }
        float slot = right / high.length;
        float half = Math.min(Ui.dp(c, 18), slot * 0.62f) / 2;
        if (selected >= 0) {
            grid.setColor(c.getColor(R.color.outline));
            canvas.drawLine(slot * (selected + 0.5f), 0, slot * (selected + 0.5f), y(bottom), grid);
        }
        canvas.save();
        if (fromZero) {
            canvas.clipRect(0, 0, right, y(bottom)); // cuts off the round lower ends
        }
        for (int i = 0; i < high.length; i++) {
            if (Float.isNaN(high[i]) || high[i] <= 0) {
                continue;
            }
            float x = slot * (i + 0.5f);
            float y1 = y(bottom + (high[i] - bottom) * grown);
            float y2 = y(bottom + (low[i] - bottom) * grown);
            if (fromZero) {
                y1 = Math.min(y1, y2 - Ui.dp(c, 2));
                y2 += half;
            } else if (y2 - y1 < 2 * half) { // a single value is a dot
                y1 = (y1 + y2) / 2 - half;
                y2 = y1 + 2 * half;
            }
            bar.setAlpha(selected < 0 || selected == i ? 255 : 90);
            canvas.drawRoundRect(x - half, y1, x + half, y2, half, half, bar);
        }
        canvas.restore();
        boolean narrow = slot < Ui.dp(c, 20);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] != null) {
                words.setColor(c.getColor(i == selected ? R.color.text : R.color.muted));
                words.setTextAlign(i == 0 && narrow ? Paint.Align.LEFT : Paint.Align.CENTER);
                canvas.drawText(labels[i], i == 0 && narrow ? 0 : slot * (i + 0.5f), getHeight() - words.descent(), words);
            }
        }
        if (goal > 0) {
            canvas.drawLine(0, y(goal), right, y(goal), goalLine);
            words.setColor(c.getColor(R.color.text));
            words.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("Goal", getWidth(), y(goal) + middle, words);
        }
    }

    private void select(int i) {
        if (i != selected) {
            selected = i;
            if (i >= 0) {
                Ui.tick(this);
            }
            onSelect.accept(i < 0 || Float.isNaN(high[i]) ? -1 : i);
            invalidate();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int i = (int) (e.getX() / ((getWidth() - scaleWidth) / high.length));
        touched = Math.max(0, Math.min(high.length - 1, i));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                dragging = false;
                before = selected;
                postDelayed(rest, ViewConfiguration.getTapTimeout()); // not yet, it may be the start of scrolling
                break;
            case MotionEvent.ACTION_MOVE:
                float across = Math.abs(e.getX() - downX);
                if (!dragging && across > ViewConfiguration.get(getContext()).getScaledTouchSlop()
                        && across > Math.abs(e.getY() - downY)) {
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true); // up and down still scrolls the page
                }
                if (dragging) {
                    removeCallbacks(rest);
                    select(touched);
                }
                break;
            case MotionEvent.ACTION_UP:
                removeCallbacks(rest);
                select(!dragging && touched == before ? -1 : touched);
                performClick();
                break;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(rest);
                select(before); // the page scrolls instead
                break;
            default:
                break;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
