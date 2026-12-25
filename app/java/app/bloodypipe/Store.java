package app.bloodypipe;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStatVfs;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The finished files, in Download/Bloodypipe or in the folder chosen: picture and sound joined as they are, nothing
 * coded anew; subtitles as they came.
 */
final class Store {
    private Store() {}

    /**
     * Makes the file Blood's {@code fetch} names of the pieces; null when stopped before it was whole. {@code mark}
     * notes it while it is half made, so that one left by an ended app goes before the next try.
     */
    static Uri save(Context context, JSONObject fetch, List<File> pieces, File mark, AtomicBoolean stop) throws IOException {
        discard(context, mark);
        ContentResolver resolver = context.getContentResolver();
        String folder = fetch.optString("folder"), mime = fetch.optString("mime");
        Uri to = create(context, folder, fetch.optString("name"), mime);
        boolean whole = false;
        try {
            Files.write(mark.toPath(), to.toString().getBytes(StandardCharsets.UTF_8));
            try (ParcelFileDescriptor out = resolver.openFileDescriptor(to, "rwt")) {
                FileDescriptor file = out.getFileDescriptor();
                try {
                    if (mime.startsWith("application/")) {
                        try (OutputStream copy = new FileOutputStream(file)) {
                            Files.copy(pieces.get(0).toPath(), copy);
                        }
                    } else {
                        // Asked first: with no room left a muxer may claim success, or end the process.
                        long all = 0;
                        for (File piece : pieces) all += piece.length();
                        if (room(file) < all) throw new Downloads.Unfetched("space");
                        join(pieces, file, mime.endsWith("webm")
                                ? MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM : MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, stop);
                    }
                } catch (IOException | RuntimeException e) {
                    // Asked here: with the half-made file gone there would seem to be room again.
                    if (room(file) < Downloads.RANGE) throw new Downloads.Unfetched("space");
                    throw e;
                }
            }
            if (stop.get()) return null;
            if (folder.isEmpty()) {
                ContentValues shown = new ContentValues();
                shown.put(MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(to, shown, null, null);
            }
            mark.delete();
            whole = true;
            return to;
        } finally {
            if (!whole) discard(context, mark);
        }
    }

    /** The bytes still free where {@code file} is. */
    private static long room(FileDescriptor file) throws IOException {
        try {
            StructStatVfs at = Os.fstatvfs(file);
            return at.f_bavail * at.f_frsize;
        } catch (ErrnoException e) {
            throw new IOException(e);
        }
    }

    /** Why a finished file cannot be read: `gone`, `denied`, or empty when it can. */
    static String trouble(Context context, Uri file) {
        try (ParcelFileDescriptor in = context.getContentResolver().openFileDescriptor(file, "r")) {
            return "";
        } catch (SecurityException e) {
            // The leave to use the folder was taken back.
            return "denied";
        } catch (IOException | IllegalArgumentException e) {
            // A folder's provider answers for a file that is not there with either.
            return "gone";
        }
    }

    /** A new, empty file; Android gives it another name rather than overwrite one. */
    private static Uri create(Context context, String folder, String name, String mime) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        try {
            Uri made;
            if (folder.isEmpty()) {
                ContentValues file = new ContentValues();
                file.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                file.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                file.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Bloodypipe");
                file.put(MediaStore.MediaColumns.IS_PENDING, 1);
                made = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, file);
            } else {
                Uri tree = Uri.parse(folder);
                Uri in = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                made = DocumentsContract.createDocument(resolver, in, mime, name);
            }
            if (made != null) return made;
        } catch (IOException | RuntimeException e) {
            Log.w("Bloodypipe", "no file", e);
        }
        // The folder was deleted, or the leave to write in it was taken back.
        throw new Downloads.Unfetched("folder");
    }

    /** The half-made file {@code mark} notes, and the note. */
    static void discard(Context context, File mark) {
        if (!mark.exists()) return;
        try {
            delete(context, Uri.parse(new String(Files.readAllBytes(mark.toPath()), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            Log.w("Bloodypipe", "not deleted", e);
        }
        mark.delete();
    }

    static void delete(Context context, Uri file) {
        try {
            if (DocumentsContract.isDocumentUri(context, file)) DocumentsContract.deleteDocument(context.getContentResolver(), file);
            else context.getContentResolver().delete(file, null, null);
        } catch (IOException | RuntimeException e) {
            // Gone already, or no longer ours.
            Log.w("Bloodypipe", "not deleted", e);
        }
    }

    /** Copies the one track of each piece into one file, by their times, so picture and sound lie side by side. */
    private static void join(List<File> pieces, FileDescriptor to, int format, AtomicBoolean stop) throws IOException {
        MediaExtractor[] from = new MediaExtractor[pieces.size()];
        int[] track = new int[pieces.size()];
        MediaMuxer muxer = new MediaMuxer(to, format);
        try {
            for (int i = 0; i < from.length; i++) {
                from[i] = new MediaExtractor();
                from[i].setDataSource(pieces.get(i).getPath());
                from[i].selectTrack(0);
                track[i] = muxer.addTrack(from[i].getTrackFormat(0));
            }
            muxer.start();
            ByteBuffer sample = ByteBuffer.allocateDirect(1 << 20);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!stop.get()) {
                int next = -1;
                for (int i = 0; i < from.length; i++) {
                    if (from[i].getSampleTrackIndex() >= 0 && (next < 0 || from[i].getSampleTime() < from[next].getSampleTime())) next = i;
                }
                if (next < 0) {
                    muxer.stop();
                    return;
                }
                if (from[next].getSampleSize() > sample.capacity()) sample = ByteBuffer.allocateDirect((int) from[next].getSampleSize() * 2);
                int size = from[next].readSampleData(sample, 0);
                boolean key = (from[next].getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                info.set(0, size, from[next].getSampleTime(), key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                muxer.writeSampleData(track[next], sample, info);
                from[next].advance();
            }
        } finally {
            for (MediaExtractor e : from) if (e != null) e.release();
            muxer.release();
        }
    }
}
