package app.bloodypipe;

import android.net.Uri;
import android.util.Log;

import androidx.media3.datasource.ByteArrayDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceUtil;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The net, but for the files of subtitles loaded beside a video: one that cannot be had, or is none, reads as an empty
 * one, so the video plays on. To the player any other failure there would be the video's.
 */
final class Subtitles implements DataSource {
    /** The address of an empty sound, for what has to stand beside one: an AMR file with a frame that says nothing. */
    static final Uri EMPTY = Uri.parse("empty:sound");
    private static final byte[] SOUND = {'#', '!', 'A', 'M', 'R', '\n', 0x7C};
    /** A file without a line. */
    private static final byte[] NONE = {'\n'};

    private final DataSource net;
    private final Set<Uri> files;
    /** What the open one is read from. */
    private DataSource from;

    private Subtitles(DataSource net, Set<Uri> files) {
        this.net = net;
        this.files = files;
        from = net;
    }

    static DataSource.Factory forgiving(DataSource.Factory net, Set<Uri> files) {
        return () -> new Subtitles(net.createDataSource(), files);
    }

    @Override public long open(DataSpec spec) throws IOException {
        from = net;
        boolean empty = spec.uri.equals(EMPTY);
        if (!empty && !files.contains(spec.uri)) return net.open(spec);
        from = new ByteArrayDataSource(empty ? SOUND : fetched(spec));
        return from.open(spec);
    }

    private byte[] fetched(DataSpec spec) {
        try {
            net.open(spec);
            byte[] got = DataSourceUtil.readToEnd(net);
            // YouTube may answer with nothing at all.
            if (got.length > 0) return got;
        } catch (IOException e) {
            Log.w("Bloodypipe", "no subtitles", e);
        } finally {
            DataSourceUtil.closeQuietly(net);
        }
        return NONE;
    }

    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        return from.read(buffer, offset, length);
    }

    @Override public Uri getUri() {
        return from.getUri();
    }

    @Override public Map<String, List<String>> getResponseHeaders() {
        return from.getResponseHeaders();
    }

    @Override public void addTransferListener(TransferListener listener) {
        net.addTransferListener(listener);
    }

    @Override public void close() throws IOException {
        from.close();
    }
}
