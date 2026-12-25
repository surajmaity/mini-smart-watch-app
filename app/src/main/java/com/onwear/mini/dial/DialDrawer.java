package com.onwear.mini.dial;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Log;

/**
 * Port of com.htsmart.wristband2.dial.DialDrawer (HTSmart wristband2 dial SDK).
 */
public class DialDrawer {
    public static final int STYLE_BASE_ON_WIDTH = 800;

    private static final String TAG = "DialDrawer";

    public enum Position {
        TOP(0, "TOP"),
        LEFT(1, "LEFT"),
        RIGHT(2, "RIGHT"),
        BOTTOM(3, "BOTTOM");

        private final int id;
        private final String name;

        Position(int id, String name) {
            this.id = id;
            this.name = name;
        }

        public static Position fromId(int id) {
            if (id == 1) {
                return LEFT;
            }
            if (id == 2) {
                return RIGHT;
            }
            return id == 3 ? BOTTOM : TOP;
        }

        public int getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public enum ScaleType {
        CENTER(0),
        CENTER_CROP(1),
        AUTO_CROP(2);

        private final int id;

        ScaleType(int id) {
            this.id = id;
        }

        public static ScaleType fromId(int id) {
            if (id == 1) {
                return CENTER_CROP;
            }
            if (id == 2) {
                return AUTO_CROP;
            }
            return CENTER;
        }

        public int getId() {
            return id;
        }
    }

    public static class Shape implements Parcelable {
        public static final int SHAPE_RECTANGLE = 0;
        public static final int SHAPE_CIRCLE = 1;

        public static final Parcelable.Creator<Shape> CREATOR = new Parcelable.Creator<Shape>() {
            @Override
            public Shape createFromParcel(Parcel source) {
                return new Shape(source);
            }

            @Override
            public Shape[] newArray(int size) {
                return new Shape[size];
            }
        };

        private final int shape;
        private final int width;
        private final int height;
        private int corners;

        private Shape(int shape, int width, int height, int corners) {
            this.shape = shape;
            this.width = width;
            this.height = height;
            this.corners = corners;
        }

        protected Shape(Parcel in) {
            this.shape = in.readInt();
            this.width = in.readInt();
            this.height = in.readInt();
            this.corners = in.readInt();
        }

        public static Shape createCircle(int size) {
            return new Shape(SHAPE_CIRCLE, size, size, 0);
        }

        @Deprecated
        public static Shape createFromLcd(int lcd) {
            switch (lcd) {
                case 0:
                    return createRectangle(240, 240, 0);
                case 1:
                    return createCircle(240);
                case 2:
                    return createRectangle(320, 320, 0);
                case 3:
                    return createCircle(360);
                case 4:
                    return createRectangle(320, 385, 0);
                case 5:
                    return createRectangle(320, 360, 0);
                case 6:
                    return createRectangle(240, 284, 0);
                case 7:
                    return createRectangle(240, 280, 0);
                case 8:
                    return createRectangle(348, 442, 0);
                case 9:
                    return createRectangle(280, 240, 0);
                case 10:
                    return createRectangle(200, 320, 0);
                case 11:
                    return createRectangle(368, 448, 0);
                case 12:
                    return createRectangle(320, 390, 0);
                case 13:
                    return createRectangle(172, 320, 0);
                case 14:
                    return createCircle(454);
                case 15:
                    return createRectangle(128, 220, 0);
                case 16:
                    return createRectangle(160, 80, 0);
                case 17:
                    return createRectangle(128, 128, 0);
                case 18:
                    return createRectangle(167, 320, 0);
                case 19:
                    return createRectangle(80, 160, 0);
                case 20:
                    return createRectangle(320, 380, 0);
                case 21:
                    return createRectangle(240, 286, 0);
                case 22:
                    return createCircle(466);
                default:
                    return null;
            }
        }

        public static Shape createRectangle(int width, int height) {
            return new Shape(SHAPE_RECTANGLE, width, height, 0);
        }

        public static Shape createRectangle(int width, int height, int corners) {
            return new Shape(SHAPE_RECTANGLE, width, height, corners);
        }

        @Deprecated
        public static boolean isLcdSupport(int lcd) {
            return lcd >= 0 && lcd <= 22;
        }

        public int corners() {
            return corners;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public boolean equals(Object obj) {
            if (obj == this) {
                return true;
            }
            if (!(obj instanceof Shape)) {
                return false;
            }
            Shape other = (Shape) obj;
            return other.shape == shape && other.width == width && other.height == height && other.corners == corners;
        }

        public int height() {
            return height;
        }

        public boolean isShapeCircle() {
            return shape == SHAPE_CIRCLE;
        }

        public boolean isShapeRectangle() {
            return shape == SHAPE_RECTANGLE;
        }

        public void setCorners(int corners) {
            this.corners = corners;
        }

        public int shape() {
            return shape;
        }

        public int width() {
            return width;
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            dest.writeInt(shape);
            dest.writeInt(width);
            dest.writeInt(height);
            dest.writeInt(corners);
        }
    }

    private static void fitBitmap(Bitmap bitmap, float width, float height, ScaleType scaleType, Matrix matrix) {
        if (bitmap == null || bitmap.isRecycled()) {
            return;
        }
        matrix.reset();
        float centerX = width / 2.0f;
        float centerY = height / 2.0f;
        matrix.setTranslate(centerX - (bitmap.getWidth() / 2.0f), centerY - (bitmap.getHeight() / 2.0f));
        if (scaleType == ScaleType.AUTO_CROP && (width > bitmap.getWidth() || height > bitmap.getHeight())) {
            scaleType = ScaleType.CENTER_CROP;
        }
        if (scaleType == ScaleType.CENTER_CROP) {
            float scale = Math.max(width / bitmap.getWidth(), height / bitmap.getHeight());
            matrix.postScale(scale, scale, centerX, centerY);
        }
    }

    private static void placeBitmap(Bitmap bitmap, int styleWidth, float width, float height, Position position, Matrix matrix) {
        if (bitmap == null || bitmap.isRecycled()) {
            return;
        }
        matrix.reset();
        float scale = width / styleWidth;
        float marginX = width * 0.1f;
        float marginY = height * 0.1f;
        matrix.setScale(scale, scale);
        if (position == Position.TOP) {
            matrix.postTranslate(width / 2.0f - (scale * bitmap.getWidth()) / 2.0f, marginY);
        } else if (position == Position.LEFT) {
            matrix.postTranslate(marginX, height / 2.0f - (scale * bitmap.getHeight()) / 2.0f);
        } else if (position == Position.RIGHT) {
            matrix.postTranslate((width - marginX) - (bitmap.getWidth() * scale),
                    height / 2.0f - (scale * bitmap.getHeight()) / 2.0f);
        } else {
            matrix.postTranslate(width / 2.0f - (bitmap.getWidth() * scale) / 2.0f,
                    (height - marginY) - (scale * bitmap.getHeight()));
        }
    }

    private static void drawShape(Canvas canvas, Shape shape, Paint paint, Matrix matrix, Bitmap bitmap) {
        RectF rect = new RectF(0.0f, 0.0f, shape.width, shape.height);
        int layer = canvas.saveLayer(rect, paint, Canvas.ALL_SAVE_FLAG);
        if (shape.isShapeCircle()) {
            float radius = shape.width / 2.0f;
            canvas.drawCircle(radius, radius, radius, paint);
        } else {
            canvas.drawRoundRect(rect, shape.corners(), shape.corners(), paint);
        }
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(bitmap, matrix, paint);
        canvas.restoreToCount(layer);
        paint.setXfermode(null);
    }

    public static Bitmap createDialBackground(Bitmap bitmap, Shape shape, ScaleType scaleType) {
        if (bitmap == null || bitmap.isRecycled()) {
            return null;
        }
        Bitmap result = Bitmap.createBitmap(shape.width, shape.height, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(result);
        Matrix matrix = new Matrix();
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        paint.setColor(0xFF000000);
        fitBitmap(bitmap, shape.width, shape.height, scaleType, matrix);
        drawShape(canvas, shape, paint, matrix, bitmap);
        return result;
    }

    public static Bitmap createDialPreview(Bitmap background, Bitmap preview, Shape shape, ScaleType scaleType,
            Position position, int styleWidth, int outWidth, int outHeight) {
        Bitmap result = null;
        if (background != null && !background.isRecycled() && preview != null && !preview.isRecycled()) {
            result = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.RGB_565);
            Canvas canvas = new Canvas(result);
            float width = outWidth;
            float scaleX = width / shape.width;
            float height = outHeight;
            float scaleY = height / shape.height;
            if (scaleX != scaleY) {
                Log.w(TAG, "createDialPreview:Shape and Output size not match");
            }
            float scale = Math.max(scaleX, scaleY);
            canvas.scale(scale, scale);
            canvas.translate((width - (shape.width * scale)) / 2.0f, (height - (scale * shape.height)) / 2.0f);
            Matrix matrix = new Matrix();
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            paint.setColor(0xFF000000);
            fitBitmap(background, shape.width, shape.height, scaleType, matrix);
            drawShape(canvas, shape, paint, matrix, background);
            placeBitmap(preview, styleWidth, shape.width, shape.height, position, matrix);
            canvas.drawBitmap(preview, matrix, paint);
        }
        return result;
    }
}
