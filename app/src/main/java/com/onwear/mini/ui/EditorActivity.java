package com.onwear.mini.ui;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.dial.FaceDesign;
import com.onwear.mini.dial.FaceDesign.Item;
import com.onwear.mini.dial.FaceStore;

/** Designs a face: the picture on top reacts to touch, the controls below change the rest. Saves by itself. */
public class EditorActivity extends Page {

    private static final int PICK_PHOTO = 1;
    private static final String[] TABS = {"Items", "Background", "Dial"};

    private FaceStore store;
    private FaceDesign design;
    private String key;
    private boolean changed;
    private Board board;
    private Item selected;
    private int tab;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("Edit face");
        store = new FaceStore(this);
        key = state == null ? getIntent().getStringExtra("key") : state.getString("key");
        tab = state == null ? 0 : state.getInt("tab");
        try {
            design = key == null ? FaceDesign.blank(this) : store.load(key);
        } catch (Exception e) {
            android.util.Log.w("Editor", "can't open", e);
            toast("This design can't be opened");
            design = FaceDesign.blank(this);
            key = null;
        }
        board = new Board();
        ((LinearLayout) header.getParent()).addView(board, 1, Ui.size(Ui.MATCH, Ui.dp(this, 320)));
        android.widget.TextView done = Ui.title(this, "Done", 16);
        done.setTextColor(getColor(R.color.coral));
        done.setGravity(android.view.Gravity.CENTER);
        done.setOnClickListener(v -> finish());
        header.addView(done, Ui.size(Ui.dp(this, 72), Ui.dp(this, 48)));
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("key", key);
        state.putInt("tab", tab);
    }

    /** The first change makes a starter or an empty face the user's own. */
    private void touched() {
        changed = true;
        if (key == null || FaceStore.isStarter(key)) {
            key = FaceStore.newKey();
        }
        setResult(RESULT_OK, new Intent().putExtra("key", key));
    }

    private void change(Runnable r) {
        touched();
        r.run();
        design.changed();
        board.redraw();
    }

    /** Also redraws the controls, after which a finger on a slider would lose it. */
    private void changeAll(Runnable r) {
        change(r);
        rebuild();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (changed) {
            try {
                store.save(key, design);
                changed = false;
            } catch (Exception e) {
                android.util.Log.w("Editor", "not saved", e);
                toast("Couldn't save the design");
            }
        }
    }

    // -------------------------------------------------------------- controls

    @Override
    protected void build() {
        Ui.chips(body, TABS, tab, i -> {
            tab = i;
            selected = null;
            board.redraw();
            rebuild();
        });
        if (tab == 0) {
            items();
        } else if (tab == 1) {
            background();
        } else {
            dial();
        }
    }

    private void items() {
        if (selected != null) {
            Item i = selected;
            Ui.section(body, i.kind.label);
            LinearLayout card = Ui.card(body);
            if (i.kind.extra() != null) {
                Ui.toggle(card, i.kind.extra(), null, i.extra, (b, on) -> change(() -> design.resize(() -> i.extra = on)));
            }
            if (i.kind == FaceDesign.Kind.STEPS || i.kind == FaceDesign.Kind.HEART) {
                Ui.toggle(card, "Icon above the number", null, i.above, (b, on) -> change(() -> design.resize(() -> i.above = on)));
            }
            if (i.kind.isText()) {
                Ui.toggle(card, "Glow", null, i.glow, (b, on) -> change(() -> design.resize(() -> i.glow = on)));
            }
            if (i.kind.isTime()) {
                Ui.toggle(card, "Move hours and minutes together", null, design.joined, (b, on) -> change(() -> design.joined = on));
            }
            Ui.row(card, "Remove from face", null, "", v -> changeAll(() -> {
                design.show(i, false);
                selected = null;
            }));
            Ui.slider(body, "Size", i.kind.min, i.kind.max, i.size, v -> change(() -> design.resize(() -> {
                if (design.joined && (i.kind == FaceDesign.Kind.HOURS || i.kind == FaceDesign.Kind.MINUTES)) {
                    design.item(FaceDesign.Kind.HOURS).size = v;
                    design.item(FaceDesign.Kind.MINUTES).size = v;
                }
                i.size = v;
            })));
            if (i.kind.isValue() || i.kind == FaceDesign.Kind.WEEKDAY) {
                Ui.section(body, "Align");
                Ui.chips(body, FaceDesign.ALIGNS, i.align, a -> changeAll(() -> design.resize(() -> i.align = a)));
            }
            Ui.colors(body, "Colour", i.color, c -> changeAll(() -> i.color = c));
            if (i.extra && (i.kind == FaceDesign.Kind.STEPS || i.kind == FaceDesign.Kind.HEART)) {
                Ui.colors(body, "Icon colour", i.iconColor == 0 ? i.color : i.iconColor, c -> changeAll(() -> i.iconColor = c));
            }
            if (i.extra && (i.kind == FaceDesign.Kind.BATTERY || i.kind == FaceDesign.Kind.STEPS_BAR)) {
                Ui.section(body, "Gauge");
                Ui.chips(body, FaceDesign.GAUGES, i.gauge, g -> changeAll(() -> design.resize(() -> i.gauge = g)));
            }
        } else {
            Ui.note(body, "Tap something on the face to change it. Drag it to move it.");
        }
        Ui.section(body, selected == null ? "Font" : "Font of " + selected.kind.label.toLowerCase(java.util.Locale.ROOT));
        Item of = selected;
        Ui.chips(body, FaceDesign.FONTS, of == null || of.font < 0 ? design.font : of.font, f -> changeAll(() -> design.resize(() -> {
            if (of == null) {
                design.font = f;
            } else {
                of.font = f;
            }
        })));
        Ui.section(body, "On the face");
        LinearLayout card = Ui.card(body);
        for (Item i : design.items) {
            Ui.toggle(card, i.kind.label, null, i.on, (b, on) -> {
                change(() -> design.show(i, on));
                selected = on ? i : selected == i ? null : selected;
                body.post(this::rebuild);
            });
        }
    }

    private void background() {
        Ui.section(body, "Style");
        Ui.chips(body, FaceDesign.BACKGROUNDS, design.background, i -> {
            if (i == FaceDesign.PHOTO && design.photo() == null) {
                pickPhoto();
            } else {
                changeAll(() -> design.background = i);
            }
        });
        if (design.background == FaceDesign.PHOTO) {
            Ui.row(Ui.card(body), "Choose another photo", null, "", v -> pickPhoto());
            Ui.slider(body, "Darken", 0, 90, design.dim, v -> change(() -> design.dim = v));
        } else {
            Ui.colors(body, design.background == 0 ? "Colour" : design.background == 1 ? "Top" : "Edge", design.color1,
                    c -> changeAll(() -> design.color1 = c));
            if (design.background != 0) {
                Ui.colors(body, design.background == 1 ? "Bottom" : "Middle", design.color2, c -> changeAll(() -> design.color2 = c));
            }
        }
        Ui.section(body, "Name");
        Ui.row(Ui.card(body), design.name, null, "Rename", v -> rename());
    }

    private void dial() {
        Ui.section(body, "Hands");
        Ui.chips(body, FaceDesign.HANDS, design.hands, i -> changeAll(() -> design.hands = i));
        if (design.hands > 0) {
            Ui.colors(body, "Hands colour", design.handColor, c -> changeAll(() -> design.handColor = c));
            Ui.colors(body, "Second hand colour", design.secondColor, c -> changeAll(() -> design.secondColor = c));
        }
        Ui.section(body, "Marks");
        Ui.chips(body, FaceDesign.MARKS, design.marks, i -> changeAll(() -> design.marks = i));
        if (design.marks > 0) {
            Ui.colors(body, "Marks colour", design.marksColor, c -> changeAll(() -> design.marksColor = c));
        }
    }

    private void rename() {
        EditText text = new EditText(this);
        text.setSingleLine();
        text.setText(design.name);
        text.setSelection(design.name.length());
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        box.addView(text);
        new android.app.AlertDialog.Builder(this).setTitle("Name").setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    String name = text.getText().toString().trim();
                    if (!name.isEmpty()) {
                        changeAll(() -> design.name = name);
                    }
                }).show();
    }

    private void pickPhoto() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),
                PICK_PHOTO);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_PHOTO || result != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        touched();
        String target = key;
        net(() -> {
            // Also applies the photo's rotation. Three pixels per point of the watch's screen are plenty.
            Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w = info.getSize().getWidth();
                int h = info.getSize().getHeight();
                float s = Math.min(1, 840f / Math.min(w, h));
                decoder.setTargetSize(Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)));
            });
            store.savePhoto(target, b);
            runOnUiThread(() -> change(() -> {
                design.setPhoto(b);
                design.background = FaceDesign.PHOTO;
            }));
        }, null);
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        // Nothing here depends on the watch.
    }

    // --------------------------------------------------------------- picture

    /** The face; a finger selects and moves what is on it. */
    private final class Board extends FaceView {

        private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final DashPathEffect dashes = new DashPathEffect(new float[]{Ui.dp(getContext(), 4), Ui.dp(getContext(), 4)}, 0);
        private float downX;
        private float downY;
        private int[] start;
        private boolean moved;
        private boolean middleX;
        private boolean middleY;

        Board() {
            super(EditorActivity.this);
            frame.setStyle(Paint.Style.STROKE);
            frame.setStrokeWidth(Ui.dp(getContext(), 1.5f));
            frame.setColor(getColor(R.color.coral));
            setContentDescription("The face. Use the list below to choose what is on it.");
            redraw();
        }

        void redraw() {
            setPicture(design.draw(10, 9, 36, 2.5f));
        }

        private float perPoint() {
            return screen().width() / FaceDesign.W;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (selected == null || !selected.on) {
                return;
            }
            float s = perPoint();
            Rect b = design.bounds(selected, false);
            RectF r = new RectF(screen().left + b.left * s, screen().top + b.top * s, screen().left + b.right * s,
                    screen().top + b.bottom * s);
            r.inset(-Ui.dp(getContext(), 5), -Ui.dp(getContext(), 5));
            frame.setPathEffect(null);
            canvas.drawRoundRect(r, Ui.dp(getContext(), 8), Ui.dp(getContext(), 8), frame);
            frame.setPathEffect(dashes);
            if (middleX) {
                canvas.drawLine(screen().centerX(), screen().top, screen().centerX(), screen().bottom, frame);
            }
            if (middleY) {
                canvas.drawLine(screen().left, screen().centerY(), screen().right, screen().centerY(), frame);
            }
        }

        private Item at(float x, float y) {
            Item best = null;
            int smallest = Integer.MAX_VALUE;
            for (Item i : design.items) {
                Rect r = design.bounds(i, false);
                int area = r.width() * r.height();
                r.inset(-8, -8);
                if (i.on && r.contains(Math.round(x), Math.round(y)) && area < smallest) {
                    best = i;
                    smallest = area;
                }
            }
            return best;
        }

        @Override
        @SuppressLint("ClickableViewAccessibility") // everything here can also be reached through the controls
        public boolean onTouchEvent(MotionEvent e) {
            float x = (e.getX() - screen().left) / perPoint();
            float y = (e.getY() - screen().top) / perPoint();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    Item hit = at(x, y);
                    moved = false;
                    downX = x;
                    downY = y;
                    if (hit != selected || tab != 0) {
                        selected = hit;
                        tab = hit == null ? tab : 0;
                        rebuild();
                        invalidate();
                    }
                    if (hit != null) {
                        Rect r = design.bounds(hit, false);
                        start = new int[]{r.centerX(), r.centerY()};
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (selected == null || !moved && Math.hypot(x - downX, y - downY) < 4) {
                        return true;
                    }
                    moved = true;
                    drag(Math.round(start[0] + x - downX), Math.round(start[1] + y - downY));
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    middleX = false;
                    middleY = false;
                    if (moved) {
                        redraw();
                    }
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        private void drag(int x, int y) {
            Item i = selected;
            Item h = design.item(FaceDesign.Kind.HOURS);
            Item m = design.item(FaceDesign.Kind.MINUTES);
            Item other = !design.joined ? null : i == h && m.on ? m : i == m && h.on ? h : null;
            Rect before = design.bounds(i, false);
            Rect group = new Rect(before);
            if (other != null) {
                group.union(design.bounds(other, false));
            }
            int cx = x + group.centerX() - before.centerX();
            int cy = y + group.centerY() - before.centerY();
            boolean sx = Math.abs(cx - FaceDesign.W / 2) <= 4;
            boolean sy = Math.abs(cy - FaceDesign.H / 2) <= 4;
            int dx = (sx ? FaceDesign.W / 2 : cx) - group.centerX();
            int dy = (sy ? FaceDesign.H / 2 : cy) - group.centerY();
            if (sx && !middleX || sy && !middleY) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            middleX = sx;
            middleY = sy;
            Rect full = design.bounds(i, true); // the longest value has to fit too
            if (other != null) {
                full.union(design.bounds(other, true));
            }
            int mx = Math.max(-full.left, Math.min(FaceDesign.W - full.right, dx));
            int my = Math.max(-full.top, Math.min(FaceDesign.H - full.bottom, dy));
            touched();
            i.x += mx;
            i.y += my;
            if (other != null) {
                other.x += mx;
                other.y += my;
            }
            setPicture(design.drawDraft(10, 9, 36, 2.5f)); // keeps up with the finger
        }
    }
}
