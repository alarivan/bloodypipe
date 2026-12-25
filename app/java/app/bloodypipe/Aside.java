package app.bloodypipe;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Gives a finger that moves sideways from a button on to the time line beside it, as if it had begun there. */
final class Aside implements View.OnTouchListener {
    private final View line;
    private float x;
    private boolean along;

    Aside(View line) {
        this.line = line;
    }

    @SuppressLint("ClickableViewAccessibility") // The button still hears its taps.
    @Override public boolean onTouch(View button, MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            x = e.getX();
            along = false;
        } else if (!along && line.isEnabled() && e.getActionMasked() == MotionEvent.ACTION_MOVE
                && Math.abs(e.getX() - x) > ViewConfiguration.get(button.getContext()).getScaledTouchSlop()) {
            along = true;
            send(button, e, MotionEvent.ACTION_CANCEL, button);
            send(button, e, MotionEvent.ACTION_DOWN, line);
        }
        if (along) send(button, e, e.getAction(), line);
        return along;
    }

    private static void send(View from, MotionEvent e, int action, View to) {
        MotionEvent there = MotionEvent.obtain(e);
        there.setAction(action);
        there.offsetLocation(from.getLeft() - to.getLeft(), from.getTop() - to.getTop());
        to.onTouchEvent(there);
        there.recycle();
    }
}
