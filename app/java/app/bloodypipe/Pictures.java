package app.bloodypipe;

import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageDecoder;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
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
    private static final ExecutorService net = Executors.newFixedThreadPool(6);
    private static final Handler main = new Handler(Looper.getMainLooper());
    // Disk thread only, so a cache hit never waits for a network request.
    private static final Map<String, List<Consumer<Picture>>> loading = new HashMap<>();
    private static final Set<String> keeping = new HashSet<>();
    private static PictureDisk files;
    private static File kept;

    private record Binding(String url, String other, boolean night) {}
    private record Picture(Bitmap image, File file, byte[] bytes) {}
    private record Reply(Picture picture, boolean missing) {}

    private Pictures() {}

    static void keptIn(File downloads, File lists) {
        kept = downloads;
        files = new PictureDisk(lists, 256L << 20);
    }

    private static File legacy(String url) {
        return new File(kept, Integer.toHexString(url.hashCode()));
    }

    /** A video without a picture is still downloaded; its artwork does not delay the video. */
    static void keep(String url) {
        if (url.isEmpty()) return;
        disk.execute(() -> {
            if (!keeping.add(url)) return;
            load(url, picture -> {
                if (!keeping.remove(url) || picture == null) return;
                if (picture.file() != null && kept.equals(picture.file().getParentFile())) return;
                retain(new File(kept, PictureDisk.name(url)), picture);
            });
        });
    }

    static void drop(String url) {
        disk.execute(() -> {
            keeping.remove(url);
            new File(kept, PictureDisk.name(url)).delete();
            legacy(url).delete();
        });
    }

    private static void retain(File file, Picture picture) {
        PictureDisk.write(file, picture.bytes(), picture.file());
    }

    static void show(ImageView view, String url) {
        show(view, url, "");
    }

    /** A frame of the video, not muted, where its thumbnail would stand until the picture comes. */
    static void frame(ImageView still, Bitmap frame) {
        still.animate().cancel();
        still.setAlpha(1f);
        still.clearColorFilter();
        still.setImageBitmap(frame);
        still.setTag(null);
    }

    /** As {@link #show(ImageView, String)}, taking {@code other} where there is no picture at {@code url}. */
    static void show(ImageView view, String url, String other) {
        boolean night = (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        Binding binding = new Binding(url, other, night);
        if (binding.equals(view.getTag())) return;
        view.animate().cancel();
        view.setAlpha(1f);
        ColorMatrix muted = new ColorMatrix();
        muted.setSaturation(night ? .78f : .82f);
        if (night) muted.postConcat(new ColorMatrix(new float[] {.86f, 0, 0, 0, 0, 0, .86f, 0, 0, 0, 0, 0, .86f, 0, 0, 0, 0, 0, 1, 0}));
        view.setColorFilter(new ColorMatrixColorFilter(muted));
        view.setTag(binding);
        Bitmap here = cache.get(url);
        view.setImageBitmap(here);
        if (here != null || url.isEmpty() && other.isEmpty()) return;
        WeakReference<ImageView> ref = new WeakReference<>(view);
        disk.execute(() -> draw(url, other, (image, fresh) -> main.post(() -> {
            ImageView target = ref.get();
            // A recycled row (even one that came back to this URL) owns a different binding.
            if (target == null || target.getTag() != binding) return;
            if (image == null) {
                target.setTag(null);
                return;
            }
            target.setImageBitmap(image);
            if (fresh) {
                target.setAlpha(0f);
                target.animate().alpha(1f).setDuration(250);
            }
        })));
    }

    private static void draw(String url, String other, BiConsumer<Bitmap, Boolean> done) {
        Bitmap here = cache.get(url);
        if (here != null || url.isEmpty()) {
            if (here == null && !other.isEmpty()) draw(other, "", done);
            else done.accept(here, false);
            return;
        }
        load(url, picture -> {
            if (picture != null) done.accept(picture.image(), picture.bytes() != null);
            else if (!other.isEmpty() && !url.equals(other)) draw(other, "", done);
            else done.accept(null, false);
        });
    }

    private static void load(String url, Consumer<Picture> done) {
        List<Consumer<Picture>> waiting = loading.get(url);
        if (waiting != null) {
            waiting.add(done);
            return;
        }
        String name = PictureDisk.name(url);
        File keptFile = new File(kept, name), old = legacy(url), list = files.file(name);
        Picture picture = read(keptFile);
        if (picture == null) picture = read(old);
        if (picture != null) {
            cache.put(url, picture.image());
            done.accept(picture);
            return;
        }
        // A damaged retained file still tells us to restore it, even across a restart.
        picture = read(list);
        if (picture != null) {
            if (keptFile.exists() || old.exists()) repair(keptFile, old, picture);
            cache.put(url, picture.image());
            done.accept(picture);
            return;
        }
        files.discard(list);
        if (files.file(name + ".missing").isFile()) {
            done.accept(null);
            return;
        }
        List<Consumer<Picture>> request = new ArrayList<>();
        request.add(done);
        loading.put(url, request);
        net.execute(() -> {
            Reply reply = fetch(url);
            disk.execute(() -> {
                Picture found = reply.picture();
                if (found != null) {
                    files.save(name, found.bytes());
                    if (keptFile.exists() || old.exists()) repair(keptFile, old, found);
                    cache.put(url, found.image());
                } else if (reply.missing()) files.save(name + ".missing", PictureDisk.EMPTY);
                loading.remove(url);
                for (Consumer<Picture> one : request) one.accept(found);
            });
        });
    }

    private static void repair(File file, File old, Picture picture) {
        if (PictureDisk.write(file, picture.bytes(), picture.file())) old.delete();
    }

    private static Bitmap decode(ImageDecoder.Source source) throws IOException {
        return ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
            int side = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            if (side > 2048) decoder.setTargetSampleSize(1 + (side - 1) / 2048);
        });
    }

    private static Picture read(File file) {
        if (!file.isFile()) return null;
        try {
            return new Picture(decode(ImageDecoder.createSource(file)), file, null);
        } catch (IOException e) {
            return null;
        }
    }

    private static final Reply FAILED = new Reply(null, false);
    private static final Reply MISSING = new Reply(null, true);

    private static Reply fetch(String url) {
        HttpURLConnection c = null;
        try {
            if (!(new URL(url).openConnection() instanceof HttpURLConnection http)) return FAILED;
            c = http;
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
                return new Reply(new Picture(decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes))), null, bytes), false);
            }
        } catch (IOException e) {
            return FAILED;
        } finally {
            if (c != null) c.disconnect();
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
