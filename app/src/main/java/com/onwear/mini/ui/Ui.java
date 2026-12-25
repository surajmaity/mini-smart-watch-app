package com.onwear.mini.ui;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.text.LineBreaker;
import android.os.Build;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.HapticFeedbackConstants;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.CompoundButton;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.onwear.mini.R;

import java.util.Calendar;
import java.util.Date;
import java.util.function.IntConsumer;

/**
 * The building blocks every screen is made of.
 *
 * <p>Text is 12, 14, 16, 20 or 28 sp, numbers are 32, 40 or 60. Cards begin 16 dp from the edge of the screen; text outside
 * them 4 dp further in, text inside them 18 dp.
 */
final class Ui {

    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Ui() {
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** For text a view draws itself. */
    static float sp(Context c, float v) {
        return android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics());
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout line(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams size(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    /** Takes a share of the free width. */
    static LinearLayout.LayoutParams share() {
        return new LinearLayout.LayoutParams(0, WRAP, 1);
    }

    static <T extends View> T margins(T v, float left, float top, float right, float bottom) {
        ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
        Context c = v.getContext();
        p.setMargins(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom));
        return v;
    }

    static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED); // no single word left on the last line
        t.setTextColor(c.getColor(color));
        return t;
    }

    /** A large, light number. */
    static TextView number(Context c, CharSequence s, float sp) {
        TextView t = text(c, s, sp, R.color.text);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        t.setFontFeatureSettings("tnum");
        t.setIncludeFontPadding(false);
        return t;
    }

    /** Moves a large number left by the room its digits leave beside them, so that it lines up with the text around it. */
    static TextView flush(TextView number) {
        Rect r = new Rect();
        number.getPaint().getTextBounds("0", 0, 1, r); // always the same digit, so it stays put when the number changes
        number.setTranslationX(-r.left);
        return number;
    }

    /** Makes the text smaller if it would be wider than that many pixels. */
    static void fit(TextView t, CharSequence longest, float sp, float width) {
        t.setTextSize(sp);
        float needed = Layout.getDesiredWidth(longest, t.getPaint());
        if (needed > width) {
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.getTextSize() * width / needed);
        }
    }

    /** Sets the units of "7 h 12 min" or "4.73 km" smaller and in grey, so that the digits lead. */
    static CharSequence units(Context c, String s, float scale) {
        SpannableString out = new SpannableString(s);
        for (int i = 0; i < s.length(); i++) {
            int from = i;
            while (i < s.length() && (Character.isLetter(s.charAt(i)) || " %".indexOf(s.charAt(i)) >= 0)) {
                i++;
            }
            if (i > from) {
                out.setSpan(new RelativeSizeSpan(scale), from, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(c.getColor(R.color.muted)), from, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return out;
    }

    /**
     * Draws the screen behind the system bars, but keeps its content clear of the camera and the clock, and {@code lowest}
     * clear of the gesture bar. The keyboard takes its room from the whole screen.
     */
    static void edgeToEdge(Activity a, View root, View lowest) {
        a.getWindow().setDecorFitsSystemWindows(false);
        int bottom = lowest.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, all) -> {
            Insets bars = all.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int keyboard = all.getInsets(WindowInsets.Type.ime()).bottom;
            v.setPadding(bars.left, bars.top, bars.right, keyboard);
            lowest.setPadding(lowest.getPaddingLeft(), lowest.getPaddingTop(), lowest.getPaddingRight(),
                    bottom + (keyboard > 0 ? 0 : bars.bottom));
            return WindowInsets.CONSUMED;
        });
    }

    // ------------------------------------------------------------------ feel

    static void tick(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    /** Gives way a little under the finger. */
    static void press(View v) {
        StateListAnimator a = new StateListAnimator();
        a.addState(new int[]{android.R.attr.state_pressed}, scale(v, 0.97f));
        a.addState(new int[0], scale(v, 1));
        v.setStateListAnimator(a);
    }

    private static Animator scale(View v, float to) {
        return ObjectAnimator.ofPropertyValuesHolder(v, PropertyValuesHolder.ofFloat(View.SCALE_X, to),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, to)).setDuration(120);
    }

    // --------------------------------------------------------------- blocks

    /** Medium weight, for titles. */
    static TextView title(Context c, CharSequence s, float sp) {
        TextView t = text(c, s, sp, R.color.text);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** Tiles get a soft sheen and a hairline edge, coral surfaces a gradient; other colors are flat. */
    static Drawable rounded(Context c, int color, float radius, boolean pressable) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(c, radius));
        if (color == R.color.tile) {
            d.setOrientation(GradientDrawable.Orientation.TL_BR);
            d.setColors(new int[]{c.getColor(R.color.tile), c.getColor(R.color.tile_low)});
            d.setStroke(Math.max(1, dp(c, 0.7f)), c.getColor(R.color.line));
        } else if (color == R.color.coral) {
            d.setOrientation(GradientDrawable.Orientation.TL_BR);
            d.setColors(new int[]{c.getColor(R.color.coral_light), c.getColor(R.color.coral)});
        } else {
            d.setColor(c.getColor(color));
        }
        return pressable ? new RippleDrawable(ColorStateList.valueOf(c.getColor(R.color.pressed)), d, null) : d;
    }

    /** A group of rows on one dark tile. */
    static LinearLayout card(LinearLayout parent) {
        Context c = parent.getContext();
        LinearLayout card = column(c);
        card.setBackground(rounded(c, R.color.tile, 24, false));
        card.setClipToOutline(true);
        parent.addView(card, size(MATCH, WRAP));
        margins(card, 0, 0, 0, 12);
        return card;
    }

    static void section(LinearLayout parent, String title) {
        TextView t = title(parent.getContext(), title, 14);
        t.setTextColor(parent.getContext().getColor(R.color.muted));
        t.setAccessibilityHeading(true);
        parent.addView(t, size(MATCH, WRAP));
        margins(t, 4, 18, 4, 10);
    }

    static void note(LinearLayout parent, String s) {
        TextView t = text(parent.getContext(), s, 14, R.color.muted);
        t.setLineSpacing(0, 1.15f);
        parent.addView(t, size(MATCH, WRAP));
        margins(t, 4, 4, 4, 12);
    }

    /** One line of a card: title, optional second line, and a value or a view at the end. */
    static LinearLayout row(LinearLayout card, String title, String below, View end, View.OnClickListener click) {
        return row(card, null, title, below, end, click);
    }

    /** @param start a picture before the words, with its size set, or null */
    static LinearLayout row(LinearLayout card, View start, String title, String below, View end, View.OnClickListener click) {
        Context c = card.getContext();
        if (card.getChildCount() > 0) {
            View divider = new View(c);
            divider.setBackgroundColor(c.getColor(R.color.line));
            card.addView(divider, size(MATCH, Math.max(1, dp(c, 0.5f))));
            margins(divider, 18, 0, 18, 0);
            if (start != null) { // starts where the words do
                ((LinearLayout.LayoutParams) divider.getLayoutParams()).leftMargin += start.getLayoutParams().width + dp(c, 14);
            }
        }
        LinearLayout row = line(c);
        row.setMinimumHeight(dp(c, 60));
        row.setPadding(dp(c, 18), dp(c, 10), dp(c, 18), dp(c, 10));
        if (start != null) {
            row.addView(start);
            margins(start, 0, 0, 14, 0);
        }
        LinearLayout words = column(c);
        words.addView(text(c, title, 16, R.color.text));
        if (below != null && !below.isEmpty()) {
            TextView b = text(c, below, 14, R.color.muted);
            words.addView(b);
            margins(b, 0, 2, 0, 0);
        }
        row.addView(words, share());
        if (end != null) {
            row.addView(end, size(WRAP, WRAP));
            margins(end, 12, 0, 0, 0);
        }
        if (click != null && !(end instanceof Switch)) {
            ImageView more = image(c, R.drawable.ic_next, R.color.coral_mid);
            row.addView(more, size(dp(c, 18), dp(c, 18)));
            margins(more, 6, 0, -4, 0);
        }
        if (click != null) {
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(c.getColor(R.color.pressed)), null,
                    new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
            row.setOnClickListener(click);
        }
        card.addView(row, size(MATCH, WRAP));
        return row;
    }

    static LinearLayout row(LinearLayout card, String title, String below, String value, View.OnClickListener click) {
        return row(card, title, below, value(card.getContext(), value), click);
    }

    /** What stands at the end of a row; as large as the title, so that both share a baseline. */
    static TextView value(Context c, String value) {
        TextView v = text(c, value == null ? "" : value, 16, R.color.muted);
        if (value != null && !value.contains("-")) { // equal digits would also widen the hyphen of "24-hour"
            v.setFontFeatureSettings("tnum");
        }
        v.setGravity(Gravity.END);
        v.setMaxWidth(dp(c, 180));
        return v;
    }

    static Switch toggle(LinearLayout card, String title, String below, boolean on,
                         CompoundButton.OnCheckedChangeListener changed) {
        Context c = card.getContext();
        Switch s = switchView(c, on, title);
        row(card, title, below, s, v -> s.toggle());
        s.setOnCheckedChangeListener(changed);
        return s;
    }

    static Switch switchView(Context c, boolean on, String description) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(dp(c, 28), dp(c, 28));
        thumb.setStroke(dp(c, 8), 0); // clear, so that the disc is 20 dp wide and 4 dp away from the edge
        thumb.setColor(new ColorStateList(states, new int[]{c.getColor(R.color.black), c.getColor(R.color.muted)}));
        GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(dp(c, 14));
        track.setSize(dp(c, 48), dp(c, 28));
        track.setColor(new ColorStateList(states, new int[]{c.getColor(R.color.coral), c.getColor(R.color.line)}));
        track.setStroke(dp(c, 1), new ColorStateList(states, new int[]{0, c.getColor(R.color.outline)}));
        Switch s = new Switch(c) {
            @Override
            public void toggle() { // by a finger, on the switch or on its row
                performHapticFeedback(Build.VERSION.SDK_INT < 34 ? HapticFeedbackConstants.CLOCK_TICK
                        : isChecked() ? HapticFeedbackConstants.TOGGLE_OFF : HapticFeedbackConstants.TOGGLE_ON);
                super.toggle();
            }
        };
        s.setThumbDrawable(thumb);
        s.setTrackDrawable(track);
        s.setThumbTintList(null);
        s.setTrackTintList(null);
        s.setSwitchMinWidth(dp(c, 48));
        s.setBackground(null);
        s.setChecked(on);
        s.setContentDescription(description);
        return s;
    }

    static ImageView image(Context c, int drawable, int color) {
        ImageView v = new ImageView(c);
        v.setImageResource(drawable);
        v.setImageTintList(ColorStateList.valueOf(c.getColor(color)));
        return v;
    }

    /** A coral icon on a tinted disc. */
    static ImageView badge(Context c, int drawable, float dp) {
        ImageView v = image(c, drawable, R.color.coral);
        v.setBackground(rounded(c, R.color.coral_tint, dp / 2, false));
        int pad = dp(c, dp * 0.26f);
        v.setPadding(pad, pad, pad, pad);
        v.setLayoutParams(size(dp(c, dp), dp(c, dp)));
        return v;
    }

    /** A thin bar, filled from the left. */
    static View bar(Context c, float fraction) {
        float f = Math.max(0, Math.min(1, fraction));
        LinearLayout bar = new LinearLayout(c);
        bar.setBackground(rounded(c, R.color.coral_tint, 2, false));
        View fill = new View(c);
        fill.setBackground(rounded(c, R.color.coral, 2, false));
        bar.addView(fill, new LinearLayout.LayoutParams(0, MATCH, f));
        bar.addView(new View(c), new LinearLayout.LayoutParams(0, MATCH, 1 - f));
        bar.setLayoutParams(size(MATCH, dp(c, 4)));
        return bar;
    }

    /** What a screen shows when it has nothing to list. */
    static void empty(LinearLayout parent, int icon, String title, String below) {
        Context c = parent.getContext();
        LinearLayout box = column(c);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(badge(c, icon, 88));
        TextView t = title(c, title, 18);
        t.setGravity(Gravity.CENTER);
        box.addView(t, size(MATCH, WRAP));
        margins(t, 0, 22, 0, 0);
        if (below != null) {
            TextView b = text(c, below, 14, R.color.muted);
            b.setGravity(Gravity.CENTER);
            b.setLineSpacing(0, 1.15f);
            box.addView(b, size(MATCH, WRAP));
            margins(b, 24, 8, 24, 0);
        }
        parent.addView(box, size(MATCH, WRAP));
        margins(box, 0, 72, 0, 32);
    }

    /** Dark tiles, two per line; a last one alone gets the whole width. */
    static final class Tiles {
        private final LinearLayout parent;
        private LinearLayout line;

        Tiles(LinearLayout parent) {
            this.parent = parent;
        }

        Tile add(int icon, String name, View.OnClickListener click) {
            Context c = parent.getContext();
            Tile tile = new Tile(c, icon, name);
            tile.setBackground(rounded(c, R.color.tile, 24, click != null));
            if (click != null) {
                tile.setOnClickListener(click);
                press(tile);
            }
            boolean first = line == null;
            if (first) {
                line = new LinearLayout(c);
                parent.addView(line, size(MATCH, WRAP));
                margins(line, 0, 0, 0, 12);
            }
            line.addView(tile, new LinearLayout.LayoutParams(0, MATCH, 1));
            margins(tile, first ? 0 : 12, 0, 0, 0);
            if (!first) {
                line = null;
            }
            return tile;
        }
    }

    /** A name, a large value, a line below it and maybe a small picture. The value can change in place. */
    static final class Tile extends LinearLayout {
        private final TextView value;
        private final TextView unit;
        private final TextView below;
        private View extra;

        private Tile(Context c, int icon, String name) {
            super(c);
            setOrientation(VERTICAL);
            int pad = dp(c, 18);
            setPadding(pad, pad, pad, pad);
            LinearLayout head = line(c);
            head.addView(badge(c, icon, 30));
            TextView n = text(c, name, 14, R.color.muted);
            head.addView(n, share());
            margins(n, 10, 0, 0, 0);
            addView(head, size(MATCH, WRAP));
            LinearLayout v = new LinearLayout(c);
            value = flush(number(c, "", 32));
            v.addView(value);
            unit = text(c, "", 14, R.color.muted);
            v.addView(unit);
            margins(unit, 4, 0, 0, 0);
            addView(v);
            margins(v, 0, 16, 0, 0);
            below = text(c, "", 12, R.color.muted);
            addView(below);
            margins(below, 0, 6, 0, 0);
        }

        /** @param below null for none */
        Tile set(String value, String unit, String below) {
            this.value.setText(value);
            this.unit.setText(unit);
            this.below.setText(below);
            this.below.setVisibility(below == null ? GONE : VISIBLE);
            return this;
        }

        /** @param picture replaces the one before; null for none */
        void picture(View picture, float height) {
            if (extra != null) {
                removeView(extra);
            }
            extra = picture;
            if (picture != null) {
                addView(picture, size(MATCH, dp(getContext(), height)));
                margins(picture, 0, 12, 0, 0);
            }
        }
    }

    /** Choices side by side, one selected; scrolls if they don't fit. */
    static void chips(LinearLayout parent, String[] names, int selected, IntConsumer chosen) {
        Context c = parent.getContext();
        LinearLayout line = line(c);
        HorizontalScrollView scroll = strip(parent, line);
        for (int i = 0; i < names.length; i++) {
            int index = i;
            TextView t = text(c, names[i], 16, i == selected ? R.color.black : R.color.text);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(c, 48));
            t.setMinWidth(dp(c, 60));
            t.setPadding(dp(c, 18), 0, dp(c, 18), 0);
            t.setSelected(i == selected);
            t.setBackground(rounded(c, i == selected ? R.color.coral : R.color.tile, 24, true));
            t.setOnClickListener(v -> chosen.accept(index));
            line.addView(t, size(WRAP, WRAP));
            margins(t, 0, 0, 8, 0);
            if (i == selected) {
                scroll.post(() -> scroll.scrollTo(Math.max(0, t.getRight() - scroll.getWidth() + dp(c, 60)), 0));
            }
        }
    }

    private static final int[] COLORS = {0xFFFFFFFF, 0xFFA8A29F, 0xFF4A4644, 0xFF000000, 0xFFF0997B, 0xFFE0705A, 0xFFE5383B,
            0xFFFF8A00, 0xFFFFC04D, 0xFFD4F53C, 0xFF4CD471, 0xFF5CE0C0, 0xFF1C5A63, 0xFF5CB8FF, 0xFF2F6BFF, 0xFF1B1F5E,
            0xFF8B5CF6, 0xFFF472B6, 0xFF5A2416, 0xFFEFE6DA};
    private static final String[] COLOR_NAMES = {"White", "Grey", "Dark grey", "Black", "Coral", "Terracotta", "Red", "Orange",
            "Amber", "Lime", "Green", "Mint", "Teal", "Sky", "Blue", "Navy", "Violet", "Pink", "Brown", "Cream"};

    static void colors(LinearLayout parent, String title, int selected, IntConsumer chosen) {
        Context c = parent.getContext();
        section(parent, title);
        LinearLayout line = line(c);
        HorizontalScrollView scroll = strip(parent, line);
        for (int i = 0; i < COLORS.length; i++) {
            int color = COLORS[i];
            boolean on = (color & 0xFFFFFF) == (selected & 0xFFFFFF);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(color);
            dot.setStroke(Math.max(1, dp(c, 1)), c.getColor(R.color.pressed));
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setStroke(dp(c, 2), on ? c.getColor(R.color.coral) : 0);
            View v = new View(c);
            v.setBackground(new LayerDrawable(new Drawable[]{ring, new InsetDrawable(dot, dp(c, 5))}));
            v.setContentDescription(COLOR_NAMES[i]);
            v.setSelected(on);
            v.setOnClickListener(x -> chosen.accept(color));
            line.addView(v, size(dp(c, 44), dp(c, 44)));
            margins(v, 0, 0, 6, 0);
            if (on) {
                scroll.post(() -> scroll.scrollTo(Math.max(0, v.getRight() - scroll.getWidth() + dp(c, 60)), 0));
            }
        }
    }

    private static HorizontalScrollView strip(LinearLayout parent, LinearLayout line) {
        HorizontalScrollView s = new HorizontalScrollView(parent.getContext());
        s.setHorizontalScrollBarEnabled(false);
        s.setHorizontalFadingEdgeEnabled(true);
        s.addView(line);
        parent.addView(s, size(MATCH, WRAP));
        margins(s, 0, 0, 0, 8);
        return s;
    }

    static void slider(LinearLayout parent, String title, int min, int max, int value, IntConsumer moved) {
        Context c = parent.getContext();
        section(parent, title);
        SeekBar s = new SeekBar(c);
        s.setMin(min);
        s.setMax(max);
        s.setProgress(value);
        s.setContentDescription(title);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int v, boolean byUser) {
                if (byUser) {
                    moved.accept(v);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        parent.addView(s, size(MATCH, dp(c, 44)));
    }

    static TextView button(LinearLayout parent, String label, boolean primary, View.OnClickListener click) {
        Context c = parent.getContext();
        TextView b = text(c, label, 16, primary ? R.color.black : R.color.text);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 54));
        b.setPadding(dp(c, 20), dp(c, 8), dp(c, 20), dp(c, 8));
        b.setBackground(rounded(c, primary ? R.color.coral : R.color.tile, 27, true));
        b.setOnClickListener(v -> {
            if (primary) {
                tick(v);
            }
            click.onClick(v);
        });
        press(b);
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(host, i);
                i.setClassName("android.widget.Button");
            }
        });
        parent.addView(b, size(MATCH, WRAP));
        margins(b, 0, 8, 0, 8);
        return b;
    }

    static ImageButton icon(Context c, int drawable, String description, View.OnClickListener click) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(drawable);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setContentDescription(description);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(c.getColor(R.color.pressed)), null, null));
        b.setOnClickListener(click);
        b.setLayoutParams(size(dp(c, 48), dp(c, 48)));
        return b;
    }

    // --------------------------------------------------------------- dialogs

    static void confirm(Context c, String title, String message, String action, Runnable yes) {
        new AlertDialog.Builder(c).setTitle(title).setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(action, (d, w) -> yes.run())
                .show();
    }

    static void choose(Context c, String title, String[] options, int selected, IntConsumer chosen) {
        new AlertDialog.Builder(c).setTitle(title)
                .setSingleChoiceItems(options, selected, (d, which) -> {
                    d.dismiss();
                    if (which != selected) {
                        chosen.accept(which);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Wheel from min to max in steps. */
    static void pickNumber(Context c, String title, int min, int max, int step, int value, String unit,
                           IntConsumer chosen) {
        NumberPicker p = new NumberPicker(c);
        String[] labels = new String[(max - min) / step + 1];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = String.format(java.util.Locale.getDefault(), "%,d", min + i * step) + (unit.isEmpty() ? "" : " " + unit);
        }
        if (title.equals("Birth year")) {
            for (int i = 0; i < labels.length; i++) {
                labels[i] = String.valueOf(min + i);
            }
        }
        p.setMinValue(0);
        p.setMaxValue(labels.length - 1);
        p.setDisplayedValues(labels);
        p.setWrapSelectorWheel(false);
        p.setValue(Math.max(0, Math.min(labels.length - 1, Math.round((value - min) / (float) step))));
        p.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        new AlertDialog.Builder(c).setTitle(title).setView(p)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> chosen.accept(min + p.getValue() * step))
                .show();
    }

    static void pickTime(Context c, int minutes, IntConsumer chosen) {
        new TimePickerDialog(c, (v, h, m) -> chosen.accept(h * 60 + m), minutes / 60, minutes % 60,
                DateFormat.is24HourFormat(c)).show();
    }

    // ---------------------------------------------------------------- format

    static String time(Context c, int minutes) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, minutes / 60);
        cal.set(Calendar.MINUTE, minutes % 60);
        return time(c, cal.getTimeInMillis());
    }

    static String time(Context c, long millis) {
        return DateFormat.getTimeFormat(c).format(new Date(millis));
    }

    static String count(long n) {
        return String.format(java.util.Locale.getDefault(), "%,d", n);
    }

    static String distance(Context c, float km) {
        boolean miles = com.onwear.mini.data.Prefs.imperial(c);
        return String.format(java.util.Locale.getDefault(), "%.2f %s", miles ? km * 0.62137f : km, miles ? "mi" : "km");
    }

    /** "7 h 12 min" */
    static String duration(int minutes) {
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
    }

    /** "12 min ago", "14:05", or a date. */
    static String ago(Context c, long then) {
        long minutes = (System.currentTimeMillis() - then) / 60000;
        if (minutes < 1) {
            return "Just now";
        }
        if (minutes < 60) {
            return minutes + " min ago";
        }
        return android.text.format.DateUtils.isToday(then) ? time(c, then)
                : android.text.format.DateUtils.formatDateTime(c, then, android.text.format.DateUtils.FORMAT_SHOW_DATE
                | android.text.format.DateUtils.FORMAT_ABBREV_ALL);
    }
}
