package app.bloodpipe;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** A list of videos, channels and playlists. */
final class Videos extends BaseAdapter {
    private JSONArray all = new JSONArray();

    void set(JSONArray videos) {
        all = videos;
        notifyDataSetChanged();
    }

    /** Where the row with this id stands, or -1. */
    int find(String id) {
        for (int i = 0; i < all.length(); i++) if (getItem(i).optString("id").equals(id)) return i;
        return -1;
    }

    @Override public int getViewTypeCount() {
        return 2;
    }

    @Override public int getItemViewType(int i) {
        return getItem(i).optString("kind").equals("channel") ? 1 : 0;
    }

    @Override public int getCount() {
        return all.length();
    }

    @Override public JSONObject getItem(int i) {
        return all.optJSONObject(i);
    }

    @Override public long getItemId(int i) {
        return i;
    }

    @Override public View getView(int i, View row, ViewGroup list) {
        int layout = getItemViewType(i) == 1 ? R.layout.channel : R.layout.video;
        if (row == null) row = LayoutInflater.from(list.getContext()).inflate(layout, list, false);
        JSONObject video = getItem(i);
        ((TextView) row.findViewById(R.id.title)).setText(video.optString("title"));
        write(row.findViewById(R.id.channel), video.optString("channel"));
        write(row.findViewById(R.id.about), video.optString("about"));
        Pictures.show(row.findViewById(R.id.image), video.optString("image"));
        return row;
    }

    /** A line with nothing to say takes no room. */
    private static void write(TextView line, String words) {
        line.setText(words);
        line.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }
}
