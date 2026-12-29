package app.bloodypipe;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/** Standalone JVM check for the disk store; no emulator or Android SDK needed. */
final class PictureDiskTest {
    public static void main(String[] args) throws IOException {
        Path root = Files.createTempDirectory("picture-disk-test");
        try {
            File lists = root.resolve("cache/pictures").toFile();
            File kept = root.resolve("files/pictures/kept").toFile();
            long limit = 3 * 4096 + 1024;
            PictureDisk disk = new PictureDisk(lists, limit);
            String older = PictureDisk.name("https://example.test/Aa");
            String newer = PictureDisk.name("https://example.test/BB");
            byte[] bytes = {1, 2, 3};
            disk.save(older, bytes);
            disk.save(newer, bytes);
            disk.save("absent.missing", PictureDisk.EMPTY);
            assert disk.file(older).setLastModified(1000);
            assert disk.file(newer).setLastModified(2000);
            assert disk.file("absent.missing").setLastModified(3000);
            assert PictureDisk.write(kept, null, disk.file(older));

            // An interrupted write cannot evict older files before the replacement lands.
            Path part = lists.toPath().resolve(".part");
            Files.createDirectory(part);
            Files.write(part.resolve("blocked"), bytes);
            disk.save("failed", bytes);
            assert disk.file(older).isFile() : "failed install evicted the oldest image";
            assert !disk.file("failed").exists();
            Files.delete(part.resolve("blocked"));
            Files.delete(part);

            // Emulate a stop after renaming the newest image but before pruning.
            assert PictureDisk.write(disk.file("latest"), bytes, null);
            assert disk.file("latest").setLastModified(4000);
            Files.write(part, bytes);
            disk = new PictureDisk(lists, limit);
            assert !Files.exists(part) : "abandoned staging file survived startup";
            assert !disk.file(older).exists() : "oldest image survived eviction after restart";
            assert disk.file(newer).isFile() : "newer image evicted first";
            assert disk.file("absent.missing").isFile() : "missing marker did not survive";
            assert disk.file("latest").isFile() : "new image was not written";
            assert !PictureDisk.write(kept, null, disk.file(older));
            assert Files.mismatch(kept.toPath(), disk.file(newer).toPath()) == -1 : "retained artwork was lost";

            disk.save("too-big", new byte[(int) limit + 1]);
            assert !disk.file("too-big").exists();
            assert disk.file("latest").isFile() : "oversize image evicted cached artwork";

            disk.save("next", bytes);
            assert !disk.file(newer).exists() : "a successful install did not prune the oldest image";
            assert disk.file("next").isFile();
        } finally {
            try (Stream<Path> paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
