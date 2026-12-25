package app.bloodypipe;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;

/**
 * Tells a finger that moves up or down from one that taps or moves sideways, and follows it once it does. It goes by the
 * finger's place on the screen, as what is slid may move away under it.
 */
final class Slide {
    interface To {
        /** Whether a slide is wanted that began here, in the view's own places, and sets off down or up. */
        boolean begins(float x, float y, boolean down);

        /** @param y how far down of where the slide was told the finger is, px */
        void moved(float y);

        /** @param speed downwards, px a second; 0 when the touch was taken away */
        void done(float speed);
    }

    private final To to;
    private final int slop;
    private final VelocityTracker speed = VelocityTracker.obtain();
    /** The finger followed, or -1. */
    private int finger = -1;
    private boolean begun;
    /** Where it touched, in the view, and on the screen. */
    private float x, y, screenX, screenY;

    Slide(Context context, To to) {
        this.to = to;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    /** Whether the touch under way is a slide, and no one else's. */
    boolean begun() {
        return begun;
    }

    /** Takes every event of a touch, those met on the way to a child too, and says as {@link #begun}. */
    boolean touch(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                finger = e.getPointerId(0);
                begun = false;
                x = e.getX();
                y = e.getY();
                screenX = e.getRawX();
                screenY = e.getRawY();
                speed.clear();
                track(e);
            }
            // A second finger before it has begun means something else; after, only the first counts.
            case MotionEvent.ACTION_POINTER_DOWN -> {
                if (!begun) finger = -1;
            }
            case MotionEvent.ACTION_MOVE -> {
                int i = e.findPointerIndex(finger);
                if (i < 0) break;
                track(e);
                if (begun) {
                    to.moved(e.getRawY(i) - screenY);
                    break;
                }
                float across = Math.abs(e.getRawX(i) - screenX), down = e.getRawY(i) - screenY;
                if (across < slop && Math.abs(down) < slop) break;
                if (Math.abs(down) > across && to.begins(x, y, down > 0)) {
                    begun = true;
                    // From here on, so that nothing jumps by the way it took to tell.
                    screenY = e.getRawY(i);
                } else finger = -1;
            }
            case MotionEvent.ACTION_POINTER_UP -> {
                if (e.getPointerId(e.getActionIndex()) == finger) let(true);
            }
            case MotionEvent.ACTION_UP -> {
                track(e);
                let(true);
            }
            case MotionEvent.ACTION_CANCEL -> let(false);
        }
        return begun;
    }

    private void track(MotionEvent e) {
        MotionEvent screen = MotionEvent.obtain(e);
        screen.offsetLocation(e.getRawX() - e.getX(), e.getRawY() - e.getY());
        speed.addMovement(screen);
        screen.recycle();
    }

    private void let(boolean flung) {
        if (begun && finger >= 0) {
            speed.computeCurrentVelocity(1000);
            to.done(flung ? speed.getYVelocity(finger) : 0);
        }
        finger = -1;
    }
}
