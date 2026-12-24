package app.bloodpipe;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** A list of videos. */
final class Videos extends BaseAdapter {
    private JSONArray all = new JSONArray();

    void set(JSONArray videos) {
        all = videos;
        notifyDataSetChanged();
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
        if (row == null) row = LayoutInflater.from(list.getContext()).inflate(R.layout.video, list, false);
        JSONObject video = getItem(i);
        ((TextView) row.findViewById(R.id.title)).setText(video.optString("title"));
        ((TextView) row.findViewById(R.id.channel)).setText(video.optString("channel"));
        ((TextView) row.findViewById(R.id.about)).setText(video.optString("about"));
        Pictures.show(row.findViewById(R.id.image), video.optString("image"));
        return row;
    }
}
