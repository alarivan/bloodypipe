package app.bloodypipe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** The ripple a double tap leaves: how many seconds it jumped, and rings spreading from it. */
final class Jump extends View {
    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String words = "";
    private float x;
    /** 0 as it is tapped, 1 when it is gone. */
    private float spread = 1;
    private ValueAnimator spreading;

    public Jump(Context context, AttributeSet attributes) {
        super(context, attributes);
        paint.setColor(context.getColor(R.color.accent));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, 200, false));
        paint.setTextSize(40 * dp);
        paint.setStrokeWidth(1.3f * dp);
    }

    void color(int color) {
        paint.setColor(color);
        invalidate();
    }

    void show(int seconds) {
        words = seconds > 0 ? "+" + seconds : "−" + -seconds;
        x = getWidth() * (seconds > 0 ? .78f : .22f);
        if (spreading != null) spreading.cancel();
        spreading = ValueAnimator.ofFloat(0, 1).setDuration(900);
        spreading.setInterpolator(new DecelerateInterpolator());
        spreading.addUpdateListener(a -> {
            spread = (float) a.getAnimatedValue();
            invalidate();
        });
        spreading.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (spread >= 1) return;
        float y = getHeight() / 2f, left = 1 - spread;
        paint.setStyle(Paint.Style.FILL);
        paint.setShadowLayer(12 * dp, 0, 0, 0xCC0C1317);
        paint.setAlpha(Math.round(255 * Math.min(1, 2 * left)));
        canvas.drawText(words, x, y + 14 * dp, paint);
        paint.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 3; i++) {
            paint.setAlpha(Math.round(170 * left / (i + 1)));
            canvas.drawCircle(x, y, (44 + 24 * i + 30 * spread) * dp, paint);
        }
    }
}
