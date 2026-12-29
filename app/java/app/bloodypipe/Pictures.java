package app.bloodypipe;

import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageDecoder;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Thumbnails: kept on disk and shown a little muted, so they sit quietly on the water. */
final class Pictures {
    private static final int MAX_IMAGE_BYTES = 16 << 20;
    private static final LruCache<String, Bitmap> cache = new LruCache<>(48 * 1024 * 1024) {
        @Override protected int sizeOf(String url, Bitmap picture) {
            return picture.getByteCount();
        }
    };
    private static final ExecutorService disk = Executors.newSingleThreadExecutor();
    private static final ThreadPoolExecutor net = new ThreadPoolExecutor(6, 6, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private static final ExecutorService disconnects = Executors.newCachedThreadPool();
    private static final Handler main = new Handler(Looper.getMainLooper());
    // Disk thread only, so a cache hit never waits for a network request.
    private static final Map<String, Request> loading = new HashMap<>();
    private static final Map<String, Waiter> keeping = new HashMap<>();
    // Written on disk; on bind, the main thread only checks whether a pin still needs repair.
    private static final Map<String, String> needsPin = new ConcurrentHashMap<>();
    private static PictureDisk files;
    private static File kept;

    private record Reply(Bitmap image, byte[] bytes, boolean missing) {}
    private static final Reply FAILED = new Reply(null, null, false);
    private static final Reply MISSING = new Reply(null, null, true);

    private Pictures() {}

    static void keptIn(File downloads, File lists, String saved) {
        disk.execute(() -> {
            kept = downloads;
            PictureDisk.cleanPart(kept);
            restore(saved);
            files = new PictureDisk(lists, 256L << 20, Pictures::mayEvict);
            // Space may have recovered since the last run, even if the list cache isn't full now.
            needsPin.forEach((name, url) -> {
                File list = files.file(name);
                if (list.isFile() && new File(kept, name).length() == 0 && legacy(url).length() == 0) mayEvict(list);
            });
        });
    }

    private static File legacy(String url) {
        return new File(kept, Integer.toHexString(url.hashCode()));
    }

    /** The saved download is the repair intent if even a marker could not be written. */
    private static void restore(String saved) {
        if (saved.isEmpty()) return;
        try {
            JSONArray rows = new JSONObject(saved).optJSONArray("list");
            if (rows == null) return;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null || !row.optString("state").equals("done")) continue;
                String url = row.optString("image");
                if (!url.isEmpty()) needsPin.put(PictureDisk.name(url), url);
            }
        } catch (JSONException ignored) {
            // Blood handles a damaged downloads file.
        }
    }

    /** Completes after the marker attempt, not after the image or a guarantee of durability. */
    static CompletableFuture<Void> keep(String url) {
        CompletableFuture<Void> attempted = new CompletableFuture<>();
        if (url.isEmpty()) attempted.complete(null);
        else disk.execute(() -> {
            String name = PictureDisk.name(url);
            File file = new File(kept, name);
            needsPin.put(name, url);
            if (!file.exists() && !legacy(url).exists()) PictureDisk.write(file, PictureDisk.EMPTY, null);
            attempted.complete(null);
            if (keeping.containsKey(url) || local(url, name) != null) return;
            Waiter pin = new Waiter();
            keeping.put(url, pin);
            request(url, name, pin, reply -> keeping.remove(url));
        });
        return attempted;
    }

    /** Even a memory hit can still need to copy the list's artwork into retained storage. */
    static void repin(String url) {
        if (url.isEmpty() || needsPin.isEmpty()) return;
        String name = PictureDisk.name(url);
        if (needsPin.containsKey(name)) disk.execute(() -> {
            if (needsPin.containsKey(name)) local(url, name);
        });
    }

    static void drop(String url) {
        disk.execute(() -> {
            Waiter pin = keeping.remove(url);
            if (pin != null) pin.leave();
            String name = PictureDisk.name(url);
            needsPin.remove(name);
            new File(kept, name).delete();
            legacy(url).delete();
        });
    }

    static void show(ImageView view, String url) {
        show(view, url, "");
    }

    /** A frame of the video, not muted, where its thumbnail would stand until the picture comes. */
    static void frame(ImageView still, Bitmap frame) {
        release(still);
        still.animate().cancel();
        still.setAlpha(1f);
        still.clearColorFilter();
        still.setImageBitmap(frame);
    }

    static void recycle(ImageView view) {
        if (view != null && view.getTag() instanceof Binding binding) binding.scrap();
    }

    /** Stops serving the old binding; a shared request still serves its other rows or download. */
    static void release(ImageView view) {
        if (view == null || !(view.getTag() instanceof Binding binding)) return;
        binding.reclaim();
        view.removeOnAttachStateChangeListener(binding);
        view.setTag(null);
        binding.stop();
    }

    /** As {@link #show(ImageView, String)}, taking {@code other} where there is no picture at {@code url}. */
    static void show(ImageView view, String url, String other) {
        if (url.isEmpty()) url = other;
        if (other.equals(url)) other = "";
        boolean night = (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (view.getTag() instanceof Binding old && old.url.equals(url) && old.other.equals(other) && old.night == night) {
            old.reclaim();
            if (view.isAttachedToWindow()) old.start(view);
            return;
        }
        release(view);
        view.animate().cancel();
        view.setAlpha(1f);
        ColorMatrix muted = new ColorMatrix();
        muted.setSaturation(night ? .78f : .82f);
        if (night) muted.postConcat(new ColorMatrix(new float[] {.86f, 0, 0, 0, 0, 0, .86f, 0, 0, 0, 0, 0, .86f, 0, 0, 0, 0, 0, 1, 0}));
        view.setColorFilter(new ColorMatrixColorFilter(muted));
        view.setImageDrawable(null);
        if (url.isEmpty()) return;
        Binding binding = new Binding(view, url, other, night);
        view.setTag(binding);
        view.addOnAttachStateChangeListener(binding);
        if (view.isAttachedToWindow()) binding.start(view);
    }

    private static final class Waiter {
        volatile boolean left;
        Request request;
        Consumer<Reply> answer;

        void leave() {
            if (request == null) return;
            request.waiters.remove(this);
            if (request.waiters.isEmpty()) request.cancel();
            request = null;
            answer = null;
        }
    }

    private static final class Binding implements View.OnAttachStateChangeListener {
        final WeakReference<ImageView> view;
        final String url, other;
        final boolean night;
        // Main thread only.
        Waiter current;
        Runnable recycled;
        boolean complete;
        Bitmap shown;

        Binding(ImageView view, String url, String other, boolean night) {
            this.view = new WeakReference<>(view);
            this.url = url;
            this.other = other;
            this.night = night;
        }

        @Override public void onViewAttachedToWindow(View view) {
            start((ImageView) view);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            stop();
        }

        void scrap() {
            if (recycled != null) return;
            // ListView scraps visible rows during layout before asking the adapter for them again.
            recycled = () -> {
                recycled = null;
                ImageView target = view.get();
                if (target != null && target.getTag() == this) release(target);
            };
            main.post(recycled);
        }

        void reclaim() {
            if (recycled == null) return;
            main.removeCallbacks(recycled);
            recycled = null;
        }

        void stop() {
            Waiter waiter = current;
            current = null;
            if (waiter == null) return;
            waiter.left = true;
            disk.execute(waiter::leave);
        }

        void start(ImageView target) {
            if (current != null || complete) return;
            Bitmap image = cache.get(url);
            if (image != null) {
                install(target, image, true, false);
                return;
            }
            Waiter waiter = current = new Waiter();
            disk.execute(() -> look(waiter));
        }

        private void look(Waiter waiter) {
            if (waiter.left) return;
            String name = PictureDisk.name(url);
            Bitmap image = available(url, name);
            if (image != null) {
                paint(waiter, image, true, true, false);
                return;
            }
            if (other.isEmpty()) {
                request(url, name, waiter, reply -> paint(waiter, reply.image(), reply.missing() || reply.image() != null, true, reply.bytes() != null));
                return;
            }
            String alternate = PictureDisk.name(other);
            Bitmap small = available(other, alternate);
            if (small != null) paint(waiter, small, false, false, false);
            request(url, name, waiter, reply -> {
                if (reply.image() != null) paint(waiter, reply.image(), true, true, true);
                else {
                    Bitmap fallback = small != null ? small : available(other, alternate);
                    if (fallback != null) paint(waiter, fallback, reply.missing(), true, false);
                    else request(other, alternate, waiter, last -> paint(waiter, last.image(), reply.missing() && (last.missing() || last.image() != null), true, last.bytes() != null));
                }
            });
        }

        private void paint(Waiter waiter, Bitmap image, boolean finalImage, boolean done, boolean fresh) {
            main.post(() -> {
                ImageView target = view.get();
                if (target == null || current != waiter) return;
                if (done) current = null;
                install(target, image, finalImage, fresh);
            });
        }

        private void install(ImageView target, Bitmap image, boolean finalImage, boolean fresh) {
            complete = finalImage;
            if (image == null || image == shown) return;
            boolean first = shown == null;
            shown = image;
            target.setImageBitmap(image);
            if (fresh && first) {
                target.setAlpha(0f);
                target.animate().alpha(1f).setDuration(250);
            }
        }
    }

    private static Bitmap available(String url, String name) {
        Bitmap image = cache.get(url);
        return image != null ? image : local(url, name);
    }

    private static Bitmap local(String url, String name) {
        File file = new File(kept, name), old = legacy(url), list = files.file(name);
        Bitmap image = from(file);
        if (image == null) image = from(old);
        if (image != null) needsPin.remove(name);
        else {
            image = from(list);
            if (image == null) files.discard(list);
            else repair(url, name, file, old, null, list);
        }
        if (image != null) cache.put(url, image);
        return image;
    }

    private static boolean mayEvict(File list) {
        String name = list.getName(), url = needsPin.get(name);
        if (url == null) return true;
        File file = new File(kept, name), old = legacy(url);
        if (from(file) != null || from(old) != null) {
            needsPin.remove(name);
            return true;
        }
        return from(list) == null || repair(url, name, file, old, null, list);
    }

    private static boolean repair(String url, String name, File file, File old, byte[] bytes, File from) {
        if (!needsPin.containsKey(name) && !file.exists() && !old.exists()) return true;
        if (!PictureDisk.write(file, bytes, from)) {
            needsPin.put(name, url);
            return false;
        }
        needsPin.remove(name);
        old.delete();
        return true;
    }

    private static void request(String url, String name, Waiter waiter, Consumer<Reply> answer) {
        if (waiter.left) return;
        if (files.file(name + ".missing").isFile()) {
            answer.accept(MISSING);
            return;
        }
        Request task = loading.get(url);
        if (task == null) {
            task = new Request(url, name);
            loading.put(url, task);
            net.execute(task);
        }
        waiter.request = task;
        waiter.answer = answer;
        task.waiters.add(waiter);
    }

    private static final class Request implements Runnable {
        final String url, name;
        final List<Waiter> waiters = new ArrayList<>();
        volatile boolean cancelled;
        volatile HttpURLConnection connection;

        Request(String url, String name) {
            this.url = url;
            this.name = name;
        }

        void cancel() {
            loading.remove(url);
            cancelled = true;
            net.remove(this);
            HttpURLConnection active = connection;
            if (active != null) disconnects.execute(active::disconnect);
        }

        @Override public void run() {
            if (cancelled) return;
            Reply reply = fetch();
            if (!cancelled) disk.execute(() -> finish(reply));
        }

        private void finish(Reply reply) {
            if (cancelled) return;
            loading.remove(url);
            if (reply.image() != null) {
                files.save(name, reply.bytes());
                repair(url, name, new File(kept, name), legacy(url), reply.bytes(), null);
                cache.put(url, reply.image());
            } else if (reply.missing()) files.save(name + ".missing", PictureDisk.EMPTY);
            for (Waiter waiter : waiters) {
                Consumer<Reply> answer = waiter.answer;
                waiter.request = null;
                waiter.answer = null;
                if (!waiter.left) answer.accept(reply);
            }
        }

        private Reply fetch() {
            try {
                if (!(new URL(url).openConnection() instanceof HttpURLConnection c)) return FAILED;
                connection = c;
                if (cancelled) return FAILED;
                c.setUseCaches(false);
                c.setConnectTimeout(10_000);
                c.setReadTimeout(20_000);
                int status = c.getResponseCode();
                if (status == 404 || status == 410) return MISSING;
                if (status != 200) return FAILED;
                int length = c.getContentLength();
                if (length > MAX_IMAGE_BYTES) return FAILED;
                try (InputStream in = c.getInputStream()) {
                    byte[] bytes = readBytes(in, length);
                    return new Reply(decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes))), bytes, false);
                }
            } catch (IOException e) {
                return FAILED;
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
    }

    private static Bitmap decode(ImageDecoder.Source source) throws IOException {
        return ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
            int side = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            if (side > 2048) decoder.setTargetSampleSize(1 + (side - 1) / 2048);
        });
    }

    private static Bitmap from(File file) {
        if (file.length() == 0) return null;
        try {
            return decode(ImageDecoder.createSource(file));
        } catch (IOException e) {
            return null;
        }
    }

    private static byte[] readBytes(InputStream in, int length) throws IOException {
        if (length >= 0) {
            byte[] bytes = new byte[length];
            new DataInputStream(in).readFully(bytes);
            return bytes;
        }
        byte[] buffer = new byte[8192];
        ByteArrayOutputStream data = new ByteArrayOutputStream(buffer.length);
        for (int n; (n = in.read(buffer)) != -1;) {
            if (n > MAX_IMAGE_BYTES - data.size()) throw new IOException("Picture too large");
            data.write(buffer, 0, n);
        }
        return data.toByteArray();
    }
}
