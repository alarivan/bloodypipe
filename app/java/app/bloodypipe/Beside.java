package app.bloodypipe;

import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;

import java.util.function.Predicate;

/** A tap that met no row, on a list of rows or lines: what is held or open is let go. */
final class Beside {
    private Beside() {}

    static GestureDetector taps(Context context, Predicate<MotionEvent> nothing) {
        return new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (nothing.test(e)) Brain.it.tell("let_go");
                return true;
            }
        });
    }
}
