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
import java.util.function.Predicate;

/** Encoded pictures and missing markers, oldest writes first. Owned by the picture disk thread. */
final class PictureDisk {
    static final byte[] EMPTY = {};
    private static final String PART = ".part";
    private final File folder;
    private final long limit;
    private final Predicate<File> mayEvict;
    private long used;

    private record Entry(File file, long size, long date) {}

    PictureDisk(File folder, long limit, Predicate<File> mayEvict) {
        this.folder = folder;
        this.limit = limit;
        this.mayEvict = mayEvict;
        cleanPart(folder);
        prune(null);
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
        if (!file.isFile()) return;
        long size = cost(file.length());
        if (file.delete()) used -= size;
    }

    void save(String name, byte[] data) {
        long size = cost(data.length);
        if (size > limit) return;
        File file = file(name);
        // Install first: a failed or interrupted write must not evict anything.
        if (file.isFile() || !write(file, data, null)) return;
        used += size;
        if (used > limit) {
            prune(file);
            if (used > limit) discard(file);
        }
    }

    private void prune(File newest) {
        used = 0;
        File[] onDisk = folder.listFiles();
        if (onDisk == null) return;
        List<Entry> all = new ArrayList<>(onDisk.length);
        for (File entry : onDisk) {
            if (!entry.isFile() || entry.getName().equals(PART)) continue;
            long bytes = cost(entry.length());
            used += bytes;
            if (!entry.equals(newest)) all.add(new Entry(entry, bytes, entry.lastModified()));
        }
        if (used <= limit) return;
        // Leave a little room so a full cache does not have to scan on every write.
        long target = Math.max(newest == null ? 0 : cost(newest.length()), limit - (limit >> 4));
        all.sort(Comparator.comparingLong(Entry::date));
        // Only delete existing entries once we know the new one can fit without losing a pending pin.
        long remaining = used;
        int count = 0;
        for (Entry entry : all) {
            if (!mayEvict.test(entry.file())) continue;
            all.set(count++, entry);
            remaining -= entry.size();
            if (remaining <= target) break;
        }
        if (newest != null && remaining > limit) return;
        for (int i = 0; i < count; i++) {
            Entry entry = all.get(i);
            if (entry.file().delete()) used -= entry.size();
        }
    }

    private static long cost(long size) {
        // Even an empty marker uses space on disk.
        return Math.max(4096, (size + 4095) & ~4095L);
    }

    static void cleanPart(File folder) {
        new File(folder, PART).delete();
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
