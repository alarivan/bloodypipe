package app.bloodypipe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;

/** A video's picture, with a thin line at its foot for how much of it was watched. */
public final class Thumbnail extends ImageView {
    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint shade = new Paint();
    private final Paint line = new Paint();
    private int seen;

    public Thumbnail(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    /** @param percent 0 for none, 100 for watched to the end */
    void seen(int percent) {
        setImportantForAccessibility(percent > 0 ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        setContentDescription(percent == 0 ? null : percent == 100 ? getContext().getString(R.string.watched)
                : getContext().getString(R.string.watched_part, percent));
        if (seen == percent) return;
        seen = percent;
        invalidate();
    }

    /** Where no height is given, a video's own shape. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY) setMeasuredDimension(getMeasuredWidth(), Math.round(getMeasuredWidth() * 9 / 16f));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        shade.setShader(new LinearGradient(0, h - 28 * dp, 0, h, 0, 0x99000000, Shader.TileMode.CLAMP));
    }

    /** The view's outline rounds these too. */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (seen == 0) return;
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, h - 28 * dp, w, h, shade);
        float left = 8 * dp, right = w - 8 * dp, top = h - 9 * dp, foot = h - 7 * dp;
        line.setColor(0x55FFFFFF);
        canvas.drawRect(left, top, right, foot, line);
        line.setColor(getContext().getColor(R.color.seen));
        canvas.drawRect(left, top, left + (right - left) * seen / 100, foot, line);
    }
}
