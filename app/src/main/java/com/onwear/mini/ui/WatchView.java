package com.onwear.mini.ui;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

import com.onwear.mini.R;

/** A drawing of the watch. Its screen is lit while the watch is connected. Best at a 2:3 size. */
final class WatchView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean lit;

    WatchView(Context c, boolean lit) {
        super(c);
        this.lit = lit;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Context c = getContext();
        float h = Math.min(getHeight(), getWidth() * 1.5f);
        float u = h / 150; // drawn on a 100 x 150 grid
        canvas.translate((getWidth() - 100 * u) / 2, (getHeight() - h) / 2);
        canvas.scale(u, u);

        // Strap, fading out at both ends.
        paint.setShader(new LinearGradient(0, 0, 0, 150, new int[]{0x002E2826, 0xFF2E2826, 0xFF2E2826, 0x002E2826},
                new float[]{0, 0.25f, 0.75f, 1}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(29, 0, 71, 150, 10, 10, paint);

        if (lit) {
            paint.setShader(null);
            paint.setColor(c.getColor(R.color.coral_deep));
            paint.setAlpha(70);
            paint.setMaskFilter(new BlurMaskFilter(12, BlurMaskFilter.Blur.NORMAL));
            canvas.drawRoundRect(18, 33, 82, 117, 22, 22, paint);
            paint.setMaskFilter(null);
            paint.setAlpha(255);
        }
        // Crown, case, glass.
        paint.setShader(null);
        paint.setColor(0xFF4A423F);
        canvas.drawRoundRect(84, 62, 89, 78, 2, 2, paint);
        paint.setShader(new LinearGradient(15, 30, 85, 120, 0xFF6A5F5B, 0xFF2A2523, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(15, 30, 85, 120, 22, 22, paint);
        paint.setShader(null);
        paint.setColor(c.getColor(R.color.black));
        canvas.drawRoundRect(18, 33, 82, 117, 19.5f, 19.5f, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4.5f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(c.getColor(R.color.coral_tint));
        canvas.drawCircle(50, 75, 23, paint);
        if (lit) {
            paint.setShader(new SweepGradient(50, 75, new int[]{c.getColor(R.color.coral_light),
                    c.getColor(R.color.coral_deep), c.getColor(R.color.coral_light)}, null));
            canvas.drawArc(27, 52, 73, 98, -90, 255, false, paint);
            paint.setShader(null);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(c.getColor(lit ? R.color.text : R.color.coral_mid));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextSize(11.5f);
        canvas.drawText("10:09", 50, 79, paint);
    }
}
