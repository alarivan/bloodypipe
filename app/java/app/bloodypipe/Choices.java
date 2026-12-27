package app.bloodypipe;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The playback choices: rows, the options of one, or the speed and pitch panel, resting at the bottom, nearest the thumb;
 * the playlists' lines and the settings too.
 */
final class Choices extends ScrollView {
    /** Lines no wider than this: a name and what it is set to stay one thing. */
    static final int WIDEST = 480;
    private final LinearLayout rows;
    /** Only a touch that no line took comes to this view itself. */
    private final GestureDetector beside;
    /** The lines shown, to know when they are others. */
    private String keys = "";
    /** Whether the chosen line is to be brought into sight, or the first, as the lines ask. */
    private boolean seek, top;
    /** Opens the phone's caption settings. */
    Runnable phone;
    /** On their way out: touches go to what lies under them. */
    boolean going;
    /** Over the film in fullscreen: what the accent marks elsewhere is the look's light text there. */
    private boolean light;
    private JSONArray last;

    public Choices(Context context, AttributeSet attributes) {
        super(context, attributes);
        beside = Beside.taps(context, e -> true);
        setFillViewport(true);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setGravity(Gravity.BOTTOM);
        addView(rows);
    }

    void light(boolean on) {
        if (on == light) return;
        light = on;
        if (last != null) show(last);
    }

    /** Writes each line into the one standing there, so what is being read or scrolled stays put. */
    void show(JSONArray all) {
        last = all;
        int ink = getContext().getColor(light ? R.color.night_text : R.color.accent);
        JSONObject pace = all.length() == 0 ? null : all.optJSONObject(0).optJSONObject("pace");
        // The panel stands alone in the lines' place; the two share no views.
        if (rows.getChildCount() > 0 && rows.getChildAt(0) instanceof Pace != (pace != null)) rows.removeAllViews();
        if (pace != null) {
            if (rows.getChildCount() == 0) LayoutInflater.from(getContext()).inflate(R.layout.pace, rows);
            ((Pace) rows.getChildAt(0)).show(pace);
            ((Pace) rows.getChildAt(0)).color(ink, light);
            // Read from its first dial where there is not room for all.
            top = true;
            shown("pace");
            return;
        }
        while (rows.getChildCount() > all.length()) rows.removeViewAt(rows.getChildCount() - 1);
        while (rows.getChildCount() < all.length()) LayoutInflater.from(getContext()).inflate(R.layout.choice, rows);
        StringBuilder now = new StringBuilder();
        // Lines that are moved into an order leave room for that, the first too.
        boolean ordered = false;
        for (int i = 0; i < all.length(); i++) ordered |= all.optJSONObject(i).optBoolean("up");
        for (int i = 0; i < all.length(); i++) {
            JSONObject choice = all.optJSONObject(i);
            String key = choice.optString("key"), words = choice.optString("name"), set = choice.optString("value");
            boolean on = choice.optBoolean("on"), off = choice.optBoolean("off"), settings = choice.optBoolean("phone");
            now.append(key).append('\n');
            View row = rows.getChildAt(i);
            TextView name = row.findViewById(R.id.name), value = row.findViewById(R.id.value);
            // One that is no choice says something, to its end; so does the one that tries again.
            name.setMaxLines(set.isEmpty() && (off || key.equals("again")) ? Integer.MAX_VALUE : 1);
            name.setText(words);
            name.setTextColor(on ? ink : getContext().getColor(R.color.soft));
            value.setText(set);
            value.setTextColor(off ? getContext().getColor(R.color.soft) : ink);
            value.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, on ? R.drawable.tick : 0, 0);
            value.setCompoundDrawableTintList(light ? ColorStateList.valueOf(ink) : null);
            row.setActivated(on);
            if (choice.optBoolean("toggle")) row.setContentDescription(getContext().getString(on ? R.string.switched_on : R.string.switched_off, words));
            else row.setContentDescription(on ? getContext().getString(R.string.chosen, words) : set.isEmpty() ? words : words + ", " + set);
            View up = row.findViewById(R.id.up);
            up.setVisibility(choice.optBoolean("up") ? View.VISIBLE : ordered ? View.INVISIBLE : View.GONE);
            up.setContentDescription(getContext().getString(R.string.raise, words));
            up.setOnClickListener(v -> Brain.it.tell("raise", key));
            row.setOnClickListener(v -> {
                if (settings) phone.run();
                else Brain.it.tell("choose", key);
            });
            row.setEnabled(!off);
        }
        top = all.length() > 0 && all.optJSONObject(0).optBoolean("top");
        shown(now.toString());
    }

    /** Other lines than before are brought into sight anew. */
    private void shown(String now) {
        if (now.equals(keys)) return;
        keys = now;
        seek = true;
        requestLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        LayoutParams room = (LayoutParams) rows.getLayoutParams();
        int widest = Math.round(WIDEST * getResources().getDisplayMetrics().density);
        room.width = Math.min(widest, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        room.gravity = Gravity.CENTER_HORIZONTAL;
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        return !going && super.dispatchTouchEvent(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        beside.onTouchEvent(e);
        return super.onTouchEvent(e);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        seek = true;
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (!seek || rows.getChildCount() == 0) return;
        seek = false;
        if (top) {
            scrollTo(0, 0);
            return;
        }
        // The chosen one in sight; without one, the bottom.
        View seen = rows.getChildAt(rows.getChildCount() - 1);
        for (int i = 0; i < rows.getChildCount(); i++) if (rows.getChildAt(i).isActivated()) seen = rows.getChildAt(i);
        scrollTo(0, Math.max(0, seen.getBottom() - getHeight()));
    }
}
