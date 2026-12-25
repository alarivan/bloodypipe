package app.bloodpipe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Words in a row, to tap. The open one, or a group the channel is in, stands over a hairline. */
public final class TabRow extends LinearLayout {
    interface Click {
        void on(int i, String word, boolean open);
    }

    private int style;
    private Click click;

    public TabRow(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    void set(int style, Click click) {
        this.style = style;
        this.click = click;
    }

    /** Changes the words where they stand, so a row scrolled sideways stays put. */
    void show(JSONArray tabs) {
        while (getChildCount() < tabs.length()) addView(new Word(getContext(), style));
        removeViews(tabs.length(), getChildCount() - tabs.length());
        for (int i = 0; i < tabs.length(); i++) {
            JSONObject tab = tabs.optJSONObject(i);
            TextView word = (TextView) getChildAt(i);
            String text = tab.optString("text");
            boolean open = tab.optBoolean("on");
            int at = i;
            word.setText(text);
            word.setSelected(open);
            word.setActivated(tab.optBoolean("firm"));
            word.setOnClickListener(v -> click.on(at, text, open));
        }
    }

    /** The open word; empty when there is none. */
    String open() {
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).isSelected()) return ((TextView) getChildAt(i)).getText().toString();
        return "";
    }

    /** Scrolls the open word into sight. */
    void seeOpen() {
        for (int i = 0; i < getChildCount(); i++) {
            View word = getChildAt(i);
            if (word.isSelected()) word.requestRectangleOnScreen(new Rect(0, 0, word.getWidth(), word.getHeight()), true);
        }
    }

    private static final class Word extends TextView {
        private final Paint line = new Paint();

        Word(Context context, int style) {
            super(context, null, 0, style);
            line.setColor(context.getColor(R.color.accent));
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            // All words have one colour: the open one, or one to be seen first, is written heavier.
            int weight = isSelected() || isActivated() ? 600 : 350;
            if (getTypeface().getWeight() != weight) setTypeface(Typeface.create(getTypeface(), weight, false));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!isSelected()) return;
            float dp = getResources().getDisplayMetrics().density;
            float width = Math.min(getLayout().getLineWidth(0), getWidth() - getPaddingLeft() - getPaddingRight());
            float x = (getWidth() - width) / 2, y = getBaseline() + 5 * dp;
            canvas.drawRect(x, y, x + width, y + dp, line);
        }
    }
}
