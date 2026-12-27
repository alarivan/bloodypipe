package app.bloodypipe;

import android.content.Context;
import android.net.Uri;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * A text in a list's row whose times and addresses can be tapped, and nothing else: every other tap is the row's.
 * (A TextView made to follow links takes them all.)
 */
public final class Linked extends TextView {
    private ClickableSpan pressed;

    public Linked(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    /** {@code text} with each of {@code times} underlined, to jump there. */
    static SpannableString timed(String text, JSONArray times) {
        SpannableString out = new SpannableString(text);
        for (int i = 0; i < times.length(); i++) {
            JSONObject time = times.optJSONObject(i);
            long at = time.optLong("at");
            out.setSpan(new ClickableSpan() {
                @Override public void onClick(View v) {
                    Playback.player().seekTo(at * 1000);
                }
            }, time.optInt("from"), time.optInt("to"), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }

    /**
     * Underlines the addresses in {@code words}. Those of YouTube's that the app can show open here, the rest in a
     * browser, as on the iPhone; a mix is made for whoever asks and has no page.
     */
    static void web(SpannableString words) {
        Linkify.addLinks(words, Linkify.WEB_URLS);
        for (URLSpan link : words.getSpans(0, words.length(), URLSpan.class)) {
            if (!ours(Uri.parse(link.getURL()))) continue;
            int from = words.getSpanStart(link), to = words.getSpanEnd(link);
            words.removeSpan(link);
            words.setSpan(new URLSpan(link.getURL()) {
                @Override public void onClick(View v) {
                    Brain.it.tell("link", getURL());
                }
            }, from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static boolean ours(Uri address) {
        String host = address.getHost() == null ? "" : address.getHost().toLowerCase(Locale.ROOT);
        List<String> path = address.getPathSegments();
        String first = path.isEmpty() ? "" : path.get(0);
        if (host.equals("youtu.be")) return true;
        if (!List.of("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com").contains(host)) return false;
        // One joins a channel in a browser only.
        if ("join".equals(address.getLastPathSegment())) return false;
        if (first.equals("playlist")) {
            String list = address.getQueryParameter("list");
            return list != null && (!list.startsWith("RD") || list.startsWith("RDCLAK"));
        }
        return first.equals("watch") || first.startsWith("@") || path.size() > 1 && List.of("shorts", "live", "channel", "c", "user").contains(first);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        ClickableSpan here = under(e.getX(), e.getY());
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) pressed = here;
        if (pressed == null) return false;
        if (action == MotionEvent.ACTION_UP && here == pressed) pressed.onClick(this);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) pressed = null;
        return true;
    }

    private ClickableSpan under(float x, float y) {
        Layout lines = getLayout();
        x -= getTotalPaddingLeft();
        y -= getTotalPaddingTop();
        if (lines == null || !(getText() instanceof Spanned) || y < 0 || y >= lines.getHeight()) return null;
        int line = lines.getLineForVertical((int) y);
        if (x < lines.getLineLeft(line) || x > lines.getLineRight(line)) return null;
        int at = lines.getOffsetForHorizontal(line, x);
        ClickableSpan[] spans = ((Spanned) getText()).getSpans(at, at, ClickableSpan.class);
        return spans.length == 0 ? null : spans[0];
    }
}
