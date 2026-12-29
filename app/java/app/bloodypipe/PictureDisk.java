package app.bloodypipe;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;

/** Encoded pictures and missing markers, oldest writes first. Owned by the picture disk thread. */
final class PictureDisk {
    static final byte[] EMPTY = {};
    private static final String PART = ".part";
    private final File folder;
    private final long limit;
    private long used = -1;

    private record Entry(File file, long size, long date) {}

    PictureDisk(File folder, long limit) {
        this.folder = folder;
        this.limit = limit;
    }

    static String name(String url) {
        try {
            byte[] key = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(key);
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    File file(String name) {
        return new File(folder, name);
    }

    void discard(File file) {
        if (file.delete()) used = -1;
    }

    void save(String name, byte[] data) {
        long size = cost(data.length);
        if (size > limit) return;
        File file = file(name);
        long old = file.isFile() ? cost(file.length()) : 0;
        if (used < 0 || used - old + size > limit) {
            used = 0;
            List<Entry> all = new ArrayList<>();
            File[] onDisk = folder.listFiles();
            if (onDisk != null) for (File entry : onDisk) {
                if (entry.getName().equals(PART)) continue;
                long bytes = cost(entry.length());
                used += bytes;
                all.add(new Entry(entry, bytes, entry.lastModified()));
            }
            if (used - old + size > limit) {
                // Leave a little room so a full cache does not have to scan on every write.
                long target = Math.max(size, limit - (limit >> 4));
                all.sort(Comparator.comparingLong(Entry::date));
                for (Entry entry : all) {
                    if (!entry.file().equals(file) && entry.file().delete()) used -= entry.size();
                    if (used - old + size <= target) break;
                }
            }
        }
        if (used - old + size <= limit && write(file, data, null)) used += size - old;
    }

    private static long cost(long size) {
        // Even an empty marker uses space on disk.
        return Math.max(4096, size);
    }

    /** Writes beside the destination so an interrupted write leaves the old picture alone. */
    static boolean write(File file, byte[] data, File from) {
        File folder = file.getParentFile();
        File part = new File(folder, PART);
        try {
            Files.createDirectories(folder.toPath());
            if (from == null) Files.write(part.toPath(), data);
            else Files.copy(from.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            part.delete();
            return false;
        }
    }
}
