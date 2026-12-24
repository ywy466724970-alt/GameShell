import com.winlator.galgame.WindowsPeValidator;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;

/** Pure-JVM regression tests for PE launcher validation. */
public final class WindowsPeValidatorTest {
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

    private static File createPe(Path path, int machine, int magic) throws Exception {
        byte[] bytes = new byte[512];
        bytes[0] = 'M';
        bytes[1] = 'Z';
        int pe = 0x80;
        bytes[0x3c] = (byte) pe;
        bytes[0x3d] = (byte) (pe >>> 8);
        bytes[0x3e] = (byte) (pe >>> 16);
        bytes[0x3f] = (byte) (pe >>> 24);
        bytes[pe] = 'P';
        bytes[pe + 1] = 'E';
        bytes[pe + 2] = 0;
        bytes[pe + 3] = 0;
        bytes[pe + 4] = (byte) machine;
        bytes[pe + 5] = (byte) (machine >>> 8);
        bytes[pe + 20] = (byte) 0xf0;
        bytes[pe + 21] = 0;
        bytes[pe + 24] = (byte) magic;
        bytes[pe + 25] = (byte) (magic >>> 8);
        Files.write(path, bytes);
        return path.toFile();
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("pe-validator");
        File pe32 = createPe(root.resolve("game32.exe"), 0x014c, 0x010b);
        File pe64 = createPe(root.resolve("game64.exe"), 0x8664, 0x020b);
        File mzOnly = root.resolve("mz-only.exe").toFile();
        Files.write(mzOnly.toPath(), new byte[]{'M', 'Z'});
        File wrongMachine = createPe(root.resolve("arm.exe"), 0xaa64, 0x020b);
        File badSignature = createPe(root.resolve("bad-signature.exe"), 0x8664, 0x020b);
        try (RandomAccessFile raf = new RandomAccessFile(badSignature, "rw")) {
            raf.seek(0x80);
            raf.write('N');
        }
        File truncated = root.resolve("truncated.exe").toFile();
        Files.write(truncated.toPath(), new byte[0x90]);

        check("valid PE32", WindowsPeValidator.isValid(pe32), true);
        check("valid PE32+", WindowsPeValidator.isValid(pe64), true);
        check("MZ stub is not a PE", WindowsPeValidator.isValid(mzOnly), false);
        check("non-x86 machine rejected", WindowsPeValidator.isValid(wrongMachine), false);
        check("bad PE signature rejected", WindowsPeValidator.isValid(badSignature), false);
        check("truncated PE rejected", WindowsPeValidator.isValid(truncated), false);
        check("null file rejected", WindowsPeValidator.isValid(null), false);

        System.out.println("\nWindowsPeValidator: " + passed + " passed, " + failed + " failed");
        if (failed != 0) System.exit(1);
    }
}
