package app.bloodypipe;

import android.widget.ListView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * New rows for the comments, with the first comment in sight left where it stands: replies come and go above what is being
 * read, and a list by itself only keeps the place by its number.
 */
final class Anchor {
    static void set(ListView list, Videos rows, JSONArray next) {
        // Not laid out since the last change, its views say nothing of these rows.
        if (list.isLayoutRequested()) {
            rows.set(next);
            return;
        }
        String id = null;
        int top = 0, first = list.getFirstVisiblePosition();
        // Only rows that came or went can move it; else a fling is left alone.
        for (int i = 0; id == null && next.length() != rows.rows() && i < list.getChildCount(); i++) {
            JSONObject row = rows.getItem(first + i);
            if (!row.optString("kind").equals("comment")) continue;
            id = row.optString("id");
            top = list.getChildAt(i).getTop() - list.getPaddingTop();
        }
        rows.set(next);
        int now = id == null ? -1 : rows.find(id);
        if (now >= 0) list.setSelectionFromTop(now, top);
    }
}
