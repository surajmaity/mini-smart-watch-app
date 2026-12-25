package com.onwear.mini.ui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.view.animation.AnimationUtils;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.ble.WatchClient;
import com.onwear.mini.dial.FaceStore;

import java.util.List;

/**
 * One face: look at it, edit it, send it. The upload is shown on the same picture. Opened with the extra "key"; with "keys"
 * and "group" also the faces beside it, and with "from" where its picture was on the screen.
 */
public class FaceActivity extends Page {

    private static final int EDIT = 1;

    private FaceStore store;
    private String key;
    private List<String> keys;
    private Pager pager;
    private TextView big;
    private TextView small;
    private LinearLayout actions;
    private View delete;
    private FaceUpload.Phase last = FaceUpload.Phase.IDLE;
    private final Runnable uploading = this::refresh;
    private int[] from;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new FaceStore(this);
        key = state == null ? getIntent().getStringExtra("key") : state.getString("key");
        keys = getIntent().getStringArrayListExtra("keys");
        from = state == null ? getIntent().getIntArrayExtra("from") : null;
        if (from != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, R.anim.face_out);
        }
        delete = Ui.icon(this, R.drawable.ic_delete, "Delete face", v -> Ui.confirm(this, "Delete this face?",
                "It stays on the watch until you send another one.", "Delete", () -> {
                    store.delete(key);
                    finish();
                }));
        header.addView(delete);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("key", key);
    }

    @Override
    protected void onStart() {
        super.onStart();
        last = mine() ? FaceUpload.phase : FaceUpload.Phase.IDLE;
        FaceUpload.listener = uploading;
        refresh();
    }

    @Override
    protected void onStop() {
        if (FaceUpload.listener == uploading) { // the gallery may already have taken over
            FaceUpload.listener = null;
        }
        if (isFinishing() && mine()) {
            FaceUpload.clear();
        }
        super.onStop();
    }

    private boolean mine() {
        return key.equals(FaceUpload.key);
    }

    @Override
    protected void build() {
        pager = new Pager();
        body.addView(pager, Ui.size(Ui.MATCH, Ui.WRAP));
        int side = -body.getPaddingLeft(); // to the edges of the screen
        ((LinearLayout.LayoutParams) pager.getLayoutParams()).setMargins(side, 0, side, 0);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        ((ViewGroup) body.getParent()).setClipChildren(false);
        big = Ui.title(this, "", 24);
        big.setGravity(Gravity.CENTER);
        big.setFontFeatureSettings("tnum");
        big.setMaxLines(2);
        big.setEllipsize(TextUtils.TruncateAt.END);
        big.setAccessibilityHeading(true);
        body.addView(big, Ui.size(Ui.MATCH, Ui.WRAP));
        small = Ui.text(this, "", 14, R.color.muted);
        small.setGravity(Gravity.CENTER);
        small.setFontFeatureSettings("tnum");
        small.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(small, Ui.size(Ui.MATCH, Ui.WRAP));
        Ui.margins(small, 16, 6, 16, 20);
        actions = Ui.column(this);
        body.addView(actions, Ui.size(Ui.MATCH, Ui.WRAP));
        refresh();
        if (from != null && ValueAnimator.areAnimatorsEnabled()) {
            pager.arrive(from);
            for (View v : new View[]{big, small, actions}) {
                v.setAlpha(0);
                v.animate().alpha(1).setStartDelay(120).setDuration(200);
            }
        }
        from = null;
    }

    /** Changes texts and buttons in place; the picture stays, so its animation is never interrupted. */
    private void refresh() {
        if (pager == null || isFinishing()) {
            return;
        }
        FaceUpload.Phase phase = mine() ? FaceUpload.phase : FaceUpload.Phase.IDLE;
        boolean running = mine() && FaceUpload.isRunning();
        delete.setVisibility(!FaceStore.isOwn(key) || running ? View.GONE : View.VISIBLE);
        pager.alone(running);
        if (running) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (phase == FaceUpload.Phase.TOO_LARGE) {
            String why = FaceUpload.message;
            FaceUpload.clear();
            Ui.confirm(this, "Large face", why, "Send anyway", () -> FaceUpload.start(app, key, true));
            phase = FaceUpload.Phase.IDLE;
        }
        int[] battery = app.battery();
        switch (phase) {
            case PREPARING:
                say("Getting ready", FaceUpload.message, FaceView.BUSY);
                break;
            case SENDING:
                say(FaceUpload.percent + "%", FaceUpload.message, FaceUpload.percent / 100f);
                break;
            case DONE:
                say("Sent", FaceUpload.message, 1);
                break;
            case FAILED:
                say("Not sent", FaceUpload.message, FaceView.NONE);
                break;
            default:
                say(store.name(key), battery != null && battery[0] < 30
                        ? "The watch battery is at " + battery[0] + "%. Charge it before sending." : place(), FaceView.NONE);
                break;
        }
        if (phase == FaceUpload.Phase.DONE && last != phase) {
            pager.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        }
        last = phase;

        actions.removeAllViews();
        if (running) {
            return;
        }
        if (phase == FaceUpload.Phase.DONE) {
            Ui.button(actions, "Done", true, v -> finish());
            return;
        }
        boolean idle = client.getState() == WatchClient.State.DISCONNECTED || client.getState() == WatchClient.State.ERROR;
        if (client.isReady()) {
            Ui.button(actions, phase == FaceUpload.Phase.FAILED ? "Try again" : "Send to watch", true, v -> {
                if (FaceUpload.isRunning()) {
                    toast("Another face is being sent");
                } else {
                    FaceUpload.start(app, key, false);
                }
            });
        } else {
            Ui.button(actions, idle ? "Connect watch" : "Connecting…", idle, v -> {
                if (idle) {
                    app.connect();
                }
            });
        }
        if (FaceStore.isDesign(key)) {
            Ui.button(actions, "Edit", false, v -> startActivityForResult(
                    new Intent(this, EditorActivity.class).putExtra("key", key), EDIT));
        }
    }

    /** "Modern · 3 of 8" */
    private String place() {
        int at = keys == null ? -1 : keys.indexOf(key);
        return at < 0 || keys.size() < 2 ? "" : getIntent().getStringExtra("group") + " · " + (at + 1) + " of " + keys.size();
    }

    private void say(String title, String below, float progress) {
        big.setText(title);
        small.setText(below);
        pager.middle().setProgress(progress);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == EDIT && result == RESULT_OK && data != null) {
            key = data.getStringExtra("key"); // a starter became the user's own design
            rebuild();
        }
    }

    @Override
    public void onState(WatchClient.State state, String detail) {
        refresh();
    }

    // --------------------------------------------------------------- picture

    /**
     * The face, with those beside it in its group at the edges of the screen. A swipe or a tap on one of them goes there, but
     * never while this face is being sent.
     */
    private final class Pager extends FrameLayout {

        private static final float FAINT = 0.4f;

        /** Before, this one, after. */
        private final FaceView[] faces = new FaceView[3];
        /** The colours of the face on the black around it. */
        private final FaceView shine;
        private final int width;
        private final float step;
        private VelocityTracker speed;
        private ValueAnimator settling;
        private float offset;
        private float startX;
        /** Where the finger would be for no offset. */
        private float downX;
        private float downY;
        private boolean dragging;
        private boolean alone;

        Pager() {
            super(FaceActivity.this);
            setClipChildren(false);
            int height = Ui.dp(getContext(), Math.min(340, getResources().getConfiguration().screenHeightDp * 0.5f));
            width = Math.round(height * 240 / 280f);
            step = width + Ui.dp(getContext(), 24);
            int room = Ui.dp(getContext(), 32); // for the line of the upload and the shine
            setPadding(0, room, 0, room);
            setClipToPadding(false);
            shine = new FaceView(getContext(), true);
            float blur = Ui.dp(getContext(), 30); // fades out before the header, which would cut it
            shine.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL));
            addView(shine, new LayoutParams(width, height, Gravity.CENTER));
            for (int i = 0; i < 3; i++) {
                faces[i] = new FaceView(getContext(), true);
                addView(faces[i], new LayoutParams(width, height, Gravity.CENTER));
                load(faces[i], beside(i - 1));
            }
            load(shine, key);
            move(0);
        }

        FaceView middle() {
            return faces[1];
        }

        /** The face this many places further, or null. */
        private String beside(int by) {
            int at = keys == null ? -1 : keys.indexOf(key);
            return by == 0 ? key : at < 0 || at + by < 0 || at + by >= keys.size() ? null : keys.get(at + by);
        }

        private void load(FaceView v, String wanted) {
            v.setTag(wanted);
            v.setVisibility(wanted == null ? INVISIBLE : VISIBLE);
            if (wanted == null) {
                return;
            }
            Bitmap known = store.known(wanted); // the small one from the gallery
            v.setPicture(known);
            if (v == shine && known != null) {
                return;
            }
            App.NET.execute(() -> {
                try {
                    Bitmap b = store.picture(wanted, width);
                    runOnUiThread(() -> {
                        if (!wanted.equals(v.getTag())) {
                            return;
                        }
                        if (known == null) {
                            v.fadeIn(b);
                        } else {
                            v.setPicture(b);
                        }
                    });
                } catch (Exception e) {
                    android.util.Log.w("Face", "no picture of " + wanted, e);
                }
            });
        }

        private void move(float to) {
            offset = to;
            for (int i = 0; i < 3; i++) {
                float x = (i - 1) * step + offset;
                float away = Math.min(1, Math.abs(x) / step);
                faces[i].setTranslationX(x);
                faces[i].setTranslationY(0);
                faces[i].setAlpha(1 - (1 - FAINT) * away);
                faces[i].setScaleX(1 - 0.08f * away);
                faces[i].setScaleY(1 - 0.08f * away);
            }
            shine.setAlpha(0.45f * Math.max(0, 1 - 2 * Math.abs(offset) / step));
        }

        /** Hides the others while this face is being sent. */
        void alone(boolean yes) {
            if (alone != yes) {
                alone = yes;
                faces[0].animate().alpha(yes ? 0 : FAINT).setDuration(200);
                faces[2].animate().alpha(yes ? 0 : FAINT).setDuration(200);
            }
        }

        /** The picture comes from where it was in the gallery, {x, y, width, height} on the screen. */
        void arrive(int[] from) {
            getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    getViewTreeObserver().removeOnPreDrawListener(this);
                    FaceView f = middle();
                    int[] at = new int[2];
                    f.getLocationOnScreen(at);
                    f.setTranslationX(from[0] + from[2] / 2f - at[0] - f.getWidth() / 2f);
                    f.setTranslationY(from[1] + from[3] / 2f - at[1] - f.getHeight() / 2f);
                    f.setScaleX(from[2] / (float) f.getWidth());
                    f.setScaleY(from[3] / (float) f.getHeight());
                    f.animate().translationX(0).translationY(0).scaleX(1).scaleY(1).setDuration(320).setInterpolator(
                            AnimationUtils.loadInterpolator(getContext(), android.R.interpolator.fast_out_slow_in));
                    for (View v : new View[]{shine, faces[0], faces[2]}) {
                        float alpha = alone && v != shine ? 0 : v.getAlpha();
                        v.setAlpha(0);
                        v.animate().alpha(alpha).setStartDelay(160).setDuration(240);
                    }
                    return true;
                }
            });
        }

        /** Goes to the face before (-1) or after (1), if there is one. */
        private boolean go(int by) {
            String to = beside(by);
            if (to == null || locked()) {
                return false;
            }
            if (mine()) {
                FaceUpload.clear(); // its result was seen
            }
            middle().setProgress(FaceView.NONE);
            key = to;
            FaceView far = faces[1 - by]; // comes round to the other side
            faces[1 - by] = faces[1];
            faces[1] = faces[1 + by];
            faces[1 + by] = far;
            load(far, beside(by));
            load(shine, key);
            move(offset + by * step);
            last = mine() ? FaceUpload.phase : FaceUpload.Phase.IDLE;
            refresh();
            return true;
        }

        private boolean locked() {
            return mine() && FaceUpload.isRunning();
        }

        private void settle() {
            settling = ValueAnimator.ofFloat(offset, 0).setDuration(260);
            settling.setInterpolator(new DecelerateInterpolator(1.8f));
            settling.addUpdateListener(a -> move((float) a.getAnimatedValue()));
            settling.start();
        }

        @Override
        @SuppressLint("ClickableViewAccessibility") // the actions below do the same
        public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (locked() || keys == null) {
                    return false;
                }
                if (settling != null) {
                    settling.cancel();
                }
                for (int i = 0; i < getChildCount(); i++) {
                    getChildAt(i).animate().cancel(); // of the arrival; settle() puts everything in place
                }
                startX = e.getX();
                downX = startX - offset;
                downY = e.getY();
                dragging = offset != 0;
                speed = VelocityTracker.obtain();
            }
            if (speed == null) {
                return false;
            }
            speed.addMovement(e);
            float x = e.getX() - downX;
            if (action == MotionEvent.ACTION_MOVE) {
                float slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
                if (!dragging && Math.abs(x) > slop && Math.abs(x) > Math.abs(e.getY() - downY)) {
                    dragging = true;
                    downX += Math.signum(x) * slop; // no jump
                    x = e.getX() - downX;
                }
                if (dragging && !locked()) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                    move(beside(x > 0 ? -1 : 1) == null ? x * 0.25f : Math.max(-step, Math.min(step, x)));
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                speed.computeCurrentVelocity(1000);
                float v = speed.getXVelocity();
                speed.recycle();
                speed = null;
                float fromMiddle = e.getX() - getWidth() / 2f;
                if (action == MotionEvent.ACTION_UP) {
                    if (!dragging && Math.abs(fromMiddle) > width / 2f) {
                        go(fromMiddle > 0 ? 1 : -1);
                    } else if (dragging && Math.abs(v) > Ui.dp(getContext(), 300)) {
                        if (v * (e.getX() - startX) > 0) { // not when it was thrown back
                            go(v < 0 ? 1 : -1);
                        }
                    } else if (dragging && Math.abs(offset) > step * 0.4f) {
                        go(offset < 0 ? 1 : -1);
                    }
                }
                settle();
            }
            return true;
        }

        @Override
        public CharSequence getContentDescription() {
            return "Picture of " + store.name(key);
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            for (int by = -1; by < 2 && !locked(); by += 2) {
                if (beside(by) != null) {
                    info.setScrollable(true);
                    info.addAction(by > 0 ? AccessibilityAction.ACTION_SCROLL_FORWARD : AccessibilityAction.ACTION_SCROLL_BACKWARD);
                }
            }
        }

        @Override
        public boolean performAccessibilityAction(int action, Bundle arguments) {
            int by = action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1
                    : action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? -1 : 0;
            if (by == 0) {
                return super.performAccessibilityAction(action, arguments);
            }
            boolean gone = go(by);
            settle();
            return gone;
        }
    }
}
