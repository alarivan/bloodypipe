package app.bloodypipe;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

/**
 * Holds the menu of the video's page, which comes up out of its lower edge as one piece and goes back down behind it, by
 * itself or with a finger. Whether it stands open is Blood's to say; this only moves it there.
 */
public final class Drawer extends FrameLayout {
    private static final int IN_MS = 320, OUT_MS = 220;
    /** Faster than this, in dp a second, a flick says which way. */
    private static final int FLICK = 300;
    /** Slower, it goes on the way it was taken from this far on, in dp: below the arrow there is no room for more. */
    private static final int ENOUGH = 6;

    private ValueAnimator way;
    private boolean open, holding;
    /** 0 behind the edge, 1 up; and where the finger took it. */
    private float there, from;

    public Drawer(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    /** @param softly whether it is seen on its way, unless a finger has it */
    void stand(boolean open, boolean softly) {
        this.open = open;
        if (!softly) holding = false;
        if (!holding) settle(softly);
    }

    boolean held() {
        return holding;
    }

    void grab() {
        halt();
        holding = true;
        from = there;
    }

    /** @param y how far down of where it was taken the finger is, px */
    void drag(float y) {
        if (holding) move(Math.max(0, Math.min(1, from - y / Math.max(1, getHeight()))));
    }

    /** @param speed downwards, px a second; says whether it is to be open now */
    boolean drop(float speed) {
        holding = false;
        float dp = getResources().getDisplayMetrics().density, up = (there - from) * getHeight();
        if (Math.abs(speed) > FLICK * dp) return speed < 0;
        return Math.abs(up) > ENOUGH * dp ? up > 0 : from > .5f;
    }

    private void settle(boolean softly) {
        halt();
        float to = open ? 1 : 0;
        if (!softly || there == to) {
            move(to);
            return;
        }
        way = ValueAnimator.ofFloat(there, to).setDuration(Math.round((open ? IN_MS : OUT_MS) * Math.max(.4f, Math.abs(to - there))));
        way.setInterpolator(open ? new PathInterpolator(.2f, .5f, .2f, 1) : new PathInterpolator(.4f, 0, .8f, .6f));
        way.addUpdateListener(a -> move((float) a.getAnimatedValue()));
        way.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                way = null;
            }
        });
        way.start();
    }

    private void halt() {
        if (way != null) way.cancel();
        way = null;
    }

    private void move(float there) {
        this.there = there;
        setVisibility(there > 0 || open ? VISIBLE : INVISIBLE);
        place();
    }

    /** On its way down nothing in it is tapped any more, nor what lies under it. */
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        return !open;
    }

    @SuppressLint("ClickableViewAccessibility") // It only keeps the touch.
    @Override public boolean onTouchEvent(MotionEvent e) {
        return !open;
    }

    private void place() {
        View all = getChildAt(0);
        all.setTranslationY((1 - there) * all.getHeight());
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        place();
    }
}
