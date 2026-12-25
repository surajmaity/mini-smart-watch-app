package com.onwear.mini.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.onwear.mini.R;

/**
 * A face on the watch's screen. During an upload a line grows around the screen; it glides to each new value by itself,
 * so it stays smooth however seldom or unevenly the progress arrives.
 */
class FaceView extends View {

    /** Nothing around the screen; busy for an unknown time; otherwise 0 to 1. */
    static final float NONE = -1;
    static final float BUSY = -2;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint empty = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF screen = new RectF();
    private final RectF glass = new RectF();
    private final Matrix matrix = new Matrix();
    private final Path around = new Path();
    private final Path part = new Path();
    private final PathMeasure measure = new PathMeasure();
    private final boolean flush;
    private Bitmap picture;
    private BitmapShader shader;
    private ValueAnimator fade;
    private float seen = 1;
    private float target = NONE;
    private float shown;
    private float busy;
    private float spin;
    private long before;

    FaceView(Context c) {
        this(c, false);
    }

    /** @param flush the screen fills the view, for exact alignment; the line is then drawn outside, which the parents must allow */
    FaceView(Context c, boolean flush) {
        super(c);
        this.flush = flush;
        for (Paint p : new Paint[]{edge, track, line, glow}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(c.getColor(R.color.coral));
        }
        empty.setColor(c.getColor(R.color.tile));
        edge.setColor(0xFF3A3330); // the edge of the glass
        track.setColor(c.getColor(R.color.coral_tint));
        glow.setAlpha(120);
    }

    void setPicture(Bitmap b) {
        if (fade != null) {
            fade.cancel();
        }
        seen = 1;
        picture = b;
        shader = b == null ? null : new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        fill.setShader(shader);
        fit();
        invalidate();
    }

    /** As {@link #setPicture}, but softly. */
    void fadeIn(Bitmap b) {
        setPicture(b);
        fade = ValueAnimator.ofFloat(0, 1).setDuration(150);
        fade.addUpdateListener(a -> {
            seen = (float) a.getAnimatedValue();
            invalidate();
        });
        fade.start();
    }

    void setProgress(float p) {
        if (p < 0 || p < shown) {
            shown = p == 1 ? shown : 0;
        }
        target = p;
        before = 0;
        invalidate();
    }

    /** Where the picture is, in the view's pixels. */
    final RectF screen() {
        return screen;
    }

    /** Puts the picture on the screen. */
    private void fit() {
        if (shader != null && !screen.isEmpty()) {
            matrix.setScale(screen.width() / picture.getWidth(), screen.height() / picture.getHeight());
            matrix.postTranslate(screen.left, screen.top);
            shader.setLocalMatrix(matrix);
        }
    }

    @Override
    protected void onMeasure(int width, int height) {
        if (flush && MeasureSpec.getMode(height) != MeasureSpec.EXACTLY) {
            int w = MeasureSpec.getSize(width);
            setMeasuredDimension(w, Math.round(w * 280 / 240f));
        } else {
            super.onMeasure(width, height);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float thick = Math.max(2, h * 0.016f);
        float room = flush ? 0 : thick * 4; // for the line and its glow
        float height = Math.min(h - 2 * room, (w - 2 * room) * 280 / 240f);
        float width = height * 240 / 280f;
        screen.set((w - width) / 2, (h - height) / 2, (w + width) / 2, (h + height) / 2);
        fit();
        edge.setStrokeWidth(Math.max(Ui.dp(getContext(), 1), height * 0.004f));
        glass.set(screen);
        glass.inset(edge.getStrokeWidth() / 2, edge.getStrokeWidth() / 2);
        track.setStrokeWidth(thick);
        line.setStrokeWidth(thick);
        glow.setStrokeWidth(thick);
        glow.setMaskFilter(new BlurMaskFilter(thick * 1.6f, BlurMaskFilter.Blur.NORMAL));
        float out = thick * 1.9f;
        RectF r = new RectF(screen);
        r.inset(-out, -out);
        float d = 2 * (radius() + out);
        around.reset(); // clockwise from the top centre
        around.moveTo(r.centerX(), r.top);
        around.arcTo(r.right - d, r.top, r.right, r.top + d, -90, 90, false);
        around.arcTo(r.right - d, r.bottom - d, r.right, r.bottom, 0, 90, false);
        around.arcTo(r.left, r.bottom - d, r.left + d, r.bottom, 90, 90, false);
        around.arcTo(r.left, r.top, r.left + d, r.top + d, 180, 90, false);
        around.close();
        measure.setPath(around, false);
    }

    private float radius() {
        return screen.width() * 0.2f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float r = radius();
        if (shader == null || seen < 1) {
            canvas.drawRoundRect(screen, r, r, empty);
        }
        if (shader != null) {
            fill.setAlpha(Math.round(255 * seen));
            canvas.drawRoundRect(screen, r, r, fill);
        }
        r -= edge.getStrokeWidth() / 2;
        canvas.drawRoundRect(glass, r, r, edge);
        if (target == NONE && busy < 0.01f) {
            return;
        }

        long now = System.nanoTime();
        float dt = before == 0 ? 0.016f : Math.min(0.05f, (now - before) / 1e9f);
        before = now;
        shown += (Math.max(0, target) - shown) * (1 - (float) Math.exp(-dt * 5));
        busy += ((target == BUSY ? 1 : 0) - busy) * (1 - (float) Math.exp(-dt * 8));
        spin = (spin + dt * 0.45f) % 1;

        canvas.drawPath(around, track);
        float length = measure.getLength();
        if (busy > 0.01f) {
            segment(canvas, spin * length, (spin + 0.16f * busy) * length, length);
        }
        if (shown > 0.002f) {
            segment(canvas, 0, shown > 0.998f ? length : shown * length, length);
        }
        if (target == BUSY || busy > 0.01f || Math.abs(Math.max(0, target) - shown) > 0.0005f) {
            postInvalidateOnAnimation();
        }
    }

    private void segment(Canvas canvas, float from, float to, float length) {
        part.reset();
        measure.getSegment(from, Math.min(to, length), part, true);
        if (to > length) {
            measure.getSegment(0, to - length, part, true);
        }
        canvas.drawPath(part, glow);
        canvas.drawPath(part, line);
    }
}
