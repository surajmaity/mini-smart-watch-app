package com.onwear.mini.ui;

import android.animation.ValueAnimator;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.onwear.mini.R;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.dial.FaceFile;
import com.onwear.mini.dial.FaceStore;
import com.onwear.mini.dial.FaceStore.Group;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** All watch faces as pictures, in groups. Tapping one opens it. */
public class FacesActivity extends Page {

    private static final int PICK_FILE = 1;
    /** The same margin as on every page, and the space between faces, in dp. */
    private static final int EDGE = 16;
    private static final String ALL = "All";
    private static final String MINE = "Mine";
    private static final String EDITABLE = "Editable";

    /** Few threads, so that decoding pictures never competes with scrolling. */
    private static final ExecutorService PICTURES = Executors.newFixedThreadPool(3);

    /** What a line of the list shows. Only the faces are many, so only their views are used again. */
    private enum Kind { SENDING, WATCH, TITLE, FACES, NOTHING, ADD }

    private record Row(Kind kind, String title, List<String> keys) {
    }

    private final Runnable uploading = this::onUpload;
    private final Rows rows = new Rows();
    private FaceStore store;
    private List<Group> groups = new ArrayList<>();
    private String chosen = ALL;
    private ListView list;
    private HorizontalScrollView strip;
    private LinearLayout chips;
    private TextView running;
    private int columns;
    private int faceWidth;
    private boolean preparing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("Watch faces");
        store = new FaceStore(this);
        chosen = state == null ? ALL : state.getString("chosen", ALL);
        header.addView(Ui.icon(this, R.drawable.ic_add, "New face", v -> startActivity(new Intent(this, EditorActivity.class))));

        int wide = getResources().getConfiguration().screenWidthDp - EDGE; // for whole columns with the space after each
        columns = Math.max(2, wide / 186);
        faceWidth = Ui.dp(this, wide / (float) columns - EDGE);

        chips = new LinearLayout(this);
        chips.setPadding(Ui.dp(this, EDGE), 0, Ui.dp(this, EDGE - 8), 0);
        strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.addView(chips);
        list = new ListView(this);
        list.setId(android.R.id.list); // keeps its position when the screen is rotated
        list.setDivider(null);
        list.setSelector(new ColorDrawable(0));
        list.setItemsCanFocus(true);
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        list.setPadding(Ui.dp(this, EDGE), Ui.dp(this, 4), Ui.dp(this, EDGE), Ui.dp(this, 24));
        list.setAdapter(rows);
        list.setOnScrollListener(rows);
        ViewGroup scroll = (ViewGroup) body.getParent(); // a list that makes only the visible lines takes its place
        ViewGroup root = (ViewGroup) scroll.getParent();
        int at = root.indexOfChild(scroll);
        root.removeView(scroll);
        root.addView(list, at, scroll.getLayoutParams());
        root.addView(strip, at, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.edgeToEdge(this, root, list);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("chosen", chosen);
    }

    @Override
    protected void onStart() {
        super.onStart();
        FaceUpload.listener = uploading;
    }

    @Override
    protected void onStop() {
        if (FaceUpload.listener == uploading) { // the face's page may already have taken over
            FaceUpload.listener = null;
        }
        super.onStop();
    }

    private void onUpload() {
        if (running != null && FaceUpload.isRunning()) {
            running.setText(status());
        } else {
            rebuild();
        }
    }

    private static String status() {
        return FaceUpload.phase == FaceUpload.Phase.SENDING ? FaceUpload.percent + "%" : "Getting ready";
    }

    // ------------------------------------------------------------- the lines

    @Override
    protected void build() {
        groups = new ArrayList<>(List.of(new Group(MINE, store.own())));
        groups.addAll(store.built());
        if (store.startersReady()) {
            groups.add(new Group(EDITABLE, store.starters()));
        } else if (!preparing) {
            preparing = true;
            net(store::starters, null); // comes back here
        }
        if (!chosen.equals(ALL) && groups.stream().noneMatch(g -> g.name().equals(chosen)) && store.startersReady()) {
            chosen = ALL;
        }
        showChips();

        running = null;
        rows.all.clear();
        if (FaceUpload.isRunning()) {
            rows.all.add(new Row(Kind.SENDING, null, List.of(FaceUpload.key)));
        }
        boolean all = chosen.equals(ALL);
        String onWatch = all ? store.onWatch() : null;
        if (onWatch != null) {
            rows.all.add(new Row(Kind.WATCH, null, List.of(onWatch)));
        }
        for (Group g : groups) {
            if (all ? g.keys().isEmpty() : !g.name().equals(chosen)) {
                continue;
            }
            if (g.keys().isEmpty()) {
                rows.all.add(new Row(Kind.NOTHING, null, List.of()));
                continue;
            }
            rows.all.add(new Row(Kind.TITLE, g.name(), g.keys()));
            for (int i = 0; i < g.keys().size(); i += columns) {
                rows.all.add(new Row(Kind.FACES, null, g.keys().subList(i, Math.min(i + columns, g.keys().size()))));
            }
        }
        if (all || chosen.equals(MINE)) {
            rows.all.add(new Row(Kind.ADD, null, List.of()));
        }
        rows.notifyDataSetChanged();
    }

    /** The chips stay the same views, so that the strip doesn't jump. */
    private void showChips() {
        List<String> names = new ArrayList<>(List.of(ALL));
        groups.forEach(g -> names.add(g.name()));
        for (int i = chips.getChildCount(); i < names.size(); i++) {
            TextView t = Ui.text(this, "", 14, R.color.text);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(Ui.dp(this, 48)); // 40 to see, 48 to touch
            t.setMinWidth(Ui.dp(this, 56));
            t.setOnClickListener(v -> choose(((TextView) v).getText().toString()));
            chips.addView(t, Ui.size(Ui.WRAP, Ui.WRAP));
            Ui.margins(t, 0, 0, 8, 0);
        }
        chips.removeViews(names.size(), chips.getChildCount() - names.size());
        for (int i = 0; i < names.size(); i++) {
            TextView t = (TextView) chips.getChildAt(i);
            boolean on = names.get(i).equals(chosen);
            t.setText(names.get(i));
            if (t.getBackground() == null || t.isSelected() != on) {
                t.setSelected(on);
                t.setTextColor(getColor(on ? R.color.black : R.color.text));
                t.setBackground(new InsetDrawable(Ui.rounded(this, on ? R.color.coral : R.color.tile, 20, true),
                        0, Ui.dp(this, 4), 0, Ui.dp(this, 4)));
                t.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
            }
            if (on) {
                strip.post(() -> strip.smoothScrollTo(t.getLeft() - (strip.getWidth() - t.getWidth()) / 2, 0));
            }
        }
    }

    private void choose(String name) {
        if (name.equals(chosen)) {
            list.smoothScrollToPosition(0);
            return;
        }
        chosen = name;
        rebuild();
        list.setSelection(0);
        list.setAlpha(0);
        list.animate().alpha(1).setDuration(180);
    }

    private final class Rows extends BaseAdapter implements AbsListView.OnScrollListener {

        final List<Row> all = new ArrayList<>();
        private int before = -1;

        @Override
        public int getCount() {
            return all.size();
        }

        @Override
        public Row getItem(int i) {
            return all.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int i) {
            return all.get(i).kind == Kind.FACES ? 0 : 1;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int i) {
            return false; // what is in the lines can be tapped, not the lines
        }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            Row row = all.get(i);
            switch (row.kind) {
                case SENDING:
                    return sending(row.keys.get(0));
                case WATCH:
                    return onWatch(row.keys.get(0));
                case TITLE:
                    return heading(row.title, row.keys.size());
                case NOTHING:
                    return nothing();
                case ADD:
                    return add();
                default:
                    LinearLayout line = old == null ? cells() : (LinearLayout) old;
                    for (int c = 0; c < columns; c++) {
                        ((Cell) line.getChildAt(c)).bind(c < row.keys.size() ? row.keys.get(c) : null);
                    }
                    return line;
            }
        }

        @Override
        public void onScrollStateChanged(AbsListView v, int state) {
        }

        /** Gets the pictures of the next two lines on either side, so that they are there before the line is. */
        @Override
        public void onScroll(AbsListView v, int first, int visible, int total) {
            if (visible == 0 || first == before) {
                return;
            }
            before = first;
            for (int i : new int[]{first + visible, first + visible + 1, first - 1, first - 2}) {
                for (String key : i < 0 || i >= all.size() ? List.<String>of() : all.get(i).keys) {
                    if (all.get(i).kind == Kind.FACES && store.known(key) == null) {
                        PICTURES.execute(() -> {
                            try {
                                store.thumb(key, faceWidth);
                            } catch (Exception e) {
                                android.util.Log.w("Faces", "no picture of " + key, e); // said again when it is needed
                            }
                        });
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------- the views

    private LinearLayout cells() {
        LinearLayout line = new LinearLayout(this);
        line.setPadding(0, 0, 0, Ui.dp(this, 20));
        for (int c = 0; c < columns; c++) {
            line.addView(new Cell(this), Ui.share());
            Ui.margins(line.getChildAt(c), c == 0 ? 0 : EDGE, 0, 0, 0);
        }
        return line;
    }

    private final class Cell extends LinearLayout {

        private final FaceView face;
        private final TextView name;

        Cell(Context c) {
            super(c);
            setOrientation(VERTICAL);
            face = new FaceView(c, true);
            addView(face, Ui.size(Ui.MATCH, Ui.WRAP));
            name = Ui.text(c, "", 14, R.color.muted);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            addView(name, Ui.size(Ui.MATCH, Ui.WRAP));
            Ui.margins(name, 8, 8, 8, 0);
            Ui.press(this);
        }

        void bind(String key) {
            setVisibility(key == null ? INVISIBLE : VISIBLE);
            if (key != null) {
                String title = store.name(key);
                name.setText(title);
                setContentDescription(title);
                setOnClickListener(v -> open(key, face));
                show(face, key);
            }
        }
    }

    /** Shows the picture now if it is at hand, else as soon as it is; until then an empty screen, or how it looked before. */
    private void show(FaceView face, String key) {
        boolean same = key.equals(face.getTag());
        face.setTag(key);
        Bitmap known = store.known(key);
        if (known != null || !same) {
            face.setPicture(known);
        }
        if (known != null) {
            return;
        }
        PICTURES.execute(() -> {
            if (!key.equals(face.getTag())) {
                return; // scrolled away in the meantime
            }
            try {
                Bitmap b = store.thumb(key, faceWidth);
                runOnUiThread(() -> {
                    if (key.equals(face.getTag())) {
                        face.fadeIn(b);
                    }
                });
            } catch (Exception e) {
                android.util.Log.w("Faces", "no picture of " + key, e);
                if (FaceStore.isBuilt(key)) {
                    runOnUiThread(() -> {
                        store.drop(key);
                        rebuild();
                    });
                }
            }
        });
    }

    private void open(String key, View from) {
        Intent i = new Intent(this, FaceActivity.class).putExtra("key", key);
        for (Group g : groups) {
            if (g.keys().contains(key)) {
                i.putExtra("group", g.name()).putStringArrayListExtra("keys", new ArrayList<>(g.keys()));
                break;
            }
        }
        if (from == null || !ValueAnimator.areAnimatorsEnabled()) {
            startActivity(i);
            return;
        }
        int[] at = new int[2];
        from.getLocationOnScreen(at);
        i.putExtra("from", new int[]{at[0], at[1], from.getWidth(), from.getHeight()}); // it grows out of its picture there
        startActivity(i, ActivityOptions.makeCustomAnimation(this, R.anim.face_in, 0).toBundle());
    }

    private View heading(String title, int count) {
        LinearLayout line = new LinearLayout(this);
        line.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 14));
        TextView t = Ui.title(this, title, 20);
        t.setAccessibilityHeading(true);
        line.addView(t, Ui.share());
        TextView n = Ui.text(this, String.valueOf(count), 14, R.color.muted);
        n.setFontFeatureSettings("tnum");
        n.setContentDescription(count == 1 ? "1 face" : count + " faces");
        line.addView(n);
        return line;
    }

    /** Large, with the words beside it. The watch doesn't tell which face it shows, so this only says what was sent. */
    private View onWatch(String key) {
        LinearLayout line = Ui.line(this);
        line.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        FaceView face = new FaceView(this, true);
        int width = getResources().getConfiguration().screenWidthDp - 2 * EDGE;
        line.addView(face, Ui.size(Ui.dp(this, Math.min(220, width * 0.54f)), Ui.WRAP));
        LinearLayout words = Ui.column(this);
        TextView above = Ui.text(this, "Last sent", 14, R.color.coral);
        words.addView(above);
        TextView name = Ui.title(this, store.name(key), 20);
        name.setMaxLines(3);
        name.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(name);
        Ui.margins(name, 0, 4, 0, 6);
        long then = store.onWatchSince();
        words.addView(Ui.text(this, DateUtils.isToday(then) ? "Today at " + Ui.time(this, then)
                : DateUtils.formatDateTime(this, then, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_ALL), 14, R.color.muted));
        line.addView(words, Ui.share());
        Ui.margins(words, 20, 0, 0, 0);
        line.setOnClickListener(v -> open(key, face));
        Ui.press(line);
        show(face, key);
        return line;
    }

    private View sending(String key) {
        LinearLayout box = Ui.column(this);
        box.setPadding(0, Ui.dp(this, 12), 0, 0);
        running = Ui.text(this, status(), 16, R.color.coral);
        running.setFontFeatureSettings("tnum");
        Ui.row(Ui.card(box), "Sending " + store.name(key), "Keep the watch next to the phone", running, v -> open(key, null));
        return box;
    }

    private View nothing() {
        LinearLayout box = Ui.column(this);
        Ui.empty(box, R.drawable.ic_image, "No faces of your own yet",
                "Start from scratch, or open an editable face and change what you like.");
        Ui.button(box, "New face", true, v -> startActivity(new Intent(this, EditorActivity.class)));
        return box;
    }

    private View add() {
        LinearLayout box = Ui.column(this);
        box.setPadding(0, Ui.dp(this, 20), 0, 0);
        Ui.row(Ui.card(box), "Add a face file", "Install a face with OnWear once, then copy Android/data/com.lw.linwear/files/"
                + "Download/ota.bin from the phone with a computer", "", v -> startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_FILE));
        return box;
    }

    // ------------------------------------------------------------ face files

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FILE && result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            net(() -> addFile(uri), "Face added");
        }
    }

    private void addFile(Uri uri) throws Exception {
        String name = "face";
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) {
                name = c.getString(0).replaceAll("[/\\\\]", "_").replaceFirst("\\.bin$", "");
            }
        }
        File out = new File(store.files(), name);
        for (int i = 2; out.exists(); i++) {
            out = new File(store.files(), name + " " + i);
        }
        File part = new File(getCacheDir(), "import.bin");
        try (InputStream in = getContentResolver().openInputStream(uri); FileOutputStream o = new FileOutputStream(part)) {
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 16L << 20) {
                    throw new IOException("That file is too large for a watch face");
                }
                o.write(buf, 0, n);
            }
        }
        FaceFile.read(part); // refuses anything that is not a complete face for this kind of watch
        if (!part.renameTo(out)) {
            throw new IOException("Couldn't save the file");
        }
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        // Nothing here depends on the connection.
    }
}
