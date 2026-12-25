package app.bloodypipe;

import android.content.Context;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;

/** A video's row; one with a handle is moved by a screen reader too. */
public final class Row extends LinearLayout {
    /** Null where it cannot go. */
    private Runnable up, down;

    public Row(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    void moves(Runnable up, Runnable down) {
        this.up = up;
        this.down = down;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (up != null) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.move_up, getContext().getString(R.string.move_up)));
        if (down != null) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.move_down, getContext().getString(R.string.move_down)));
    }

    @Override public boolean performAccessibilityAction(int action, Bundle arguments) {
        Runnable move = action == R.id.move_up ? up : action == R.id.move_down ? down : null;
        if (move == null) return super.performAccessibilityAction(action, arguments);
        move.run();
        return true;
    }
}
