package app.bloodypipe;

import android.os.SystemClock;
import android.view.ViewConfiguration;

/** For words that may ask first, such as "delete": nobody has read "delete?" after a double tap. */
final class Unhurried {
    /** When the word was tapped last. */
    private long tapped;

    /** Whether this tap did not come on the heels of the one before. */
    boolean tap() {
        long now = SystemClock.uptimeMillis();
        boolean alone = now - tapped > ViewConfiguration.getDoubleTapTimeout();
        tapped = now;
        return alone;
    }
}
