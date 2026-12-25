package app.bloodypipe;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

/** The speed and pitch panel: a dial each, and "reset" while either differs from normal. */
public final class Pace extends LinearLayout {
    public Pace(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    void show(JSONObject pace) {
        JSONArray dials = pace.optJSONArray("dials");
        for (int i = 0; i < dials.length(); i++) ((Dial) getChildAt(i)).show(dials.optJSONObject(i));
        View reset = findViewById(R.id.reset);
        reset.setOnClickListener(v -> Brain.it.tell("choose", "reset"));
        // Keeps its room: the dials are not to move under a finger.
        reset.setVisibility(pace.optBoolean("reset") ? VISIBLE : INVISIBLE);
    }
}
