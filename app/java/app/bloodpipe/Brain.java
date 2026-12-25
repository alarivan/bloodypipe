package app.bloodpipe;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The app's one brain: runs Blood on a thread of its own, sends the requests it asks for, and hands every frame to
 * the screen. It lives as long as the process, so turning the phone loses nothing.
 */
final class Brain {
    interface Screen {
        void show(JSONObject frame) throws JSONException;
    }

    static final Brain it = new Brain();
    private static final byte[] NOTHING = {};

    private final Handler blood;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newCachedThreadPool();
    // Blood's thread only.
    private long state;
    /** What Blood keeps between runs. */
    private AtomicFile saved;
    // Main thread only.
    private Context app;
    private Screen screen;
    private JSONObject last;

    private Brain() {
        HandlerThread thread = new HandlerThread("blood");
        thread.start();
        blood = new Handler(thread.getLooper());
        blood.post(() -> state = Core.open());
    }

    /** Shows the frames on {@code screen} from now on. */
    void watch(Screen screen) {
        this.screen = screen;
        if (last != null) show(last);
    }

    /** {@code screen} went away; the one after it may be watching already. */
    void leave(Screen screen) {
        if (this.screen == screen) this.screen = null;
    }

    /** Whether nothing has happened yet in this process. */
    boolean isNew() {
        return last == null;
    }

    /** Hands Blood what it last asked to have saved. Only the first call counts. */
    void start(Context context) {
        if (app != null) return;
        app = context.getApplicationContext();
        saved = new AtomicFile(new File(app.getFilesDir(), "saved.json"));
        String text = "";
        try {
            text = new String(saved.readFully(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            // Nothing yet.
        }
        tell("start", text);
    }

    private void save(String text) {
        FileOutputStream out = null;
        try {
            out = saved.startWrite();
            out.write(text.getBytes(StandardCharsets.UTF_8));
            saved.finishWrite(out);
        } catch (IOException e) {
            Log.w("Bloodpipe", "not saved", e);
            saved.failWrite(out);
        }
    }

    void tell(String type) {
        tell(type, "");
    }

    void tell(String type, String text) {
        tell(type, text, 0);
    }

    void tell(String type, String text, long id) {
        step("{\"t\":\"" + type + "\",\"text\":" + JSONObject.quote(text) + ",\"id\":" + id + "}", NOTHING);
    }

    private void step(String event, byte[] body) {
        blood.post(() -> {
            byte[] out = Core.step(state, event.getBytes(StandardCharsets.UTF_8), body);
            try {
                JSONObject frame = new JSONObject(new String(out, StandardCharsets.UTF_8));
                JSONArray asks = frame.getJSONArray("asks");
                for (int i = 0; i < asks.length(); i++) {
                    JSONObject ask = asks.getJSONObject(i);
                    net.execute(() -> send(ask));
                }
                main.post(() -> {
                    last = frame;
                    Playback.follow(app, frame.optJSONObject("playing"));
                    show(frame);
                });
                if (!frame.getString("save").isEmpty()) save(frame.getString("save"));
            } catch (JSONException e) {
                throw new AssertionError(e);
            }
        });
    }

    private void show(JSONObject frame) {
        try {
            if (screen != null) screen.show(frame);
        } catch (JSONException e) {
            throw new AssertionError(e);
        }
    }

    private void send(JSONObject ask) {
        byte[] answer = NOTHING;
        boolean ok = false;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(ask.optString("url")).openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            if (!ask.optString("agent").isEmpty()) c.setRequestProperty("User-Agent", ask.optString("agent"));
            if (!ask.optString("body").isEmpty()) {
                c.setRequestProperty("Content-Type", "application/json");
                c.setDoOutput(true);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(ask.optString("body").getBytes(StandardCharsets.UTF_8));
                }
            }
            // An error status throws here.
            try (InputStream in = c.getInputStream()) {
                answer = in.readAllBytes();
            }
            ok = true;
        } catch (IOException e) {
            // Blood hears that it failed.
            if (c != null) c.disconnect();
        }
        step("{\"t\":\"answer\",\"id\":" + ask.optLong("id") + ",\"ok\":" + ok + "}", answer);
    }
}
