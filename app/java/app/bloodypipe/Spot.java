package app.bloodypipe;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;

/** A soft spot in the page's colour behind a sign. */
final class Spot extends Drawable {
    private final Paint paint = new Paint();
    private final RadialGradient soft;
    private final Matrix fit = new Matrix();

    private Spot(int color) {
        int clear = color & 0xFFFFFF;
        soft = new RadialGradient(0, 0, 1, new int[] {clear | 0xE6000000, clear | 0xD8000000, clear}, new float[] {0, .72f, 1}, Shader.TileMode.CLAMP);
        paint.setShader(soft);
    }

    static void behind(View v) {
        // Around the sign itself, which may stand towards one side.
        v.setBackground(new InsetDrawable(new Spot(v.getContext().getColor(R.color.night_bottom)), v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), v.getPaddingBottom()));
    }

    @Override protected void onBoundsChange(Rect box) {
        fit.setScale(box.width() / 2f, box.height() / 2f);
        fit.postTranslate(box.exactCenterX(), box.exactCenterY());
        soft.setLocalMatrix(fit);
    }

    @Override public void draw(Canvas canvas) {
        canvas.drawRect(getBounds(), paint);
    }

    @Override public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
