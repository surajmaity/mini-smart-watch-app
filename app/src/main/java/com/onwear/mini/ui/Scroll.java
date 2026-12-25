package com.onwear.mini.ui;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** A page that scrolls. Its content fades out at the edges, and pulling it down can start something. */
final class Scroll extends ScrollView {

    interface Pull {
        /** @param part how far it is pulled; 1 is enough */
        void moved(float part, boolean released);
    }

    final LinearLayout body;
    /** Null if there is nothing to start. */
    Pull pull;
    private float downX;
    private float downY;
    private float part;
    private boolean fromTop;

    Scroll(Context c) {
        super(c);
        setVerticalScrollBarEnabled(false);
        setVerticalFadingEdgeEnabled(true);
        setFadingEdgeLength(Ui.dp(c, 24));
        body = Ui.column(c);
        body.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 24));
        addView(body);
    }

    /** Lets Android draw the fading edges as plain gradients instead of through an extra layer. */
    @Override
    public int getSolidColor() {
        return 0xFF000000;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (pull != null) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    fromTop = getScrollY() == 0;
                    downX = e.getX();
                    downY = e.getY();
                    break;
                case MotionEvent.ACTION_MOVE:
                    float down = e.getY() - downY - ViewConfiguration.get(getContext()).getScaledTouchSlop();
                    boolean pulling = fromTop && getScrollY() == 0 && down > 0
                            && (part > 0 || down > Math.abs(e.getX() - downX));
                    moved(pulling ? down / Ui.dp(getContext(), 88) : 0, false);
                    break;
                case MotionEvent.ACTION_UP:
                    if (part > 0) {
                        e.setAction(MotionEvent.ACTION_CANCEL); // not a tap on what is below the finger
                        moved(part, true);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    moved(0, false);
                    break;
                default:
                    break;
            }
        }
        return super.dispatchTouchEvent(e);
    }

    private void moved(float now, boolean released) {
        if (now != part || released) {
            part = released ? 0 : now;
            pull.moved(now, released);
        }
    }
}
