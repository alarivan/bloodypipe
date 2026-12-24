package app.bloodpipe;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONObject;

/** The top of a channel's page, which scrolls away with its list: who it is, following it, and its groups. */
final class Head {
    /** The list's header; it takes no room on other pages. */
    final View view;
    private final View body, grouping, add;
    private final TabRow groups;
    private final EditText naming;

    Head(ListView list) {
        Context context = list.getContext();
        view = LayoutInflater.from(context).inflate(R.layout.head, list, false);
        body = view.findViewById(R.id.body);
        grouping = view.findViewById(R.id.grouping);
        add = view.findViewById(R.id.add);
        groups = view.findViewById(R.id.groups);
        naming = view.findViewById(R.id.naming);
        groups.set(R.style.Word_Small, (i, word, in) -> Brain.it.tell("group", word));
        view.findViewById(R.id.subscribe).setOnClickListener(v -> {
            stopNaming();
            Brain.it.tell("subscribe");
        });
        add.setOnClickListener(v -> {
            add.setVisibility(View.GONE);
            naming.setVisibility(View.VISIBLE);
            naming.requestFocus();
            // The keyboard comes only to a field that was laid out.
            naming.post(() -> context.getSystemService(InputMethodManager.class).showSoftInput(naming, 0));
        });
        naming.setOnEditorActionListener((v, action, key) -> {
            Brain.it.tell("join", naming.getText().toString());
            stopNaming();
            return true;
        });
        naming.setOnFocusChangeListener((v, focused) -> {
            if (!focused) stopNaming();
        });
    }

    /** Shows Blood's head of the page; null on a page without one. */
    void show(JSONObject head) {
        body.setVisibility(head == null ? View.GONE : View.VISIBLE);
        if (head == null) return;
        ((TextView) view.findViewById(R.id.name)).setText(head.optString("name"));
        TextView subscribers = view.findViewById(R.id.subscribers);
        subscribers.setText(head.optString("about"));
        subscribers.setVisibility(subscribers.length() > 0 ? View.VISIBLE : View.GONE);
        ImageView face = view.findViewById(R.id.face);
        Pictures.show(face, head.optString("image"));
        boolean followed = head.optBoolean("followed");
        ((TextView) view.findViewById(R.id.subscribe)).setText(followed ? R.string.subscribed : R.string.subscribe);
        grouping.setVisibility(followed ? View.VISIBLE : View.GONE);
        groups.show(head.optJSONArray("groups"));
    }

    boolean isShown() {
        return body.getVisibility() == View.VISIBLE;
    }

    boolean isNaming() {
        return naming.getVisibility() == View.VISIBLE;
    }

    /** Puts the field for a new group away: the word stands there again. */
    void stopNaming() {
        if (!isNaming()) return;
        naming.setVisibility(View.GONE);
        add.setVisibility(View.VISIBLE);
        naming.setText("");
        naming.getContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(naming.getWindowToken(), 0);
        naming.clearFocus();
    }
}
