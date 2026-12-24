import com.winlator.core.ArchivePathUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Pure-JVM tests for archive path traversal and symlink escape prevention. */
public final class ArchivePathUtilsTest {
    private static int passed;
    private static int failed;

    private static void check(String name, boolean actual, boolean expected) {
        if (actual == expected) {
            passed++;
            System.out.println("  PASS  " + name);
        } else {
            failed++;
            System.out.println("  FAIL  " + name + " -> got " + actual + ", expected " + expected);
        }
    }

    private static boolean resolves(File root, String path) {
        try {
            ArchivePathUtils.resolveEntry(root, path);
            return true;
        } catch (IOException expected) {
            return false;
        }
    }

    private static boolean symlinkAllowed(File root, File link, String target) {
        try {
            ArchivePathUtils.validateSymlinkTarget(root, link, target);
            return true;
        } catch (IOException expected) {
            return false;
        }
    }

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("archive-path");
        File root = temp.resolve("root").toFile();
        if (!root.mkdirs()) throw new IOException("Cannot create test root");
        File link = new File(root, "nested/link");

        check("normal relative entry", resolves(root, "nested/game.exe"), true);
        check("dot prefix entry", resolves(root, "./nested/game.exe"), true);
        check("parent traversal rejected", resolves(root, "../escape"), false);
        check("absolute path rejected", resolves(root, "/tmp/escape"), false);
        check("Windows drive path rejected", resolves(root, "C:/escape"), false);
        check("backslash path rejected", resolves(root, "nested\\\\escape"), false);
        check("empty path rejected", resolves(root, ""), false);

        check("relative symlink inside root", symlinkAllowed(root, link, "../game/data"), true);
        check("symlink escaping root rejected", symlinkAllowed(root, link, "../../../outside"), false);
        check("absolute symlink rejected", symlinkAllowed(root, link, "/etc/passwd"), false);
        check("Windows absolute symlink rejected", symlinkAllowed(root, link, "C:/Windows"), false);

        System.out.println("\nArchivePathUtils: " + passed + " passed, " + failed + " failed");
        if (failed != 0) System.exit(1);
    }
}
