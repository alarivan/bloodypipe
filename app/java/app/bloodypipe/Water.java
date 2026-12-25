package app.bloodypipe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** The lake behind everything. Slow ripples drift on it while there is nothing to read, and while a search runs. */
final class Water extends View {
    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint depth = new Paint();
    private final Paint ripple = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable redraw = this::invalidate;
    private boolean moving = true;
    private float horizon;

    public Water(Context context, AttributeSet attributes) {
        super(context, attributes);
        ripple.setColor(context.getColor(R.color.accent));
        ripple.setStrokeWidth(dp);
        ripple.setStrokeCap(Paint.Cap.ROUND);
    }

    void set(boolean moving, float horizon) {
        if (this.moving == moving && this.horizon == horizon) return;
        this.moving = moving;
        this.horizon = horizon;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        depth.setShader(new LinearGradient(0, 0, 0, h, getContext().getColor(R.color.water_top),
                getContext().getColor(R.color.water_bottom), Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawPaint(depth);
        if (!moving) return;
        float t = seconds();
        for (int i = 0; i < 70; i++) {
            float d = i / 70f;
            float y = horizon + 12 * dp + d * d * (getHeight() - horizon - 16 * dp);
            float length = (14 + noise(i) * 70 * (.4f + d)) * dp;
            float span = getWidth() + 120 * dp;
            float x = (noise(i + 40) * span + ((float) Math.sin(t * .11f + i) * 18 + t * (1.5f + d * 3)) * dp) % span - 60 * dp;
            ripple.setAlpha(Math.round(255 * (.05f + .13f * Math.max(0, (float) Math.sin(t * .35f + noise(i + 7) * 6.3f)))));
            canvas.drawLine(x, y, x + length, y, ripple);
        }
        again(this, redraw);
    }

    /** Draws {@code view} again at the next of 30 beats a second, which all views share: smooth for water this slow. */
    static void again(View view, Runnable redraw) {
        view.removeCallbacks(redraw);
        if (ValueAnimator.areAnimatorsEnabled()) view.postDelayed(redraw, 33 - SystemClock.uptimeMillis() % 33);
    }

    /** The water's time; it stands still when the phone's animations are off. */
    static float seconds() {
        return ValueAnimator.areAnimatorsEnabled() ? SystemClock.uptimeMillis() % 3_600_000 / 1000f : 2;
    }

    private static float noise(int i) {
        double v = Math.sin(i * 12.9898) * 43758.547;
        return (float) (v - Math.floor(v));
    }
}
