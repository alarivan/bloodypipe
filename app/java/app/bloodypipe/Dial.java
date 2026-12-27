package app.bloodypipe;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** A name and what it stands at, over a slider between a step down and a step up. Blood says where it can stand. */
public final class Dial extends LinearLayout {
    /** The slider's half: the normal stop stands in its middle, and catches a finger that comes this near. */
    private static final int HALF = 120, CATCH = 8;
    /** Blood and the player hear no more often than this, and always the last; a held button steps as often. */
    private static final int HEARD_MS = 100;

    private final SeekBar slider;
    private final ImageButton less, more;
    private final Runnable send = this::send;
    private JSONArray stops = new JSONArray();
    private String key = "";
    private int at, normal;
    private boolean dragging, waiting;
    private long heard;

    public Dial(Context context, AttributeSet attributes) {
        super(context, attributes);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.dial, this);
        less = findViewById(R.id.less);
        more = findViewById(R.id.more);
        button(less, -1);
        button(more, 1);
        slider = findViewById(R.id.slider);
        slider.setMax(2 * HALF);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int place, boolean byHand) {
                if (!byHand) return;
                to(stop(place));
                // A screen reader may set it without dragging.
                if (!dragging) bar.setProgress(place(at));
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                bar.setProgress(place(at));
                if (!waiting) return;
                removeCallbacks(send);
                send();
            }
        });
        // A screen reader's gesture and an arrow key are one step, as the buttons are.
        slider.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public boolean performAccessibilityAction(View v, int action, Bundle args) {
                int by;
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) by = 1;
                else if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) by = -1;
                else if (action == android.R.id.accessibilityActionSetProgress) {
                    float want = args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE);
                    by = stop(Math.round(want)) - at;
                    // A nudge smaller than the room a stop has is a step too.
                    if (by == 0) by = Float.compare(want, place(at));
                } else return super.performAccessibilityAction(v, action, args);
                step(by);
                return true;
            }
        });
        slider.setOnKeyListener((v, code, e) -> {
            int by = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
            if (by != 0 && e.getAction() == KeyEvent.ACTION_DOWN) step(v.getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -by : by);
            return by != 0;
        });
    }

    void color(int ink, boolean tinted) {
        ColorStateList tint = tinted ? ColorStateList.valueOf(ink) : null;
        ((TextView) findViewById(R.id.value)).setTextColor(ink);
        less.setImageTintList(tint);
        more.setImageTintList(tint);
        slider.setProgressTintList(tint);
        slider.setThumbTintList(tint);
    }

    void show(JSONObject dial) {
        key = dial.optString("key");
        stops = dial.optJSONArray("stops");
        normal = dial.optInt("normal");
        String name = dial.optString("name");
        ((TextView) findViewById(R.id.name)).setText(name);
        slider.setContentDescription(name);
        less.setContentDescription(dial.optString("less"));
        more.setContentDescription(dial.optString("more"));
        // While a finger leads, or its last word is still to be sent, Blood is behind.
        if (dragging || waiting) return;
        at = dial.optInt("at");
        slider.setProgress(place(at));
        write();
    }

    /** A tap is one step; held, it goes on. */
    private void button(View button, int by) {
        button.setOnClickListener(v -> step(by));
        button.setOnLongClickListener(v -> {
            repeat(v, by);
            return true;
        });
    }

    private void repeat(View button, int by) {
        if (!button.isPressed() || !button.isEnabled()) return;
        step(by);
        postDelayed(() -> repeat(button, by), HEARD_MS);
    }

    private void step(int by) {
        to(at + by);
        slider.setProgress(place(at));
    }

    /** Takes it to a stop by hand: written at once, heard soon. */
    private void to(int stop) {
        stop = Math.max(0, Math.min(stops.length() - 1, stop));
        if (stop == at) return;
        at = stop;
        write();
        waiting = true;
        removeCallbacks(send);
        postDelayed(send, Math.max(0, heard + HEARD_MS - SystemClock.uptimeMillis()));
    }

    private void send() {
        waiting = false;
        heard = SystemClock.uptimeMillis();
        Brain.it.tell("choose", key + " " + stops.optJSONObject(at).optLong("value"));
    }

    private void write() {
        JSONObject stop = stops.optJSONObject(at);
        ((TextView) findViewById(R.id.value)).setText(stop.optString("name"));
        String said = stop.optString("said");
        // The buttons say it too, so that a press of one is heard.
        for (View v : new View[] {slider, less, more}) v.setStateDescription(said);
        less.setEnabled(at > 0);
        less.setImageAlpha(less.isEnabled() ? 255 : 80);
        more.setEnabled(at < stops.length() - 1);
        more.setImageAlpha(more.isEnabled() ? 255 : 80);
    }

    /** Where on the slider a stop stands. */
    private int place(int stop) {
        int off = stop - normal, side = off < 0 ? normal : stops.length() - 1 - normal;
        return off == 0 ? HALF : HALF + Integer.signum(off) * (CATCH + Math.round(Math.abs(off) * (HALF - CATCH) / (float) side));
    }

    /** The stop a place on the slider means. */
    private int stop(int place) {
        int off = place - HALF, side = off < 0 ? normal : stops.length() - 1 - normal;
        return normal + Integer.signum(off) * Math.round(Math.max(0, Math.abs(off) - CATCH) * side / (float) (HALF - CATCH));
    }
}
