package app.bloodypipe;

import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fetches what Blood says is being downloaded, with or without a screen. The pieces stay in the app's own folder until
 * the file is made of them, so it goes on from where it stopped.
 */
final class Downloads {
    /** A larger range is sent at a trickle. */
    static final long RANGE = 8 << 20;
    /** How often a range is asked for again before it is given up, waiting 2 seconds, then 4, and so on. */
    private static final int TRIES = 5;
    /** One download is fetched at a time. */
    private static final ExecutorService work = Executors.newSingleThreadExecutor();
    /** What is fetched now, and what stops it; main thread only. */
    private static String doing = "";
    private static AtomicBoolean stop = new AtomicBoolean();

    /** It did not work; the word is Blood's. */
    static final class Unfetched extends IOException {
        Unfetched(String why) {
            super(why);
        }
    }

    private Downloads() {}

    static void follow(Context app, JSONObject fetch) {
        // Without its service nothing is fetched: Android would cut it off, and it would count as failed.
        boolean kept = Downloader.follow(app, fetch);
        // Not how far it is, which changes as it goes.
        String want = fetch == null || !kept || fetch.optJSONArray("parts").length() == 0 ? ""
                : fetch.optLong("id") + fetch.optString("parts") + fetch.optString("name") + fetch.optString("folder");
        if (want.equals(doing)) return;
        doing = want;
        stop.set(true);
        if (want.isEmpty()) return;
        AtomicBoolean mine = stop = new AtomicBoolean();
        CompletableFuture<Void> markerAttempted = Pictures.keep(fetch.optString("image"));
        work.execute(() -> get(app, fetch, mine, markerAttempted));
    }

    /** Does an errand that needs no screen; false for the others. */
    static boolean tidy(Context app, JSONObject errand) {
        switch (errand.optString("what")) {
            case "delete" -> delete(app, errand);
            case "sweep" -> sweep(app, errand.optJSONArray("ids"));
            default -> {
                return false;
            }
        }
        return true;
    }

    /**
     * Takes away the half-made files, which are made anew, and the pieces of all but the {@code coming}: the app may have
     * ended before they went.
     */
    private static void sweep(Context app, JSONArray coming) {
        Set<String> keep = new HashSet<>();
        for (int i = 0; i < coming.length(); i++) keep.add(Long.toString(coming.optLong(i)));
        work.execute(() -> {
            File[] all = pieces(app).listFiles();
            if (all == null) return;
            for (File f : all) {
                if (f.getName().endsWith(".out")) Store.discard(app, f);
                else if (!keep.contains(f.getName().split("-")[0])) f.delete();
            }
        });
    }

    /** Takes away a download's file, if there is one, and whatever was fetched of it; at once, not after what comes. */
    private static void delete(Context app, JSONObject errand) {
        File folder = pieces(app);
        long id = errand.optLong("id");
        String image = errand.optString("image");
        if (!image.isEmpty()) Pictures.drop(image);
        new Thread(() -> {
            Store.discard(app, mark(folder, id));
            drop(folder, id);
            String file = errand.optString("uri");
            if (!file.isEmpty()) Store.delete(app, Uri.parse(file));
        }, "delete").start();
        // What the one fetching it wrote while it was being stopped.
        work.execute(() -> drop(folder, id));
    }

    private static File pieces(Context app) {
        return app.getExternalFilesDir("coming");
    }

    /** Where the address of a file half made is noted. */
    private static File mark(File folder, long id) {
        return new File(folder, id + ".out");
    }

    private static void drop(File folder, long id) {
        File[] all = folder.listFiles((in, name) -> name.startsWith(id + "-"));
        if (all != null) for (File f : all) f.delete();
    }

    private static void get(Context app, JSONObject fetch, AtomicBoolean stop, CompletableFuture<Void> markerAttempted) {
        long id = fetch.optLong("id");
        JSONArray parts = fetch.optJSONArray("parts");
        File folder = pieces(app);
        List<File> files = new ArrayList<>();
        long size = 0, had = 0;
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            // A stream of another size is another stream: fetched from its start.
            File file = new File(folder, id + "-" + part.optLong("itag") + "-" + part.optLong("size"));
            files.add(file);
            size += part.optLong("size");
            had += file.length();
        }
        if (stop.get()) return;
        try {
            // Room for what is missing and, unless the file goes to a card or elsewhere, for the file made of the pieces.
            String to = fetch.optString("folder");
            boolean here = to.isEmpty() || DocumentsContract.getTreeDocumentId(Uri.parse(to)).startsWith("primary:");
            if (folder.getUsableSpace() < size - had + (here ? size : 0)) throw new Unfetched("space");
            long[] got = {had, 0};
            for (int i = 0; i < parts.length(); i++) {
                range(parts.optJSONObject(i), fetch.optString("agent"), files.get(i), stop, n -> {
                    got[0] += n;
                    // Once a second is enough to watch it by.
                    long now = SystemClock.elapsedRealtime();
                    if (now - got[1] < 1000) return;
                    got[1] = now;
                    Brain.it.tell("got", Long.toString(got[0]), id);
                });
            }
            if (stop.get()) return;
            Brain.it.tell("got", Long.toString(got[0]), id);
            Uri made = Store.save(app, fetch, files, mark(folder, id), stop);
            if (made == null) return;
            markerAttempted.join();
            Brain.it.tell("kept", made.toString(), id);
            if (!MainActivity.isFront()) Downloader.done(app, id, fetch.optString("title"));
            drop(folder, id);
        } catch (IOException | RuntimeException e) {
            Log.w("Bloodypipe", "not downloaded", e);
            if (stop.get()) return;
            String why = e instanceof Unfetched ? e.getMessage() : folder.getUsableSpace() < RANGE ? "space" : "";
            Brain.it.tell("unfetched", why, id);
        }
    }

    private interface Count {
        void add(int bytes);
    }

    /** Appends to {@code to} what it lacks of the stream, range by range; one of no known size is fetched whole. */
    private static void range(JSONObject part, String agent, File to, AtomicBoolean stop, Count count) throws IOException {
        long size = part.optLong("size");
        byte[] buffer = new byte[1 << 16];
        int failed = 0;
        while (!stop.get() && (size == 0 || to.length() < size)) {
            HttpURLConnection c = null;
            long from = size == 0 ? 0 : to.length();
            try {
                c = (HttpURLConnection) new URL(part.optString("url")).openConnection();
                c.setConnectTimeout(10_000);
                c.setReadTimeout(20_000);
                c.setRequestProperty("User-Agent", agent);
                if (size > 0) c.setRequestProperty("Range", "bytes=" + from + "-" + (Math.min(from + RANGE, size) - 1));
                int code = c.getResponseCode();
                // The address has run out, or was made for another network.
                if (code == 403 || code == 410) throw new Unfetched("expired");
                if (code != (size > 0 ? 206 : 200)) throw new IOException("HTTP " + code);
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to, size > 0)) {
                    int n;
                    while (!stop.get() && (n = in.read(buffer)) >= 0) {
                        out.write(buffer, 0, n);
                        count.add(n);
                    }
                }
                if (!stop.get() && to.length() == from) throw new IOException("nothing came");
                if (size == 0) return;
                failed = 0;
            } catch (Unfetched e) {
                throw e;
            } catch (IOException e) {
                if (c != null) c.disconnect();
                // Not in a row when something came since.
                if (size > 0 && to.length() > from) failed = 0;
                if (++failed >= TRIES) throw e;
                long until = SystemClock.elapsedRealtime() + (1000L << failed);
                while (!stop.get() && SystemClock.elapsedRealtime() < until) SystemClock.sleep(200);
            }
        }
    }
}
