package app.bloodypipe;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;
import android.widget.Toast;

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
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The app's one brain: runs Blood on a thread of its own, sends the requests it asks for, and hands every frame to
 * the screen. It lives as long as the process, so turning the phone loses nothing.
 */
final class Brain {
    interface Screen {
        void show(JSONObject frame) throws JSONException;

        /** Does once what Blood asked for. */
        void run(JSONObject errand);
    }

    static final Brain it = new Brain();
    private static final byte[] NOTHING = {};

    private final Handler blood;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newCachedThreadPool();
    // Blood's thread only.
    private long state;
    /** Where the files Blood keeps between runs are; set before the first event. */
    private File folder;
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

    /** Hands Blood, on the first call, what it last asked to have saved; and on every call the phone's language. */
    void start(Context context) {
        if (app == null) {
            app = context.getApplicationContext();
            folder = app.getFilesDir();
            Pictures.keptIn(new File(folder, "pictures"), new File(app.getCacheDir(), "pictures"));
            step("{\"t\":\"start\",\"text\":" + JSONObject.quote(read("saved.json")) + ",\"ok\":" + Hand.isNew(app) + "}", NOTHING);
            tell("history", read("history.json"));
            tell("playlists", read("playlists.json"));
            String downloads = read("downloads.json");
            Pictures.restore(downloads);
            tell("downloads", downloads);
            // Downloads wait until it is known what the network is.
            Playback.watch(app);
        }
        // After what is kept, so the first frame has the look chosen. A screen drawn anew may be for another language.
        tell("locale", Locale.getDefault().toLanguageTag());
    }

    /** Hands Blood the queue as it was when the app ended. */
    void queued() {
        // Swiped away with no service to hear it, as while the queue only waited, it is gone too where Android says so at
        // the next start. It says the same of a forced stop, and before Android 14 of an update, which is told apart. Its
        // record may be older than the queue, as it is not written at once, and there is none when Android had ended the
        // app before.
        List<ApplicationExitInfo> ended = app.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 1);
        File queue = new File(folder, "queue.json");
        if (!ended.isEmpty() && ended.get(0).getReason() == ApplicationExitInfo.REASON_USER_REQUESTED && ended.get(0).getTimestamp() > queue.lastModified()
                && !updatedAt(ended.get(0).getTimestamp())) {
            new AtomicFile(queue).delete();
        }
        tell("queue_file", read("queue.json"));
    }

    /** Whether it was an update that stopped the app then: Android sets both within moments of each other. */
    private boolean updatedAt(long when) {
        try {
            return Math.abs(app.getPackageManager().getPackageInfo(app.getPackageName(), 0).lastUpdateTime - when) < 60_000;
        } catch (PackageManager.NameNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    private String read(String name) {
        try {
            return new String(new AtomicFile(new File(folder, name)).readFully(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            // Nothing yet.
            return "";
        }
    }

    private void save(String name, String text) {
        AtomicFile file = new AtomicFile(new File(folder, name));
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            out.write(text.getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (IOException e) {
            Log.w("Bloodypipe", "not saved", e);
            file.failWrite(out);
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
        long utc = System.currentTimeMillis();
        // Blood counts days as the phone does, and the sleep timer on a clock that nothing sets.
        String timed = "{\"now\":" + Math.max(0, (utc + TimeZone.getDefault().getOffset(utc)) / 1000)
                + ",\"utc\":" + Math.max(0, utc / 1000) + ",\"up\":" + SystemClock.elapsedRealtime() / 1000 + "," + event.substring(1);
        blood.post(() -> {
            byte[] out = Core.step(state, timed.getBytes(StandardCharsets.UTF_8), body);
            try {
                JSONObject frame = new JSONObject(new String(out, StandardCharsets.UTF_8));
                JSONArray asks = frame.getJSONArray("asks");
                for (int i = 0; i < asks.length(); i++) {
                    JSONObject ask = asks.getJSONObject(i);
                    net.execute(() -> send(ask));
                }
                // Written before anything is done about it: a swipe's last word may be all the process still does.
                JSONArray files = frame.getJSONArray("save");
                for (int i = 0; i < files.length(); i++) {
                    JSONObject file = files.getJSONObject(i);
                    save(file.getString("name"), file.getString("text"));
                }
                main.post(() -> {
                    last = frame;
                    JSONObject errand = frame.optJSONObject("errand");
                    // Files are tidied without a screen, and before anything is fetched under the same number.
                    boolean done = errand == null || Downloads.tidy(app, errand);
                    Playback.follow(app, frame.optJSONObject("playing"));
                    Downloads.follow(app, frame.optJSONObject("fetch"));
                    show(frame);
                    // Said once, as it happens, and to a screen reader too.
                    String note = frame.optString("note");
                    if (!note.isEmpty()) Toast.makeText(app, note, Toast.LENGTH_SHORT).show();
                    if (!done && screen != null) screen.run(errand);
                });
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
        SystemClock.sleep(ask.optLong("wait") * 1000);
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
