package app.bloodypipe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageButton;

/**
 * The play and pause sign of a button, which bends from one into the other: pause's two hairlines become the triangle.
 * Rows and what Android draws itself have still pictures.
 */
final class PlayPause extends Drawable {
    private static final int MS = 200;
    /** Two lines of three points in a box of 48: as pause's two, and as one triangle. */
    private static final float[]
            PAUSE = {17, 11, 17, 24, 17, 37, 31, 11, 31, 24, 31, 37},
            PLAY = {18, 11, 18, 24, 18, 37, 18, 11, 36, 24, 18, 37},
            SMALL_PAUSE = {20, 17, 20, 24, 20, 31, 28, 17, 28, 24, 28, 31},
            SMALL_PLAY = {19, 16.5f, 19, 24, 19, 31.5f, 19, 16.5f, 32, 24, 19, 31.5f};

    private final ImageButton button;
    private final float[] pause, play;
    /** The strokes, in the same box. */
    private final float thick, thin;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final ValueAnimator turning = new ValueAnimator().setDuration(MS);
    /** 0 as the triangle, 1 as the two lines. */
    private float lines;
    /** Whether it offers to pause; null until it is told, and then it is just there. */
    private Boolean on;
    private boolean begun;

    /** @param small the strip's, which is drawn finer */
    PlayPause(ImageButton button, boolean small) {
        this.button = button;
        pause = small ? SMALL_PAUSE : PAUSE;
        play = small ? SMALL_PLAY : PLAY;
        thick = small ? 1.9f : 2.4f;
        thin = small ? 1.8f : 2.2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(button.getContext().getColor(R.color.accent));
        turning.addUpdateListener(a -> {
            lines = (float) a.getAnimatedValue();
            invalidateSelf();
        });
        button.setImageDrawable(this);
    }

    /**
     * @param on whether it is set to play, as {@link Playback#on} says
     * @param begun whether there is something to play: until there is, the sign changes at once
     */
    void show(boolean on, boolean begun) {
        Context context = button.getContext();
        button.setContentDescription(context.getString(on ? R.string.pause : R.string.play));
        boolean soft = this.on != null && begun && this.begun && button.isShown() && button.getWindowVisibility() == View.VISIBLE;
        this.begun = begun;
        // Told the same again, it goes on turning.
        if (this.on != null && this.on == on) return;
        this.on = on;
        float to = on ? 1 : 0;
        turning.cancel();
        if (soft) {
            turning.setFloatValues(lines, to);
            turning.start();
        } else {
            lines = to;
            invalidateSelf();
        }
    }

    /** Another video, or the button back after a while: the next sign is just there. */
    void forget() {
        on = null;
    }

    @Override public boolean setVisible(boolean visible, boolean restart) {
        if (!visible && turning.isStarted()) turning.end();
        return super.setVisible(visible, restart);
    }

    @Override public void draw(Canvas canvas) {
        Rect box = getBounds();
        float unit = box.width() / 48f;
        path.rewind();
        for (int i = 0; i < play.length; i += 2) {
            float x = box.left + unit * (play[i] + lines * (pause[i] - play[i]));
            float y = box.top + unit * (play[i + 1] + lines * (pause[i + 1] - play[i + 1]));
            if (i % 6 == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        paint.setStrokeWidth(unit * (thin + lines * (thick - thin)));
        canvas.drawPath(path, paint);
    }

    @Override public int getIntrinsicWidth() {
        return Math.round(48 * button.getResources().getDisplayMetrics().density);
    }

    @Override public int getIntrinsicHeight() {
        return getIntrinsicWidth();
    }

    void color(int color) {
        int faint = paint.getAlpha();
        paint.setColor(color);
        paint.setAlpha(faint);
        invalidateSelf();
    }

    /** How faint: the button's own say. */
    @Override public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
