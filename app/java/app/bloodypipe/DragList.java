package app.bloodypipe;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;

/**
 * A list whose rows with a handle are dragged by it to another place. A copy of the row follows the finger, the others
 * make room, and the list scrolls at its ends.
 */
public final class DragList extends ListView {
    private final float dp = getResources().getDisplayMetrics().density;
    private final Runnable scroll = this::scroll;
    private final GestureDetector beside;
    private Videos rows;
    /** The row under the finger; null while nothing is dragged. */
    private View lifted;
    /** Positions in the list, its header counted. */
    private int from, to;
    /** Where the finger is, and how far below the row's top it took hold. */
    private float y, grip;
    /** Whether the gesture going on took a row, and with which finger. */
    private boolean taken;
    private int finger;

    public DragList(Context context, AttributeSet attributes) {
        super(context, attributes);
        beside = Beside.taps(context, e -> nothing(Math.round(e.getX()), Math.round(e.getY())));
    }

    /** Whether no row is there, and in a line of videos side by side no video. */
    private boolean nothing(int x, int y) {
        int i = pointToPosition(x, y);
        if (i == INVALID_POSITION) return true;
        if (i < getHeaderViewsCount() || rows.getItemViewType(i - getHeaderViewsCount()) != Videos.BESIDE) return false;
        ViewGroup line = (ViewGroup) getChildAt(i - getFirstVisiblePosition());
        Rect cell = new Rect();
        for (int k = 0; k < line.getChildCount(); k++) {
            View video = line.getChildAt(k);
            video.getHitRect(cell);
            if (video.getVisibility() == VISIBLE && cell.contains(x - line.getLeft(), y - line.getTop())) return false;
        }
        return true;
    }

    /** The rows that may be dragged, those after the header. */
    void drags(Videos rows) {
        this.rows = rows;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            taken = lift(e.getX(), e.getY());
            finger = e.getPointerId(0);
        }
        return taken || super.onInterceptTouchEvent(e);
    }

    private boolean lift(float x, float at) {
        int i = pointToPosition(Math.round(x), Math.round(at));
        if (i == INVALID_POSITION) return false;
        View row = getChildAt(i - getFirstVisiblePosition());
        View handle = row.findViewById(R.id.handle);
        if (handle == null || handle.getVisibility() != VISIBLE || 
                (Hand.left ? x > row.getLeft() + handle.getRight() : x < row.getLeft() + handle.getLeft())) return false;
        // One still flying stops.
        smoothScrollBy(0, 0);
        from = to = i;
        y = at;
        grip = at - row.getTop();
        rows.freeze();
        lifted = rows.getView(i - getHeaderViewsCount(), null, this);
        lifted.setBackground(new LayerDrawable(new Drawable[] {new ColorDrawable(getContext().getColor(R.color.water_bottom)),
                new ColorDrawable(getContext().getColor(R.color.blank))}));
        lifted.measure(MeasureSpec.makeMeasureSpec(row.getWidth(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(row.getHeight(), MeasureSpec.EXACTLY));
        lifted.layout(row.getLeft(), row.getTop(), row.getRight(), row.getBottom());
        getOverlay().add(lifted);
        getParent().requestDisallowInterceptTouchEvent(true);
        shift();
        postOnAnimation(scroll);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!taken) {
            beside.onTouchEvent(e);
            return super.onTouchEvent(e);
        }
        // Dropped or called off: what is left of the gesture moves nothing.
        if (lifted == null) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE -> {
                int i = e.findPointerIndex(finger);
                if (i < 0) break;
                y = e.getY(i);
                move();
            }
            case MotionEvent.ACTION_POINTER_UP -> {
                if (e.getPointerId(e.getActionIndex()) == finger) drop(to);
            }
            case MotionEvent.ACTION_UP -> drop(to);
            case MotionEvent.ACTION_CANCEL -> drop(from);
        }
        return true;
    }

    /** The rows are about to be others, or unseen: a dragged one stays where it was. */
    void callOff() {
        if (lifted != null) drop(from);
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility != VISIBLE) callOff();
    }

    /** The row goes where the finger does, and takes the place its middle is over. */
    private void move() {
        lifted.setTranslationY(y - grip - lifted.getTop());
        float middle = y - grip + lifted.getHeight() / 2f;
        int over = getFirstVisiblePosition();
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getTop() <= middle) over = getFirstVisiblePosition() + i;
        to = Math.max(getHeaderViewsCount(), Math.min(getHeaderViewsCount() + rows.getCount() - 1, over));
        shift();
    }

    /** Those between where the row was and where it is step aside. */
    private void shift() {
        for (int i = 0; i < getChildCount(); i++) {
            View row = getChildAt(i);
            int at = getFirstVisiblePosition() + i;
            row.setTranslationY(at > from && at <= to ? -lifted.getHeight() : at < from && at >= to ? lifted.getHeight() : 0);
            row.setAlpha(at == from ? 0 : 1);
        }
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        if (lifted != null) shift();
    }

    private void scroll() {
        float end = 64 * dp;
        int way = y < getPaddingTop() + end ? -1 : y > getHeight() - getPaddingBottom() - end ? 1 : 0;
        if (way != 0) {
            scrollListBy(way * Math.round(6 * dp));
            move();
        }
        postOnAnimation(scroll);
    }

    private void drop(int at) {
        removeCallbacks(scroll);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).setTranslationY(0);
            getChildAt(i).setAlpha(1);
        }
        getOverlay().remove(lifted);
        lifted = null;
        rows.drop(from - getHeaderViewsCount(), at - getHeaderViewsCount());
    }
}
