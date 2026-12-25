package com.onwear.mini.dial;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import com.onwear.mini.R;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A watch face the user designs: what it looks like, how it is drawn, and the file for the watch. The preview uses the
 * same pictures as the file, including the format's limits: no partial transparency, and no holes inside a row.
 */
public final class FaceDesign {

    public static final int W = 240;
    public static final int H = 280;
    /** The largest face seen working on the watch (OnWear's own). Larger ones may work too. */
    public static final int KNOWN_SIZE = 295_532;

    public static final String[] BACKGROUNDS = {"Plain", "Fade", "Glow", "Photo"};
    public static final int GLOW = 2;
    public static final int PHOTO = 3;
    public static final String[] MARKS = {"None", "Minutes", "Hours", "Numbers"};
    public static final String[] HANDS = {"None", "Classic", "Slim", "Sport", "Baton", "Pointer", "Second only", "Bold", "Field", "Line"};
    public static final String[] FONTS = {"Thin", "Light", "Regular", "Bold", "Narrow", "Mono", "Serif", "Tall", "Wide", "Block",
            "Medium", "Tourney", "Tourney light", "Pixel", "Inter"};
    private static final String[] FAMILIES = {"sans-serif-thin", "sans-serif-light", "sans-serif", "sans-serif-black",
            "sans-serif-medium", "monospace", "serif", "sans-serif-black", "sans-serif-black", "sans-serif-black",
            "sans-serif-medium"};
    /** Digits drawn as straight strokes; everything else falls back to Tall. */
    private static final int BLOCK = 9;
    private static final int MEDIUM = 10;
    /** A font of outlines, and the first that comes with the app (assets/tourney.ttf). The next one is its lighter weight. */
    private static final int TOURNEY = 11;
    private static final Typeface[] TOURNEYS = new Typeface[2];
    /** Not a font but square blocks, see {@link Pixels}. */
    private static final int PIXEL = 13;
    /** Inter, bundled; opsz 14 for small text, 32 for large. */
    private static final int INTER = 14;
    private static final Typeface[] INTERS = new Typeface[2];
    private static final float[] WIDTHS = {1, 1, 1, 1, 0.84f, 1, 1, 0.42f, 1.2f, 0.42f, 1, 1, 1, 1, 1}; // not every phone has narrow fonts
    /** How a round gauge looks. The last two belong to the dials Quadrant and Poster. */
    public static final String[] GAUGES = {"Arc", "Marks", "Fade", "Quarter", "Edge", "Cell", "Blocks"};
    private static final int CELL = 5;
    private static final int BLOCKS = 6;

    public static final String[] ALIGNS = {"Left", "Centre", "Right"};
    private static final int LEFT = 0;
    private static final int CENTER = 1;
    private static final int RIGHT = 2;

    private static final String DIGITS = "0123456789";

    /** Offsets and first pictures as in facetool/FORMAT.md. */
    public enum Kind {
        HOURS("Hours", 76, 109, 8, 110),
        MINUTES("Minutes", 80, 129, 8, 110),
        SECONDS("Seconds", 84, 140, 7, 60),
        DAY("Day", 92, 99, 7, 60),
        WEEKDAY("Weekday", 116, 85, 7, 40),
        STEPS("Steps", 148, 151, 7, 40),
        STEPS_BAR("Step goal bar", 180, 1, 3, 16),
        HEART("Heart rate", 160, 119, 7, 40),
        BATTERY("Battery", 128, 12, 8, 30),
        WEATHER("Weather", 140, 72, 12, 50),
        TEMPERATURE("Temperature", 144, 161, 7, 40);

        public final String label;
        final int position;
        final int image;
        public final int min;
        public final int max;

        Kind(String label, int position, int image, int min, int max) {
            this.label = label;
            this.position = position;
            this.image = image;
            this.min = min;
            this.max = max;
        }

        public boolean isTime() {
            return this == HOURS || this == MINUTES || this == SECONDS;
        }

        /** What {@link Item#extra} switches on, or null. */
        public String extra() {
            return this == MINUTES || this == SECONDS ? "Colon in front" : this == STEPS || this == HEART ? "Icon"
                    : this == BATTERY || this == STEPS_BAR ? "Round gauge" : this == WEEKDAY ? "Whole name" : null;
        }

        public boolean isText() {
            return this != STEPS_BAR && this != BATTERY && this != WEATHER;
        }

        /** Numbers of changing length, which the watch can align by itself. */
        public boolean isValue() {
            return this == STEPS || this == HEART || this == TEMPERATURE;
        }

        /** Where the header says how to align the number; matches the original face, where steps are 0 and the others 2. */
        private int alignment() {
            return this == STEPS ? 210 : this == HEART ? 213 : 209;
        }
    }

    public static final class Item {
        public final Kind kind;
        public boolean on;
        /** Left edge; for numbers of changing length what {@link #align} says. */
        public int x;
        public int y;
        /** Height of the digits or the picture. */
        public int size;
        public int color = Color.WHITE;
        public boolean extra;
        /** The icon goes above the number instead of beside it. */
        public boolean above;
        /** For its icon, 0 for the same as the number. */
        public int iconColor;
        /** Index in {@link #FONTS}, -1 for the face's font. */
        public int font = -1;
        /** Index in {@link #GAUGES}. */
        public int gauge;
        /** Where {@link #x} is in a number, or the weekday in its space: index in {@link #ALIGNS}, the watch's own codes. */
        public int align = CENTER;
        /** A neon glow around text. */
        public boolean glow;
        /** Extra space after each character of a number, in points. */
        public int spacing;
        /** Weekdays as Mon instead of MON. */
        public boolean small;
        /** For pixel digits: {@link #GLITCH} or {@link #SHADOW}, else 0. */
        public int effect;

        Item(Kind kind) {
            this.kind = kind;
            size = Math.max(kind.min, Math.min(kind.max, kind.isTime() ? 40 : kind == Kind.STEPS_BAR ? 6 : kind == Kind.WEATHER ? 26 : 16));
        }
    }

    public String name = "My face";
    public int background;
    public int color1 = Color.BLACK;
    public int color2 = 0xFF3A1A12;
    /** 0 to 90 %, for photos. */
    public int dim = 30;
    public int marks;
    public int marksColor = Color.WHITE;
    public int hands;
    public int handColor = Color.WHITE;
    public int secondColor = 0xFFF0997B;
    public int font = 1;
    /** Hours, minutes and seconds move as one. */
    public boolean joined = true;
    public final List<Item> items = new ArrayList<>();

    private final Context context;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** Set by the editor or {@link #load}; drawn cropped to the screen. */
    private Bitmap photo;
    /** Instead of {@link #photo}: a picture that comes with the app, by its name in res/raw; else empty. */
    private String picture = "";
    private static final Map<String, Bitmap> SHIPPED = new HashMap<>();
    private Bitmap base;

    public FaceDesign(Context context) {
        this.context = context.getApplicationContext();
        for (Kind k : Kind.values()) {
            items.add(new Item(k));
        }
    }

    public Item item(Kind kind) {
        return items.get(kind.ordinal());
    }

    // --------------------------------------------------------------- storage

    public JSONObject toJson() throws JSONException {
        JSONArray list = new JSONArray();
        for (Item i : items) {
            list.put(new JSONObject().put("kind", i.kind.name()).put("on", i.on).put("x", i.x).put("y", i.y)
                    .put("size", i.size).put("color", i.color).put("extra", i.extra).put("above", i.above)
                    .put("iconColor", i.iconColor).put("font", i.font).put("gauge", i.gauge).put("align", i.align).put("glow", i.glow)
                    .put("spacing", i.spacing).put("small", i.small).put("effect", i.effect));
        }
        return new JSONObject().put("name", name).put("background", background).put("color1", color1).put("color2", color2)
                .put("dim", dim).put("marks", marks).put("marksColor", marksColor).put("hands", hands)
                .put("handColor", handColor).put("secondColor", secondColor).put("font", font).put("joined", joined).put("picture", picture)
                .put("items", list);
    }

    public static FaceDesign load(Context context, String json, File photoFile) throws JSONException {
        JSONObject o = new JSONObject(json);
        FaceDesign d = new FaceDesign(context);
        d.name = o.getString("name");
        d.background = o.getInt("background");
        d.color1 = o.getInt("color1");
        d.color2 = o.getInt("color2");
        d.dim = o.getInt("dim");
        d.marks = o.getInt("marks") < MARKS.length ? o.getInt("marks") : 0; // earlier versions had more
        d.marksColor = o.getInt("marksColor");
        d.hands = o.getInt("hands");
        d.handColor = o.getInt("handColor");
        d.secondColor = o.getInt("secondColor");
        d.font = o.getInt("font");
        d.joined = o.getBoolean("joined");
        d.picture = o.optString("picture");
        JSONArray list = o.getJSONArray("items");
        for (int n = 0; n < list.length(); n++) {
            JSONObject j = list.getJSONObject(n);
            Item i = d.item(Kind.valueOf(j.getString("kind")));
            i.on = j.getBoolean("on");
            i.x = j.getInt("x");
            i.y = j.getInt("y");
            i.size = j.getInt("size");
            i.color = j.getInt("color");
            i.extra = j.getBoolean("extra");
            i.above = j.optBoolean("above");
            i.iconColor = j.optInt("iconColor");
            i.font = j.optInt("font", -1);
            i.gauge = j.optInt("gauge");
            i.align = j.optInt("align", i.kind == Kind.STEPS ? LEFT : i.kind.isValue() ? RIGHT : CENTER); // as before there was a choice
            i.glow = j.optBoolean("glow");
            i.spacing = j.optInt("spacing");
            i.small = j.optBoolean("small");
            i.effect = j.optInt("effect");
        }
        d.photo = photoFile == null || !photoFile.exists() ? null : BitmapFactory.decodeFile(photoFile.getPath());
        return d;
    }

    public Bitmap photo() {
        if (photo != null || picture.isEmpty()) {
            return photo;
        }
        synchronized (SHIPPED) {
            return SHIPPED.computeIfAbsent(picture, name -> {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                return BitmapFactory.decodeResource(context.getResources(),
                        context.getResources().getIdentifier(name, "raw", context.getPackageName()), o);
            });
        }
    }

    public void setPhoto(Bitmap b) {
        photo = b;
        changed();
    }

    /** Call after changing the background or the marks. */
    public void changed() {
        base = null;
    }

    // ---------------------------------------------------------------- layout

    private void font(Item i, int size) {
        font(i.font < 0 ? font : i.font, size);
    }

    private void font(int font, int size) {
        // Thin strokes are narrower than a pixel at small sizes and would only look grey.
        paint.setTypeface(font == PIXEL ? Typeface.MONOSPACE : font == INTER ? inter(size < 20 ? 0 : 1) : font >= TOURNEY ? tourney(font - TOURNEY)
                : Typeface.create(FAMILIES[font <= 1 && size < 26 ? 2 : font], Typeface.NORMAL));
        paint.setTextScaleX(WIDTHS[font]);
        paint.setFontFeatureSettings(null); // digits of equal width would put a foot under the 1
        paint.setHinting(Paint.HINTING_ON);
        paint.setTextSize(1000);
        Rect r = new Rect();
        paint.getTextBounds("7", 0, 1, r); // flat at the top and the bottom, so both edges land on a pixel line
        paint.setTextSize(1000f * size / r.height());
    }

    private Typeface inter(int large) {
        if (INTERS[large] == null) {
            INTERS[large] = new Typeface.Builder(context.getAssets(), "inter.ttf")
                    .setFontVariationSettings("'wght' 500, 'opsz' " + (large == 0 ? 14 : 32)).build();
        }
        return INTERS[large];
    }

    private Typeface tourney(int lighter) {
        if (TOURNEYS[lighter] == null) {
            TOURNEYS[lighter] = new Typeface.Builder(context.getAssets(), "tourney.ttf")
                    .setFontVariationSettings(lighter == 0 ? "'wght' 600" : "'wght' 400").build();
        }
        return TOURNEYS[lighter];
    }

    private int widest(String characters) {
        float w = 0;
        for (int i = 0; i < characters.length(); i++) {
            w = Math.max(w, paint.measureText(characters, i, i + 1));
        }
        return Math.max(1, (int) Math.ceil(w));
    }

    /** What a glow adds above and below the text's own area. */
    /** Pixel digits with cyan and red copies beside them, as a print slipping. */
    public static final int GLITCH = 1;
    /** Pixel digits with a purple copy down and to the right, as an offset print. */
    public static final int SHADOW = 2;

    private static int pad(Item i) {
        return i.effect == SHADOW ? 2 : i.glow && i.kind.isText() ? Math.max(3, Math.round(i.size * 0.1f)) : 0;
    }

    private boolean block(Item i) {
        return (i.font < 0 ? font : i.font) == BLOCK;
    }

    /** The icon goes before the number: always for steps, for a heart rate that grows to the right. */
    private static boolean before(Item i) {
        return i.kind != Kind.HEART || i.align == LEFT;
    }

    private boolean pixel(Item i) {
        return (i.font < 0 ? font : i.font) == PIXEL;
    }

    /** Large digits have their own, rounder shapes. */
    private static boolean bigPixels(Item i) {
        return i.size >= 27 && i.kind != Kind.WEEKDAY && i.kind != Kind.TEMPERATURE;
    }

    private static int pixelSize(Item i) {
        return Math.max(1, Math.round(i.size / (bigPixels(i) ? 9f : 5f)));
    }

    private int digit(Item i) {
        if (pixel(i)) {
            return (bigPixels(i) ? 7 : 4) * pixelSize(i);
        }
        if (block(i)) {
            return Math.round(i.size * 0.3f) + Math.max(1, i.size / 24);
        }
        font(i, i.size);
        return widest(DIGITS);
    }

    private int colon(Item i) {
        if (pixel(i) && i.extra) {
            return (bigPixels(i) ? 5 : 2) * pixelSize(i);
        }
        font(i, i.size);
        return i.extra ? widest(":") : 1;
    }

    private static final String DEGREE = "°";

    /** The space one character of a value takes; the watch puts them side by side. */
    private int advance(Item i, String s) {
        if (pixel(i)) {
            return Pixels.width(s, bigPixels(i)) * pixelSize(i);
        }
        if (block(i) && !s.equals(DEGREE)) {
            return digit(i);
        }
        if (flush(i)) {
            return inked(i, s);
        }
        font(i, i.size);
        return Math.max(1, Math.round(paint.measureText(s))) + i.spacing;
    }

    /** Width of a value of changing length: the sample, or the longest it can get. */
    private int value(Item i, boolean full) {
        String s = i.kind == Kind.STEPS ? full ? "88888" : "6421" : i.kind == Kind.HEART ? full ? "188" : "72" : full ? "-28°" : "24°";
        int w = 0;
        for (int k = 0; k < s.length(); k++) {
            w += advance(i, s.substring(k, k + 1));
        }
        return w;
    }

    private static int start(Item i, int width) {
        return i.align == LEFT ? i.x : i.align == CENTER ? i.x - width / 2 : i.x - width;
    }

    private static String[] names(Item i) {
        String[] all = (i.extra ? WEEKDAYS_LONG : WEEKDAYS).clone();
        for (int k = 0; k < all.length && i.small; k++) {
            all[k] = all[k].charAt(0) + all[k].substring(1).toLowerCase(Locale.ROOT);
        }
        return all;
    }

    private int weekday(Item i) {
        font(i, i.size);
        float w = 0;
        for (String s : names(i)) {
            w = Math.max(w, pixel(i) ? Pixels.width(s, false) * pixelSize(i) : flush(i) ? ink(s).width() + 2 : paint.measureText(s));
        }
        return (int) Math.ceil(w);
    }

    /**
     * Weekday, date, or a number without icon, set flush left: its ink starts one pixel in, whatever the letter or digit,
     * so lines stacked at the same x line up.
     */
    private static boolean flush(Item i) {
        return i.align == LEFT && (i.kind == Kind.WEEKDAY || i.kind == Kind.DAY
                || !i.extra && (i.kind == Kind.STEPS || i.kind == Kind.HEART));
    }

    /** Where text in the current font covers pixels. */
    private Rect ink(String s) {
        Rect r = new Rect();
        paint.getTextBounds(s, 0, s.length(), r);
        return r;
    }

    /**
     * Where to draw flush text so that its first column at least half covered is column 1. Measured on the drawn text:
     * hinting moves stems away from the outline, by up to a pixel at small sizes.
     */
    private float flushX(Item i, String s) {
        font(i, i.size);
        Rect ink = ink(s);
        // In the item's own colour and kind of bitmap: the edges of light and dark text are covered differently.
        Bitmap b = Bitmap.createBitmap(ink.right + 8, i.size + 8, Bitmap.Config.ARGB_8888);
        paint.setColor(i.color);
        new Canvas(b).drawText(s, 4 - ink.left, i.size + 2, paint);
        for (int x = 0; x < b.getWidth(); x++) {
            for (int y = 0; y < b.getHeight(); y++) {
                if (Color.alpha(b.getPixel(x, y)) >= 128) {
                    return 1 - ink.left + 4 - x; // integer moves keep the drawing as it is
                }
            }
        }
        return 1 - ink.left;
    }

    /** Width of a digit of a flush date: its ink and an even gap. */
    private int inked(Item i, String s) {
        font(i, i.size);
        return ink(s).width() + Math.max(2, Math.round(i.size * 0.12f));
    }

    /** A weekday that follows the date block of the dial Quadrant. */
    private static boolean curved(Item i) {
        return i.kind == Kind.WEEKDAY && i.gauge == 1;
    }

    private static final int CURVE = 60;

    /** The area the item can take, with {@code full} for its longest value instead of the sample. */
    public Rect bounds(Item i, boolean full) {
        int left = i.x;
        int right;
        int bottom = i.y + i.size + 2;
        switch (i.kind) {
            case HOURS:
            case DAY:
                right = left + (flush(i) ? inked(i, "0") + inked(i, "9") : 2 * digit(i));
                break;
            case MINUTES:
            case SECONDS:
                right = left + colon(i) + 2 * digit(i);
                break;
            case WEEKDAY:
                right = left + (curved(i) ? CURVE : weekday(i));
                bottom = curved(i) ? i.y + CURVE : bottom;
                break;
            case STEPS:
            case HEART:
            case TEMPERATURE:
                int width = value(i, full);
                left = start(i, width);
                right = left + width;
                if (i.extra && !i.above && i.kind != Kind.TEMPERATURE) {
                    int icon = pixel(i) ? 10 * pixelSize(i) : i.size + 4;
                    left -= before(i) ? icon : 0;
                    right += before(i) ? 0 : icon;
                }
                break;
            case BATTERY:
                right = left + (i.extra ? gaugeWidth(i) : batteryWidth(i));
                bottom = i.y + (i.extra ? gaugeHeight(i) : batteryHeight(i));
                break;
            case STEPS_BAR:
                right = left + (i.extra ? gaugeWidth(i) : 12 * i.size);
                bottom = i.y + (i.extra ? gaugeHeight(i) : i.size);
                break;
            default:
                right = left + i.size;
                bottom = i.y + i.size;
                break;
        }
        return new Rect(left, i.y, right, bottom);
    }

    private static int gaugeWidth(Item i) {
        return i.gauge == BLOCKS ? 52 : i.gauge == CELL ? 65 : i.gauge == 3 ? 98 : i.gauge == 4 ? 66 : i.size * (i.kind == Kind.BATTERY ? 3 : 6);
    }

    private static int gaugeHeight(Item i) {
        return i.gauge == BLOCKS ? 16 : i.gauge == CELL ? 25 : i.gauge == 4 ? 46 : gaugeWidth(i);
    }

    private static int batteryWidth(Item i) {
        return symbolWidth(i.size);
    }

    private static int batteryHeight(Item i) {
        return i.size;
    }

    private static int symbolWidth(int height) {
        return Math.max(4, Math.round(height * 0.6f));
    }

    /** Puts the sample's middle here, as far as the longest value still fits the screen. */
    public void center(Item i, int cx, int cy) {
        Rect r = bounds(i, false);
        i.x += cx - r.centerX();
        i.y += cy - r.centerY();
        keepInside(i);
    }

    public void keepInside(Item i) {
        Rect r = bounds(i, true);
        i.x += r.right > W ? W - r.right : 0;
        i.y += r.bottom > H ? H - r.bottom : 0;
        r = bounds(i, true);
        i.x += r.left < 0 ? -r.left : 0;
        i.y += r.top < 0 ? -r.top : 0;
    }

    private boolean inline() {
        Item h = item(Kind.HOURS);
        Item m = item(Kind.MINUTES);
        return joined && h.on && m.on && Math.abs(bounds(h, false).centerY() - bounds(m, false).centerY()) < h.size / 2
                && bounds(m, false).left >= bounds(h, false).centerX();
    }

    /** Runs a change of size or font, keeping everything centred where it was and a time in one line together. */
    public void resize(Runnable change) {
        boolean inline = inline();
        int[][] middle = new int[items.size()][];
        for (int n = 0; n < middle.length; n++) {
            Rect r = bounds(items.get(n), false);
            middle[n] = new int[]{r.centerX(), r.centerY()};
        }
        Item h = item(Kind.HOURS);
        Item m = item(Kind.MINUTES);
        int together = (bounds(h, false).left + bounds(m, false).right) / 2;
        change.run();
        for (int n = 0; n < middle.length; n++) {
            center(items.get(n), middle[n][0], middle[n][1]);
        }
        if (inline) {
            timeInLine(together, middle[0][1]);
        }
    }

    private void timeInLine(int cx, int cy) {
        Item h = item(Kind.HOURS);
        Item m = item(Kind.MINUTES);
        int hours = bounds(h, false).width();
        int width = hours + bounds(m, false).width();
        h.x = Math.max(0, Math.min(W - width, cx - width / 2));
        m.x = h.x + hours;
        h.y = Math.max(0, Math.min(H - h.size - 2, cy - h.size / 2));
        m.y = h.y;
    }

    // --------------------------------------------------------------- drawing

    /** Pixels per point of the watch's screen: 1 for the file, more for previews. */
    private float scale = 1;
    private float baseScale;
    /** While a finger moves something: smooth edges as they are, without the watch's limits. Several times faster. */
    private boolean draft;
    /** The background before marks and icons, as the digits' gaps need it. */
    private Bitmap clean;

    private Bitmap make(int w, int h, Consumer<Canvas> draw) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)),
                Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(b.getWidth() / (float) w, b.getHeight() / (float) h);
        draw.accept(c);
        return b;
    }

    /** Background, marks and icons: all that never changes on the watch. */
    private Bitmap backdrop() {
        if (base == null || baseScale != scale) {
            base = make(W, H, this::ground);
            baseScale = scale;
            if (scale == 1) {
                fitColors(base);
            }
        }
        clean = base.copy(Bitmap.Config.ARGB_8888, true);
        Bitmap out = clean.copy(Bitmap.Config.ARGB_8888, true);
        Canvas c = new Canvas(out);
        c.scale(out.getWidth() / (float) W, out.getHeight() / (float) H);
        marks(c);
        icon(c, item(Kind.STEPS), item(Kind.STEPS).glow ? R.drawable.ic_steps_line : R.drawable.ic_run);
        for (Item i : items) {
            halo(c, i);
        }
        if (item(Kind.BATTERY).gauge == CELL || item(Kind.BATTERY).gauge == BLOCKS && item(Kind.BATTERY).above) {
            icon(c, item(Kind.BATTERY), R.drawable.ic_bolt_line);
        }
        icon(c, item(Kind.HEART), R.drawable.ic_heart);
        return out;
    }

    private void ground(Canvas c) {
        surface(c);
    }

    private void surface(Canvas c) {
        c.drawColor(Color.BLACK);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000 | color1);
        Bitmap picture = photo();
        if (background == PHOTO && picture != null) {
            float s = Math.max(W / (float) picture.getWidth(), H / (float) picture.getHeight());
            float w = picture.getWidth() * s;
            float h = picture.getHeight() * s;
            while (picture.getWidth() >= 2 * w * scale) { // in halves, or fine lines would break up
                picture = Bitmap.createScaledBitmap(picture, picture.getWidth() / 2, picture.getHeight() / 2, true);
            }
            c.drawBitmap(picture, null, new RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), paint);
            c.drawColor(Math.round(dim * 2.55f) << 24);
            return;
        }
        if (background == 1) {
            paint.setShader(new LinearGradient(0, 0, 0, H, color1, color2, Shader.TileMode.CLAMP));
        } else if (background == GLOW) {
            paint.setShader(new RadialGradient(W / 2f, H / 2f, 135, color2, color1, Shader.TileMode.CLAMP));
        }
        c.drawRect(0, 0, W, H, paint);
        paint.setShader(null);
    }

    /**
     * The watch has 32 steps per colour. Rounds to the nearest, without dithering: its pixels are large enough to see the
     * pattern, which makes a face look grainy.
     */
    private static void fitColors(Bitmap b) {
        int[] row = new int[W];
        for (int y = 0; y < H; y++) {
            b.getPixels(row, 0, W, 0, y, W, 1);
            for (int x = 0; x < W; x++) {
                int c = row[x];
                row[x] = Color.rgb(fit(Color.red(c), 31), fit(Color.green(c), Color.red(c) == Color.green(c) && Color.green(c) == Color.blue(c) ? 31 : 63),
                        fit(Color.blue(c), 31));
            }
            b.setPixels(row, 0, W, 0, y, W, 1);
        }
    }

    private static int fit(int v, int steps) {
        return (v * steps + 127) / 255 * 255 / steps;
    }

    private static int mix(int a, int b, float f) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    private static int mean(int[] p, int from, int count) {
        long r = 0;
        long g = 0;
        long b = 0;
        for (int i = from; i < from + count; i++) {
            r += Color.red(p[i]);
            g += Color.green(p[i]);
            b += Color.blue(p[i]);
        }
        return Color.rgb((int) ((r + count / 2) / count), (int) ((g + count / 2) / count), (int) ((b + count / 2) / count));
    }

    /** The mean colour of every line in an area, which must lie inside the picture. */
    private static int[] rows(Bitmap b, Rect a) {
        int[] out = new int[a.height()];
        int[] p = new int[a.width()];
        for (int y = 0; y < out.length; y++) {
            b.getPixels(p, 0, p.length, a.left, a.top + y, p.length, 1);
            out[y] = mean(p, 0, p.length);
        }
        return out;
    }

    private static int most(int[] colors) {
        int[] p = colors.clone();
        java.util.Arrays.sort(p);
        int best = p[0];
        int length = 0;
        for (int i = 0, from = 0; i <= p.length; i++) {
            if (i == p.length || p[i] != p[from]) {
                if (i - from > length) {
                    length = i - from;
                    best = p[from];
                }
                from = i;
            }
        }
        return best;
    }

    private int[] behind(Item i) {
        Rect area = bounds(i, true);
        area.inset(0, -pad(i));
        int[] lines = behind(area);
        // Arcs along the edge of a dial also cross the black outside it.
        return lines != null && (i.gauge >= 3 && i.extra || curved(i)) ? new int[]{most(lines)} : lines;
    }

    private int[] behind(Rect logical) {
        if (draft) {
            return null;
        }
        Rect r = new Rect(Math.round(logical.left * scale), Math.round(logical.top * scale),
                Math.round(logical.right * scale), Math.round(logical.bottom * scale));
        if (!r.intersect(0, 0, clean.getWidth(), clean.getHeight())) {
            return new int[]{Color.BLACK};
        }
        return rows(clean, r);
    }

    private int[] behindHands() {
        int[] all = behind(new Rect(40, 60, 200, 220));
        return draft ? null : new int[]{background == PHOTO ? most(all) : mean(all, 0, all.length)};
    }

    /**
     * The wide part of a large glow. It cannot be in the digits, whose pictures end where the next one starts, so the
     * background has it, in the shape of an 8 for whatever digit is there.
     */
    private void halo(Canvas c, Item i) {
        if (!i.on || !i.glow || i.size < 30 || i.kind != Kind.DAY && !i.kind.isTime()) {
            return;
        }
        int digit = digit(i);
        int first = i.x + (i.kind == Kind.MINUTES || i.kind == Kind.SECONDS ? colon(i) : 0);
        font(i, i.size);
        paint.setColor(i.color);
        for (int k = 0; k < 2; k++) {
            float x = first + k * digit + (digit - paint.measureText("8")) / 2;
            paint.setMaskFilter(new BlurMaskFilter(i.size * 0.13f, BlurMaskFilter.Blur.NORMAL));
            paint.setAlpha(48); // faint, or it would show beside a narrow 1
            c.drawText("8", x, i.y + i.size + 1, paint);
        }
        paint.setMaskFilter(null);
        paint.setAlpha(255);
    }

    private void icon(Canvas c, Item i, int drawable) {
        if (!i.on || !i.extra) {
            return;
        }
        Rect r = bounds(i, false);
        if (i.kind == Kind.BATTERY && i.gauge == BLOCKS || i.kind != Kind.BATTERY && pixel(i)) {
            int k = i.kind == Kind.BATTERY ? 2 : pixelSize(i);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i.iconColor == 0 ? i.color : i.iconColor);
            if (i.kind == Kind.BATTERY) {
                Pixels.draw(c, paint, Pixels.BOLT, i.x + 21, i.y - 17, k);
            } else {
                // The number's last block is free, so its middle is half a block to the left.
                float x = i.above ? r.centerX() - k / 2 - 7 * k / 2 : i.kind == Kind.HEART ? r.right - 7 * k : r.left;
                Pixels.draw(c, paint, i.kind == Kind.HEART ? Pixels.HEART : Pixels.PAW, x, i.y + 1 - (i.above ? 7 * k + 5 : k), k);
            }
            return;
        }
        int size = i.size;
        int x = before(i) ? r.left : r.right - size;
        int y = i.y + 1;
        if (i.above) {
            size = i.kind == Kind.HEART ? Math.round(size * 1.2f) : size;
            x = Math.round((i.align == CENTER ? i.x : r.centerX()) - size / 2f);
            y = i.y - size - 2;
        }
        int width = size;
        if (i.kind == Kind.BATTERY) { // above the cell
            size = 16;
            width = 11;
            x = r.centerX() - width / 2;
            y = i.y - size;
        }
        Drawable d = context.getDrawable(drawable).mutate();
        d.setTint(i.iconColor == 0 ? i.color : i.iconColor);
        if (i.glow || i.kind == Kind.BATTERY) {
            Bitmap b = Bitmap.createBitmap(Math.round(width * scale), Math.round(size * scale), Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, b.getWidth(), b.getHeight());
            d.draw(new Canvas(b));
            Paint soft = new Paint();
            soft.setMaskFilter(new BlurMaskFilter(Math.max(1, 1.6f * scale), BlurMaskFilter.Blur.NORMAL));
            int[] at = new int[2];
            Bitmap halo = b.extractAlpha(soft, at);
            paint.setColor(i.color);
            paint.setAlpha(130);
            c.drawBitmap(halo, null, new RectF(x + at[0] / scale, y + at[1] / scale, x + (at[0] + halo.getWidth()) / scale,
                    y + (at[1] + halo.getHeight()) / scale), paint);
            paint.setAlpha(255);
        }
        d.setBounds(x, y, x + width, y + size);
        d.draw(c);
    }

    private void marks(Canvas c) {
        if (marks == 0) { // those are part of the background
            return;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(marksColor);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (marks == 3) {
            font(font, 17);
            for (int h = 1; h <= 12; h++) {
                double a = Math.toRadians(h * 30);
                c.drawText("" + h, Math.round(W / 2f + 99 * Math.sin(a) - paint.measureText("" + h) / 2),
                        Math.round(H / 2f - 99 * Math.cos(a) + 8.5), paint);
            }
        }
        for (int m = 0; m < 60; m++) {
            boolean hour = m % 5 == 0;
            if (!hour && marks == 2) {
                continue;
            }
            c.save();
            c.rotate(m * 6, W / 2f, H / 2f);
            paint.setAlpha(hour ? 255 : 120);
            paint.setStrokeWidth(hour && marks != 3 ? 4 : 2); // even, so that upright ones fill whole pixels
            c.drawLine(W / 2f, H / 2f - 117, W / 2f, H / 2f - 117 + (marks == 3 ? 4 : hour ? 12 : 6), paint);
            c.restore();
        }
        paint.setAlpha(255);
    }

    private void gauge(Canvas c, Item i, int tenths) {
        if (i.gauge == BLOCKS) {
            blocks(c, i, tenths);
            return;
        }
        if (i.gauge == CELL) {
            cell(c, i, tenths);
            return;
        }
        if (i.gauge >= 3) {
            edge(c, i, tenths);
            return;
        }
        float d = gaugeWidth(i);
        float line = Math.max(2, d * 0.055f);
        float in = line * 1.3f; // also the size of the dot
        if (i.gauge == 1) {
            paint.setStyle(Paint.Style.FILL);
            for (int k = 0; k <= 30; k++) { // from the lower left over the top
                c.save();
                c.rotate(225 + k * 9, d / 2, d / 2);
                paint.setColor(tenths > 0 && k <= tenths * 3 ? i.color : 0xFF8C8886);
                c.drawRect(d / 2 - 0.75f, 0.5f, d / 2 + 0.75f, k % 10 == 0 ? 5 : 4, paint);
                c.restore();
            }
        } else {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(line);
            paint.setColor(i.gauge == 2 ? 0xFF3A4348 : i.color);
            paint.setAlpha(i.gauge == 2 ? 255 : 75);
            c.drawArc(in, in, d - in, d - in, 135, 270, false, paint);
            paint.setAlpha(255);
            if (tenths > 0) {
                paint.setShader(i.gauge == 2 ? fade(d / 2, d / 2) : null);
                c.drawArc(in, in, d - in, d - in, 135, 27 * tenths, false, paint);
                paint.setShader(null);
            }
            paint.setStyle(Paint.Style.FILL);
            if (i.gauge == 0) {
                double a = Math.toRadians(135 + 27 * tenths);
                paint.setColor(0xFFE8E4E1);
                c.drawCircle((float) (d / 2 + (d / 2 - in) * Math.cos(a)), (float) (d / 2 + (d / 2 - in) * Math.sin(a)), in, paint);
            }
        }
        int tint = i.iconColor == 0 ? i.color : i.iconColor;
        if (i.kind == Kind.BATTERY) {
            int high = Math.round(d * 0.36f);
            symbol(c, Math.round((d - symbolWidth(high)) / 2), Math.round((d - high) / 2), high, low(tint, tenths));
        } else { // the number goes into the middle
            int s = Math.round(d * 0.3f);
            int bottom = Math.round(d) - (i.gauge == 1 ? Math.round(d * 0.07f) : 0);
            Drawable run = context.getDrawable(R.drawable.ic_run).mutate();
            run.setTint(tint);
            run.setBounds(Math.round(d / 2) - s / 2, bottom - s, Math.round(d / 2) - s / 2 + s, bottom);
            run.draw(c);
        }
    }

    /** A lying battery in pixel art, all edges on whole pixels. */
    private void blocks(Canvas c, Item i, int tenths) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(i.color);
        for (int[] r : new int[][]{{2, 0, 48, 2}, {2, 14, 48, 16}, {0, 2, 2, 14}, {48, 2, 50, 14}, {50, 5, 52, 11}}) {
            c.drawRect(r[0], r[1], r[2], r[3], paint);
        }
        paint.setColor(i.iconColor == 0 ? i.color : i.iconColor);
        for (int k = 0; k < 10; k++) {
            paint.setAlpha(k < tenths ? 255 : 64);
            c.drawRect(5 + k * 4, 4, 8 + k * 4, 12, paint);
        }
        paint.setAlpha(255);
    }

    /** A lying battery in thin lines with cut corners, filled with ten blocks. 57 x 17, with 4 around it for the glow. */
    private void cell(Canvas c, Item i, int tenths) {
        c.translate(4, 4);
        Path p = new Path();
        p.moveTo(4.6f, 0.6f);
        for (float[] q : new float[][]{{50.4f, 0.6f}, {54.4f, 4.6f}, {54.4f, 12.4f}, {50.4f, 16.4f}, {4.6f, 16.4f}, {0.6f, 12.4f}, {0.6f, 4.6f}}) {
            p.lineTo(q[0], q[1]);
        }
        p.close();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setColor(i.color);
        glow(() -> c.drawPath(p, paint), 1.6f);
        c.drawPath(p, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawRect(55, 5.5f, 57, 11.5f, paint);
        for (int k = 0; k < 10; k++) {
            paint.setAlpha(k < tenths ? 255 : 77);
            float x = 3 + 5 * k;
            p.reset(); // the outer corners of the first and the last block follow the outline
            p.moveTo(k == 0 ? x + 2 : x, 3);
            p.lineTo(k == 9 ? x + 2 : x + 4, 3);
            p.lineTo(x + 4, k == 9 ? 5 : 3);
            p.lineTo(x + 4, k == 9 ? 12 : 14);
            p.lineTo(k == 9 ? x + 2 : x + 4, 14);
            p.lineTo(k == 0 ? x + 2 : x, 14);
            p.lineTo(x, k == 0 ? 12 : 14);
            p.lineTo(x, k == 0 ? 5 : 3);
            p.close();
            c.drawPath(p, paint);
        }
        paint.setAlpha(255);
    }

    /** Part of a ring around the middle of the screen: steps above or left, battery below or right. */
    private void edge(Canvas c, Item i, int tenths) {
        boolean steps = i.kind == Kind.STEPS_BAR;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.BUTT);
        if (i.gauge == 3) { // a quarter, growing away from three o'clock
            RectF r = new RectF(-88.5f, -88.5f, 88.5f, 88.5f);
            c.translate(0, steps ? 98 : 0);
            float way = steps ? -1 : 1;
            paint.setStrokeWidth(13);
            paint.setColor(0xFF2A2A2A);
            c.drawArc(r, way * 2, way * 85, false, paint);
            paint.setStrokeWidth(10);
            paint.setColor(0xFF9C9C9C);
            c.drawArc(r, way * 3, way * 83, false, paint);
            paint.setColor(i.color);
            c.drawArc(r, way * 3, way * 8.3f * tenths, false, paint);
        } else { // beside the lower end, growing upwards
            RectF r = new RectF(-105, -105, 105, 105);
            c.translate(steps ? 89 : -23, -65);
            float way = steps ? 1 : -1;
            paint.setStrokeWidth(9);
            paint.setColor(i.color);
            paint.setAlpha(60);
            c.drawArc(r, 90 + way * 14, way * 36, false, paint);
            paint.setAlpha(255);
            c.drawArc(r, 90 + way * 14, way * 3.6f * tenths, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** A pixel is either there or not, so soft edges are mixed with the colour behind them, line by line. */
    private static Bitmap solid(Bitmap b, int[] behind) {
        if (behind == null) {
            return b;
        }
        int w = b.getWidth();
        int[] row = new int[w];
        for (int y = 0; y < b.getHeight(); y++) {
            int back = behind[Math.min(y, behind.length - 1)];
            b.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                int a = Color.alpha(row[x]);
                row[x] = a < 24 ? 0 : a == 255 ? row[x] : mix(back, row[x], a / 255f);
            }
            b.setPixels(row, 0, w, 0, y, w, 1);
        }
        return b;
    }

    private static final String[] WEEKDAYS_LONG = {"MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"};
    private static final String[] WEEKDAYS = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};

    /** Picture {@code n} of an item: the digit, the weekday, tenths of a meter, or the weather code - 1. */
    private Bitmap picture(Item i, int n, int[] behind) {
        switch (i.kind) {
            case WEEKDAY:
                if (curved(i)) {
                    return solid(make(CURVE, CURVE, c -> curve(c, i, names(i)[n])), behind);
                }
                return text(i, names(i)[n], weekday(i), behind);
            case BATTERY:
                if (i.extra) {
                    return solid(make(gaugeWidth(i), gaugeHeight(i), c -> gauge(c, i, n)), behind);
                }
                return solid(make(batteryWidth(i), batteryHeight(i), c -> battery(c, i, n)), behind);
            case STEPS_BAR:
                if (i.extra) {
                    return solid(make(gaugeWidth(i), gaugeHeight(i), c -> gauge(c, i, n)), behind);
                }
                return solid(make(12 * i.size, i.size, c -> {
                    float r = i.size / 2f;
                    paint.setColor(i.color);
                    paint.setAlpha(70);
                    c.drawRoundRect(0, 0, 12 * i.size, i.size, r, r, paint);
                    paint.setAlpha(255);
                    if (n > 0) {
                        c.drawRoundRect(0, 0, Math.max(i.size, 1.2f * i.size * n), i.size, r, r, paint);
                    }
                }), behind);
            case WEATHER:
                return solid(make(i.size, i.size, c -> weather(c, i, n + 1)), behind);
            case TEMPERATURE: // minus, digits, and the degree sign for Celsius and for Fahrenheit
                String s = n == 0 ? "-" : n > 10 ? DEGREE : DIGITS.substring(n - 1, n);
                return text(i, s, advance(i, s), behind);
            case STEPS:
            case HEART:
                return text(i, DIGITS.substring(n, n + 1), advance(i, DIGITS.substring(n, n + 1)), behind);
            default:
                return n == 10 ? text(i, i.extra ? ":" : " ", colon(i), behind)
                        : text(i, DIGITS.substring(n, n + 1), flush(i) ? inked(i, DIGITS.substring(n, n + 1)) : digit(i), behind);
        }
    }

    /** Text on whole pixel lines. For the file, also tries a few sideways shifts and keeps the one with the sharpest stems. */
    private Bitmap text(Item i, String s, int width, int[] behind) {
        float flushX = flush(i) ? flushX(i, s) : 0;
        Bitmap best = null;
        long sharpest = -1;
        for (int shift = 0; shift < (scale == 1 ? 4 : 1); shift++) {
            float part = (shift - 2) / 4f; // half a pixel to the left up to a quarter to the right
            Bitmap b = make(width, i.size + 2 + 2 * pad(i), c -> {
                c.translate(0, pad(i));
                font(i, i.size);
                paint.setColor(i.color);
                // In a large time in one line, a 1 with a foot: a narrow one leaves a hole and 10:09 looks off centre.
                if (s.equals("1") && i.size >= 30 && (i.kind == Kind.HOURS || i.kind == Kind.MINUTES) && item(Kind.MINUTES).extra) {
                    paint.setFontFeatureSettings("tnum");
                }
                if (pixel(i)) {
                    boolean big = bigPixels(i);
                    int k = pixelSize(i);
                    if (s.equals(":") && i.iconColor != 0) {
                        paint.setColor(i.iconColor);
                    }
                    int free = width - Pixels.width(s, big) * k;
                    int x = s.equals(":") ? big ? k : 0 : i.kind != Kind.WEEKDAY || i.align == LEFT ? 0 : i.align == CENTER ? free / 2 : free;
                    int y = 1 + (i.size - (big ? 9 : 5) * k) / 2;
                    if (!s.equals(" ")) {
                        int color = paint.getColor();
                        if (i.effect == GLITCH) { // the copies stay inside the digit's own picture: cyan 2 left, red 3 right
                            paint.setColor(0xFF2EE6F0);
                            Pixels.text(c, paint, s, big, x, y, k);
                            paint.setColor(0xFFD2080B);
                            Pixels.text(c, paint, s, big, x + 5, y, k);
                            x += 2;
                        } else if (i.effect == SHADOW) {
                            paint.setColor(0xFF882CD2);
                            Pixels.text(c, paint, s, big, x + 3, y + 3, k);
                        }
                        paint.setColor(color);
                        Pixels.text(c, paint, s, big, x, y, k);
                    }
                    return;
                }
                if (block(i) && s.length() == 1 && Character.isDigit(s.charAt(0))) {
                    c.translate((width - Math.round(i.size * 0.3f)) / 2, 1);
                    blockDigit(c, s.charAt(0) - '0', Math.round(i.size * 0.3f), i.size);
                    return;
                }
                float free = width - paint.measureText(s);
                int side = i.kind == Kind.WEEKDAY ? i.align : CENTER;
                // Flush text starts where it measurably does, unshifted: the sharper shift could move one line a pixel off the next.
                float x = flush(i) ? flushX
                        
                        : (side == LEFT ? 0 : side == CENTER ? free / 2 : free) + (scale == 1 ? part : 0);
                if (i.glow) {
                    glow(() -> c.drawText(s, x, i.size + 1, paint), i.size * 0.06f);
                }
                c.drawText(s, x, i.size + 1, paint);
            });
            long sharp = 0;
            if (scale == 1) {
                int[] p = new int[b.getWidth() * b.getHeight()];
                b.getPixels(p, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
                for (int v : p) {
                    long a = Color.alpha(v);
                    sharp += a * a; // full pixels count more than the same ink spread over two
                }
            }
            if (sharp > sharpest) {
                sharpest = sharp;
                best = b;
            }
        }
        return solid(best, behind);
    }

    /** On its own, the symbol fills up from the bottom. */
    private void battery(Canvas c, Item i, int tenths) {
        int color = low(i.color, tenths);
        symbol(c, 0, 0, i.size, color & 0xFFFFFF | 0x4D000000);
        int top = Math.round(i.size * (10 - tenths) / 10f);
        c.clipRect(0, top, batteryWidth(i), i.size);
        symbol(c, 0, 0, i.size, color);
    }

    /** Along the inner edge of the block at the upper left of the dial Quadrant, whose middle is the box's lower right corner. */
    private void curve(Canvas c, Item i, String s) {
        font(i, i.size);
        paint.setColor(i.color);
        paint.setLetterSpacing(0.06f);
        float r = 80 - i.size / 2f;
        Path p = new Path();
        p.addArc(88 - r, 88 - r, 88 + r, 88 + r, 180, 90);
        float length = (float) Math.PI / 2 * r;
        c.drawTextOnPath(s, p, (length - paint.measureText(s)) / 2, 0, paint);
        paint.setLetterSpacing(0);
    }

    /** Draws something once more, soft and half see-through; the thing itself goes on top. */
    private void glow(Runnable draw, float radius) {
        paint.setMaskFilter(new BlurMaskFilter(Math.max(1.2f, radius), BlurMaskFilter.Blur.NORMAL));
        paint.setAlpha(130);
        draw.run();
        paint.setMaskFilter(null);
        paint.setAlpha(255);
    }

    private static int low(int color, int tenths) {
        return tenths <= 1 ? 0xFFFF4A3D : color;
    }

    /** A small solid battery, standing up. */
    private void symbol(Canvas c, int x, int y, int height, int color) {
        int w = symbolWidth(height);
        int cap = Math.max(1, Math.round(height * 0.12f));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        int inset = Math.max(1, w / 4);
        Path p = new Path();
        p.addRect(x + inset, y, x + w - inset, y + cap, Path.Direction.CW);
        p.addRoundRect(x, y + cap, x + w, y + height, w * 0.18f, w * 0.18f, Path.Direction.CW);
        c.drawPath(p, paint);
    }

    /** Tall digits made of straight strokes with rounded corners. */
    private void blockDigit(Canvas c, int digit, int w, int h) {
        int t = Math.round(w * 0.39f); // whole pixels keep the stems sharp
        float l = t / 2f;
        float r = w - t / 2f;
        float top = t / 2f;
        float low = h - t / 2f;
        float m = h / 2f;
        float hook = h * 0.3f;
        Path p = new Path();
        switch (digit) {
            case 0: line(p, true, l, top, r, top, r, low, l, low); break;
            case 1:
                line(p, false, w * 0.62f, 0, w * 0.62f, h);
                line(p, false, 0, h * 0.135f, w * 0.62f, h * 0.135f);
                break;
            case 2: line(p, false, l, hook, l, top, r, top, r, h * 0.42f, l, h * 0.72f, l, low, w, low); break;
            case 3:
                line(p, false, l, hook, l, top, r, top, r, m, w * 0.35f, m);
                line(p, false, w * 0.35f, m, r, m, r, low, l, low, l, h - hook);
                break;
            case 4:
                line(p, false, l, 0, l, h * 0.68f, w, h * 0.68f);
                line(p, false, r, h * 0.28f, r, h);
                break;
            case 5: line(p, false, w, top, l, top, l, h * 0.43f, r, h * 0.43f, r, low, l, low, l, h - hook); break;
            case 6:
                line(p, false, r, hook, r, top, l, top, l, m);
                line(p, true, l, h * 0.43f, r, h * 0.43f, r, low, l, low);
                break;
            case 7: line(p, false, 0, top, r, top, r, h * 0.3f, w * 0.42f, h); break;
            case 8:
                line(p, true, l, top, r, top, r, m, l, m);
                line(p, true, l, m, r, m, r, low, l, low);
                break;
            default:
                line(p, true, l, top, r, top, r, h * 0.57f, l, h * 0.57f);
                line(p, false, r, m, r, low, l, low, l, h - hook);
                break;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setStrokeWidth(t);
        paint.setPathEffect(new android.graphics.CornerPathEffect(t * 0.62f));
        c.drawPath(p, paint);
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private static void line(Path p, boolean closed, float... xy) {
        // A closed one starts in the middle of a side, because the corner effect leaves the starting point sharp.
        float x = closed ? (xy[0] + xy[xy.length - 2]) / 2 : xy[0];
        float y = closed ? (xy[1] + xy[xy.length - 1]) / 2 : xy[1];
        p.moveTo(x, y);
        for (int i = closed ? 0 : 2; i < xy.length; i += 2) {
            p.lineTo(xy[i], xy[i + 1]);
        }
        if (closed) {
            p.close();
        }
    }

    /** 1 sunny, 2 cloudy, 3 overcast, 4 shower, 5 thunder, 6 light rain, 7 rain, 8 sleet, 9-10 snow, 11 sand, 12 fog, 13 unknown. */
    private void weather(Canvas c, Item i, int code) {
        c.scale(i.size / 24f, i.size / 24f); // drawn on a 24 x 24 grid
        boolean plain = i.iconColor != 0;
        int cloud = plain ? i.iconColor : Color.WHITE;
        int sun = plain ? i.iconColor : 0xFFFFC04D;
        int rain = plain ? i.iconColor : 0xFF5CB8FF;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2);
        if (code == 1) {
            paint.setColor(sun);
            c.drawCircle(12, 12, 5, paint);
            for (int k = 0; k < 8; k++) {
                c.save();
                c.rotate(k * 45, 12, 12);
                c.drawLine(12, 2, 12, 4.2f, paint);
                c.restore();
            }
            return;
        }
        if (code == 11 || code == 12) {
            paint.setColor(code == 11 ? sun : cloud);
            for (int k = 0; k < 4; k++) {
                c.drawLine(k % 2 == 0 ? 3 : 6, 5 + k * 4.7f, k % 2 == 0 ? 18 : 21, 5 + k * 4.7f, paint);
            }
            return;
        }
        if (code == 2 || code == 4) {
            paint.setColor(sun);
            c.drawCircle(16.5f, 7, 4.5f, paint);
        }
        paint.setColor(code == 2 || code == 4 || code == 13 ? cloud : plain ? i.iconColor : 0xFFC9D2DC);
        c.drawCircle(8, 12, 5, paint);
        c.drawCircle(14, 10.5f, 5.5f, paint);
        c.drawRoundRect(3, 10.5f, 22, 17, 3.2f, 3.2f, paint);
        if (code == 5) {
            paint.setColor(sun);
            Path p = new Path();
            p.moveTo(13, 14);
            p.lineTo(9, 20);
            p.lineTo(12, 20);
            p.lineTo(10.5f, 24);
            p.lineTo(16, 18);
            p.lineTo(13, 18);
            p.close();
            c.drawPath(p, paint);
        }
        int drops = code == 4 || code == 6 || code == 9 ? 2 : code == 7 || code == 8 || code == 10 ? 3 : 0;
        for (int k = 0; k < drops; k++) {
            float x = drops == 2 ? 9 + 7 * k : 7 + 5.5f * k;
            boolean snow = code >= 9 || code == 8 && k == 1;
            paint.setColor(snow ? cloud : rain);
            if (snow) {
                c.drawCircle(x, 21, 1.6f, paint);
            } else {
                c.drawLine(x, 19.5f, x - 1, 22.5f, paint);
            }
        }
    }

    // Hands: hour, minute, second. Box size, and where the screen's middle lies inside the box, as in the original face.
    private static final int[] HAND_BOX = {70, 110, 130};
    private static final int[][] HAND_MIDDLE = {{6, 64}, {8, 102}, {18, 112}};
    private static final int[] HAND_POSITION = {64, 68, 72};
    private static final int[] HAND_IMAGE = {23, 39, 56};

    /** One of 16 pictures for 0 to 90 degrees; the watch turns them for the other three quarters. */
    private Bitmap hand(int which, int step, int[] behind) {
        return solid(make(HAND_BOX[which], HAND_BOX[which], c -> hand(c, which, step)), behind);
    }

    private void hand(Canvas c, int which, int step) {
        paint.setStyle(Paint.Style.FILL);
        c.translate(HAND_MIDDLE[which][0], HAND_MIDDLE[which][1]);
        c.rotate(step * 6);
        paint.setColor(which == 2 ? secondColor : handColor);
        if (which == 2) {
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(hands == 2 || hands == 6 ? 1.6f : 2.2f);
            c.drawLine(0, hands == 6 ? 0 : 15, 0, hands == 6 ? -84 : hands == 4 || hands >= 7 ? -104 : -100, paint);
            c.drawCircle(0, 0, 4, paint);
            if (hands == 4 || hands >= 6) {
                paint.setColor(Color.BLACK);
                c.drawCircle(0, 0, 1.6f, paint);
            }
            return;
        }
        boolean hour = which == 0;
        float length = hour ? 54 : 88;
        float half = (hands == 2 ? 1.8f : hands == 1 ? 3.6f : 4.8f) - which * (hands == 2 ? 0.3f : 0.8f);
        switch (hands) {
            case 3: // widest near the tip, thin at the middle
                blade(c, 1.6f, half, length, 12);
                break;
            case 4: // long, with square ends
                c.drawRect(hour ? -2.5f : -2, hour ? -60 : -98, hour ? 2.5f : 2, 0, paint);
                break;
            case 5: // a thin line with a thick end
                c.drawRect(-0.8f, hour ? -20 : -72, 0.8f, 0, paint);
                c.drawRoundRect(hour ? -4.5f : -4, hour ? -44 : -99, hour ? 4.5f : 4, hour ? -16 : -70, 4, 4, paint);
                break;
            case 7: // thick with a white edge, on a thin white stem
                paint.setColor(Color.WHITE);
                c.drawRect(-1.2f, -20, 1.2f, 0, paint);
                c.drawRoundRect(-5.5f, hour ? -60 : -97, 5.5f, -15, 5.5f, 5.5f, paint);
                paint.setColor(handColor);
                c.drawRoundRect(-4, hour ? -58.5f : -95.5f, 4, -16.5f, 4, 4, paint);
                paint.setColor(0xFF8E8A88);
                break;
            case 9: // thin, round at the tip, from the middle out
                c.drawRoundRect(-2.8f, hour ? -64 : -102, 2.8f, 2.8f, 2.8f, 2.8f, paint);
                break;
            case 8: // straight with a point
                blade(c, hour ? 3.2f : 2.4f, hour ? 3.6f : 2.8f, hour ? 58 : 97, hour ? 8 : 7);
                break;
            default:
                c.drawRoundRect(-half, -length, half, hands == 1 ? 5 : 3, half, half, paint);
                break;
        }
        c.drawCircle(0, 0, hands == 9 ? 4.5f : hands == 4 || hands >= 7 ? 6 : hands == 5 ? 4 : 5, paint);
        if (hands == 5 && !hour) {
            paint.setColor(0xFFD6D6D6);
            c.drawCircle(0, 0, 2, paint);
        }
    }

    private void blade(Canvas c, float root, float wide, float length, float point) {
        Path p = new Path();
        p.moveTo(-root, 0);
        p.lineTo(-wide, -length + point);
        p.lineTo(0, -length);
        p.lineTo(wide, -length + point);
        p.lineTo(root, 0);
        p.close();
        c.drawPath(p, paint);
    }

    /** Some styles leave out hands. */
    private boolean has(int which) {
        return hands > 0 && (hands != 6 || which == 2) && (hands != 5 && hands != 9 || which != 2);
    }

    /** The face at a moment, put together as on the watch. @param scale pixels per point of its 240 x 280 screen */
    public synchronized Bitmap draw(int hour, int minute, int second, float scale) {
        this.scale = scale;
        try {
            return draw(hour, minute, second);
        } finally {
            this.scale = 1;
        }
    }

    /** A quick picture for while something is being moved. */
    public synchronized Bitmap drawDraft(int hour, int minute, int second, float scale) {
        draft = true;
        try {
            return draw(hour, minute, second, scale);
        } finally {
            draft = false;
        }
    }

    private Bitmap draw(int hour, int minute, int second) {
        Bitmap out = backdrop();
        Canvas c = new Canvas(out);
        c.scale(out.getWidth() / (float) W, out.getHeight() / (float) H);
        List<Item> order = new ArrayList<>(items);
        order.sort(java.util.Comparator.comparing(i -> i.kind != Kind.STEPS_BAR && i.kind != Kind.BATTERY)); // numbers on top of gauges
        for (Item i : order) {
            if (!i.on) {
                continue;
            }
            int[] behind = behind(i);
            int d = digit(i);
            switch (i.kind) {
                case HOURS: number(c, i, hour, i.x, d, behind); break;
                case MINUTES:
                case SECONDS:
                    stamp(c, picture(i, 10, behind), i.x, i.y - pad(i), colon(i));
                    number(c, i, i.kind == Kind.MINUTES ? minute : second, i.x + colon(i), d, behind);
                    break;
                case DAY: number(c, i, 9, i.x, d, behind); break;
                case STEPS: value(c, i, "6421", behind); break;
                case HEART: value(c, i, "72", behind); break;
                case TEMPERATURE: value(c, i, "24°", behind); break;
                default:
                    stamp(c, picture(i, i.kind == Kind.WEEKDAY ? 4 : i.kind == Kind.WEATHER ? 1 : 8, behind), i.x, i.y - pad(i),
                            bounds(i, true).width());
                    break;
            }
        }
        if (hands > 0) {
            int[] behind = behindHands();
            int[] at = {(hour % 12 * 60 + minute) / 12, minute, second};
            for (int w = 0; w < 3; w++) {
                if (!has(w)) {
                    continue;
                }
                c.save();
                c.rotate(at[w] / 15 * 90, W / 2f, H / 2f);
                stamp(c, hand(w, at[w] % 15, behind), W / 2 - HAND_MIDDLE[w][0], H / 2 - HAND_MIDDLE[w][1], HAND_BOX[w]);
                c.restore();
            }
        }
        return out;
    }

    private void number(Canvas c, Item i, int value, int x, int digit, int[] behind) {
        int first = flush(i) ? inked(i, String.valueOf(value / 10)) : digit;
        stamp(c, picture(i, value / 10, behind), x, i.y - pad(i), first);
        stamp(c, picture(i, value % 10, behind), x + first, i.y - pad(i), flush(i) ? inked(i, String.valueOf(value % 10)) : digit);
    }

    private void value(Canvas c, Item i, String s, int[] behind) {
        int x = start(i, value(i, false));
        for (int k = 0; k < s.length(); k++) {
            String one = s.substring(k, k + 1);
            int n = one.equals(DEGREE) ? 11 : DIGITS.indexOf(one) + (i.kind == Kind.TEMPERATURE ? 1 : 0);
            stamp(c, picture(i, n, behind), x, i.y - pad(i), advance(i, one));
            x += advance(i, one);
        }
    }

    /** Puts a picture at its place; {@code width} is in points, the height follows. */
    private void stamp(Canvas c, Bitmap b, int x, int y, int width) {
        float height = b.getHeight() * width / (float) b.getWidth();
        c.drawBitmap(b, null, new RectF(x, y, x + width, y + height), scale == 1 ? null : smooth);
    }

    // ------------------------------------------------------------------ file

    private static FaceFile.Picture pack(Bitmap b) {
        int[] p = new int[b.getWidth() * b.getHeight()];
        b.getPixels(p, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return new FaceFile.Picture(b.getWidth(), b.getHeight(), p);
    }

    /** Black at the left and right edge need not be stored, the screen is black there anyway. */
    private static FaceFile.Picture packScreen(Bitmap b) {
        FaceFile.Picture p = pack(b);
        for (int i = 0; i < p.pixels.length; i++) {
            p.pixels[i] = (p.pixels[i] & 0xF8FCF8) == 0 ? 0 : p.pixels[i];
        }
        return p;
    }

    private static int count(Kind k) {
        switch (k) {
            case WEEKDAY: return 14;
            case BATTERY:
            case STEPS_BAR:
            case MINUTES:
            case SECONDS: return 11;
            case WEATHER:
            case TEMPERATURE: return 13;
            default: return 10;
        }
    }

    /** The file for the watch. Slow enough to belong in the background. */
    public synchronized byte[] build() throws IOException {
        byte[] header;
        try (InputStream in = context.getResources().openRawResource(R.raw.face_header)) {
            header = in.readAllBytes();
        }
        FaceFile.Picture nothing = new FaceFile.Picture(4, 4, new int[16]); // for everything that is switched off
        FaceFile.Picture[] images = new FaceFile.Picture[FaceBuilder.IMAGES];
        java.util.Arrays.fill(images, nothing);
        Map<Integer, int[]> positions = new HashMap<>();
        Map<Integer, Integer> codes = new HashMap<>();
        images[55] = packScreen(listPicture()); // first, because it draws the background at another scale
        images[0] = packScreen(backdrop());
        for (Item i : items) {
            positions.put(i.kind.position, i.on ? new int[]{i.x, i.y - pad(i)} : new int[]{0, 0});
            if (i.kind.isValue()) {
                codes.put(i.kind.alignment(), i.align);
            }
            int[] behind = behind(i);
            for (int n = 0; n < count(i.kind) && i.on; n++) {
                // Weekdays come in pairs, for the watch's two languages.
                images[i.kind.image + n] = pack(picture(i, i.kind == Kind.WEEKDAY ? n / 2 : n, behind));
            }
            if (i.kind == Kind.WEATHER && i.on) {
                for (int n = 0; n < WEATHER_IMAGE.length; n++) {
                    images[WEATHER_IMAGE[n]] = pack(picture(i, n, behind));
                }
            }
        }
        int[] behind = behindHands();
        for (int w = 0; w < 3; w++) {
            positions.put(HAND_POSITION[w], new int[]{W / 2 - HAND_MIDDLE[w][0], H / 2 - HAND_MIDDLE[w][1]});
            for (int s = 0; s < 16 && has(w); s++) {
                images[HAND_IMAGE[w] + s] = pack(hand(w, s, behind));
            }
        }
        byte[] file = FaceBuilder.build(header, images, positions, codes);
        if (file.length > KNOWN_SIZE) {
            // The picture for the watch's own list is the one thing that can be spared: show it smaller, on black.
            for (float small : new float[]{0.45f, 0.3f}) {
                if (file.length > KNOWN_SIZE) {
                    Bitmap b = draw(10, 9, 36, small);
                    changed();
                    int[] p = new int[160 * 187];
                    b.getPixels(p, (187 - b.getHeight()) / 2 * 160 + (160 - b.getWidth()) / 2, 160, 0, 0, b.getWidth(), b.getHeight());
                    images[55] = new FaceFile.Picture(160, 187, p);
                    file = FaceBuilder.build(header, images, positions, codes);
                }
            }
            if (file.length > KNOWN_SIZE) { // next, the weekdays for a watch set to Chinese
                for (int n = 0; n < 14; n += 2) {
                    images[Kind.WEEKDAY.image + n] = nothing;
                }
                file = FaceBuilder.build(header, images, positions, codes);
            }
        }
        return file;
    }

    /** The picture of each weather code from 1; the header's own table at 296 points to them. */
    private static final int[] WEATHER_IMAGE = {73, 72, 77, 80, 83, 82, 75, 81, 74, 76, 79, 78, 84};

    private Bitmap listPicture() {
        Bitmap b = draw(10, 9, 36, 187f / H);
        changed();
        return Bitmap.createBitmap(b, 0, 0, 160, 187);
    }

    // -------------------------------------------------------------- starters

    private Item put(Kind kind, int cx, int cy, int size, int color, boolean extra) {
        Item i = item(kind);
        i.on = true;
        i.size = size;
        i.color = color;
        i.extra = extra;
        center(i, cx, cy);
        return i;
    }

    private static FaceDesign start(Context c, String name, int background, int color1, int color2, int font) {
        FaceDesign d = new FaceDesign(c);
        d.name = name;
        d.background = background;
        d.color1 = color1;
        d.color2 = color2;
        d.font = font;
        return d;
    }

    /** Weekday and date side by side with an even gap; the pair is centred for a weekday of average length. */
    private void date(int cx, int cy, int size, int weekdayColor, int dayColor) {
        Item w = put(Kind.WEEKDAY, cx, cy, size, weekdayColor, false);
        Item d = put(Kind.DAY, cx, cy, size, dayColor, false);
        w.align = RIGHT;
        font(w, size);
        float mean = 0;
        for (String s : WEEKDAYS) {
            mean += paint.measureText(s) / WEEKDAYS.length;
        }
        int gap = Math.max(3, Math.round(size * 0.42f));
        d.x = Math.round(cx - (mean + gap + 2 * digit(d)) / 2 + mean + gap) - 1; // a short name leaves room on the left
        w.x = d.x - gap - weekday(w);
    }

    /** An empty face with just the time. */
    public static FaceDesign blank(Context c) {
        FaceDesign d = start(c, "My face", 0, Color.BLACK, 0xFF5A2416, 2);
        d.put(Kind.HOURS, 80, 140, 54, Color.WHITE, false);
        d.put(Kind.MINUTES, 160, 140, 54, Color.WHITE, true);
        d.timeInLine(120, 140);
        return d;
    }

    /** Switches an item on, in the middle if it has never been placed. */
    public void show(Item i, boolean on) {
        i.on = on;
        if (on && i.x == 0 && i.y == 0) {
            i.extra = i.kind == Kind.STEPS || i.kind == Kind.HEART;
            center(i, W / 2, 220);
        }
    }

    /** Finished designs to start from. */
    public static List<FaceDesign> starters(Context c) {
        List<FaceDesign> out = new ArrayList<>();
        int white = Color.WHITE;
        // Everything between the same two margins; the date first, because its width never changes.
        FaceDesign d = start(c, "Sprint", 0, Color.BLACK, 0xFF222222, 3);
        int lime = 0xFFD4F53C;
        int left = 24;
        int right = W - left;
        int tall = 60;
        do {
            d.put(Kind.HOURS, 80, 110, --tall, lime, false);
            d.put(Kind.MINUTES, 160, 110, tall, white, true);
        } while (d.bounds(d.item(Kind.HOURS), false).width() + d.bounds(d.item(Kind.MINUTES), false).width() > right - left);
        d.timeInLine(120, 104);
        d.put(Kind.SECONDS, 120, 156, 22, 0xFFA8A29F, false);
        Item day = d.put(Kind.DAY, 60, 42, 17, white, false);
        day.x = left;
        Item weekday = d.put(Kind.WEEKDAY, 110, 42, 17, lime, false);
        weekday.align = LEFT;
        weekday.x = left + 2 * d.digit(day) + 8;
        Item battery = d.put(Kind.BATTERY, 196, 42, 18, white, false);
        battery.x = right - batteryWidth(battery);
        d.put(Kind.STEPS_BAR, 120, 204, 16, lime, false);
        d.item(Kind.STEPS).align = LEFT;
        Item steps = d.put(Kind.STEPS, 72, 242, 17, white, true);
        steps.x = left + steps.size + 4;
        d.item(Kind.HEART).align = RIGHT;
        Item heart = d.put(Kind.HEART, 180, 242, 17, white, true);
        heart.x = right - heart.size - 4;
        out.add(d);
        return out;
    }

    /** Yellow to blue, clockwise from the lower left. */
    private static Shader fade(float x, float y) {
        SweepGradient s = new SweepGradient(x, y, new int[]{0xFFE6FF7A, 0xFF8FDBFF, 0xFF8FDBFF}, new float[]{0, 0.6f, 1});
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setRotate(120, x, y);
        s.setLocalMatrix(m);
        return s;
    }

    public String sizeNote(int bytes) {
        return bytes <= KNOWN_SIZE ? null : String.format(Locale.getDefault(), "At %d KB it is larger than the largest face "
                + "known to work on your watch (%d KB), so the watch may refuse it.", bytes / 1024, KNOWN_SIZE / 1024);
    }
}
