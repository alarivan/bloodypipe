package app.bloodypipe;

import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** What to search for, the best at the bottom: nearest the search and the thumb. */
final class Words extends BaseAdapter {
    private JSONArray all = new JSONArray();
    private String typed = "";

    /** Whether they are for something else typed than before. */
    boolean set(JSONArray words, String typed) {
        String before = this.typed;
        all = words;
        this.typed = typed.trim().toLowerCase(Locale.ROOT);
        notifyDataSetChanged();
        return !before.equals(this.typed);
    }

    @Override public int getCount() {
        return all.length();
    }

    @Override public String getItem(int i) {
        return word(i).optString("text");
    }

    private JSONObject word(int i) {
        return all.optJSONObject(all.length() - 1 - i);
    }

    @Override public long getItemId(int i) {
        return i;
    }

    @Override public View getView(int i, View row, ViewGroup list) {
        if (row == null) row = LayoutInflater.from(list.getContext()).inflate(R.layout.word, list, false);
        String text = getItem(i);
        SpannableString words = new SpannableString(text);
        // What is typed already is fainter: the eye goes to what is not.
        int at = typed.isEmpty() ? -1 : (" " + text.toLowerCase(Locale.ROOT)).indexOf(" " + typed);
        if (at >= 0 && at + typed.length() <= text.length()) {
            words.setSpan(new ForegroundColorSpan(list.getContext().getColor(R.color.soft)), at, at + typed.length(), 0);
        }
        boolean mine = word(i).optBoolean("mine");
        TextView line = row.findViewById(R.id.text);
        line.setText(words);
        // From the edge of the videos' pictures, and as wide as the row but for the cross. With that at the left, every
        // line keeps its room, so all begin at one edge.
        float dp = list.getResources().getDisplayMetrics().density;
        int edge = Math.round(20 * dp), cross = Math.round(60 * dp);
        line.setPadding(Hand.left ? cross : edge, 0, mine && !Hand.left ? cross : edge, 0);
        View forget = row.findViewById(R.id.forget);
        Hand.stand(forget, true, Gravity.CENTER_VERTICAL);
        forget.setVisibility(mine ? View.VISIBLE : View.GONE);
        forget.setContentDescription(list.getContext().getString(R.string.forget, text));
        forget.setOnClickListener(v -> Brain.it.tell("forget", text));
        return row;
    }
}
