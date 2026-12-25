package app.bloodypipe;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.widget.SeekBar;

import org.json.JSONArray;

/** The time line, with a small gap where each chapter starts. */
public final class Line extends SeekBar {
    private final float half = getResources().getDisplayMetrics().density;
    private JSONArray chapters = new JSONArray();

    public Line(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    /** Disabled, SeekBar does not hear that the finger left, and would take the next one for it. */
    @SuppressLint("ClickableViewAccessibility") // SeekBar's own.
    @Override public boolean onTouchEvent(MotionEvent e) {
        int does = e.getActionMasked();
        if (isEnabled() || does != MotionEvent.ACTION_UP && does != MotionEvent.ACTION_CANCEL) return super.onTouchEvent(e);
        MotionEvent over = MotionEvent.obtain(e);
        over.setAction(MotionEvent.ACTION_CANCEL);
        setEnabled(true);
        super.onTouchEvent(over);
        setEnabled(false);
        over.recycle();
        return true;
    }

    /** @param chapters each with the second it starts {@code at}; the line runs in seconds too */
    void gaps(JSONArray chapters) {
        this.chapters = chapters;
        invalidate();
    }

    @Override protected synchronized void onDraw(Canvas canvas) {
        int room = getWidth() - getPaddingLeft() - getPaddingRight();
        canvas.save();
        float last = 0;
        for (int i = 0; i < chapters.length(); i++) {
            long at = chapters.optJSONObject(i).optLong("at");
            if (at <= 0 || at >= getMax()) continue;
            float x = getPaddingLeft() + (float) room * at / getMax();
            // Many short ones would leave no line between them.
            if (x - last < 10 * half) continue;
            last = x;
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) x = getWidth() - x;
            canvas.clipOutRect(x - half, 0, x + half, getHeight());
        }
        super.onDraw(canvas);
        canvas.restore();
        if (chapters.length() == 0) return;
        // The dot stays whole over a gap: drawn again where SeekBar drew it.
        canvas.save();
        canvas.translate(getPaddingLeft() - getThumbOffset(), getPaddingTop());
        getThumb().draw(canvas);
        canvas.restore();
    }
}
