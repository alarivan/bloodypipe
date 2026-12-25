package app.bloodypipe;

import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Thumbnails: fetched, kept in memory and shown a little muted, so they sit quietly on the water. */
final class Pictures {
    private static final LruCache<String, Bitmap> cache = new LruCache<>(48 * 1024 * 1024) {
        @Override protected int sizeOf(String url, Bitmap picture) {
            return picture.getByteCount();
        }
    };
    private static final ExecutorService net = Executors.newFixedThreadPool(6);
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Where those of downloaded videos are kept, for when there is no network; set before any is shown. */
    private static File folder;

    private Pictures() {}

    static void keptIn(File folder) {
        Pictures.folder = folder;
    }

    private static File kept(String url) {
        return new File(folder, Integer.toHexString(url.hashCode()));
    }

    /** Fetches a picture to be kept; a video without one is still downloaded. Not on the main thread. */
    static void keep(String url) {
        File file = kept(url), part = new File(file.getPath() + ".part");
        if (url.isEmpty() || file.exists()) return;
        folder.mkdirs();
        try (InputStream in = open(url)) {
            Files.copy(in, part.toPath(), StandardCopyOption.REPLACE_EXISTING);
            part.renameTo(file);
        } catch (IOException e) {
            part.delete();
        }
    }

    static void drop(String url) {
        kept(url).delete();
    }

    static void show(ImageView view, String url) {
        show(view, url, url);
    }

    /** A frame of the video, not muted, where its thumbnail would stand until the picture comes. */
    static void frame(ImageView still, Bitmap frame) {
        still.clearColorFilter();
        still.setImageBitmap(frame);
        // The next picture is shown anew.
        still.setTag(null);
    }

    /** As {@link #show(ImageView, String)}, taking {@code other} where there is no picture at {@code url}. */
    static void show(ImageView view, String url, String other) {
        if (url.equals(view.getTag())) return;
        boolean night = (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        ColorMatrix muted = new ColorMatrix();
        muted.setSaturation(night ? .78f : .82f);
        if (night) muted.postConcat(new ColorMatrix(new float[] {.86f, 0, 0, 0, 0, 0, .86f, 0, 0, 0, 0, 0, .86f, 0, 0, 0, 0, 0, 1, 0}));
        view.setColorFilter(new ColorMatrixColorFilter(muted));
        // The row may show another video by the time this one's picture comes.
        view.setTag(url);
        Bitmap here = cache.get(url);
        view.setImageDrawable(null);
        if (here != null) view.setImageBitmap(here);
        if (here != null || url.isEmpty()) return;
        net.execute(() -> {
            // Scrolled past before its turn came.
            if (!url.equals(view.getTag())) return;
            Bitmap first = load(url);
            Bitmap made = first != null || other.equals(url) ? first : load(other);
            if (made != null) cache.put(url, made);
            main.post(() -> {
                if (!url.equals(view.getTag()) || view.getDrawable() != null) return;
                if (made == null) {
                    // Asked for again the next time the row is shown.
                    view.setTag(null);
                    return;
                }
                view.setImageBitmap(made);
                view.setAlpha(0f);
                view.animate().alpha(1f).setDuration(250);
            });
        });
    }

    private static InputStream open(String url) throws IOException {
        URLConnection c = new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        return c.getInputStream();
    }

    private static Bitmap load(String url) {
        File file = kept(url);
        if (file.exists()) return BitmapFactory.decodeFile(file.getPath());
        try (InputStream in = open(url)) {
            return BitmapFactory.decodeStream(in);
        } catch (IOException e) {
            return null;
        }
    }
}
