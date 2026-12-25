package app.bloodypipe;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Gives a finger that moves sideways from a button on to the time line beside it, as if it had begun there. */
final class Aside implements View.OnTouchListener {
    private final View line;
    private float x;
    /** Whether the line has the finger, and whether it has moved along it since. */
    private boolean along, moved;

    Aside(View line) {
        this.line = line;
    }

    @SuppressLint("ClickableViewAccessibility") // The button still hears its taps.
    @Override public boolean onTouch(View button, MotionEvent e) {
        boolean far = Math.abs(e.getX() - x) > ViewConfiguration.get(button.getContext()).getScaledTouchSlop();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            x = e.getX();
            along = moved = false;
        } else if (along) moved |= far;
        else if (far && line.isEnabled() && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            along = true;
            x = e.getX();
            send(button, e, MotionEvent.ACTION_CANCEL, button);
            send(button, e, MotionEvent.ACTION_DOWN, line);
        }
        // One that only slipped is no tap on the line.
        if (along) send(button, e, !moved && e.getActionMasked() == MotionEvent.ACTION_UP ? MotionEvent.ACTION_CANCEL : e.getAction(), line);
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
