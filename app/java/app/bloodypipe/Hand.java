package app.bloodypipe;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * The hand the phone is held in: on its side stands what is tapped most. What has a direction keeps it: text, the time
 * line, previous and next. Main thread only.
 */
final class Hand {
    static boolean left;

    private Hand() {}

    /** Whether the app was installed and never updated: only then may there be someone who was not asked yet. */
    static boolean isNew(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            // For a second user of the phone the first may be a little earlier, or the later.
            return info.lastUpdateTime - info.firstInstallTime < 60_000;
        } catch (PackageManager.NameNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    /** Puts the button at a row's end to its beginning, or back, with the margin that lets it reach the row's edge. */
    static void side(View button) {
        LinearLayout.LayoutParams room = (LinearLayout.LayoutParams) button.getLayoutParams();
        if (room.leftMargin < 0 == left) return;
        int margin = room.leftMargin;
        room.leftMargin = room.rightMargin;
        room.rightMargin = margin;
        ViewGroup row = (ViewGroup) button.getParent();
        row.removeView(button);
        row.addView(button, left ? 0 : -1, room);
    }

    /** Stands {@code v} at the hand's side of the frame it is in, or at the other. */
    static void stand(View v, boolean here, int upright) {
        FrameLayout.LayoutParams room = (FrameLayout.LayoutParams) v.getLayoutParams();
        int gravity = (here == left ? android.view.Gravity.LEFT : android.view.Gravity.RIGHT) | upright;
        if (room.gravity == gravity) return;
        room.gravity = gravity;
        v.setLayoutParams(room);
    }
}
