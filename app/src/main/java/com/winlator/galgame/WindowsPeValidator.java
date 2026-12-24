package com.winlator.galgame;

import java.io.File;
import java.io.RandomAccessFile;

/**
 * Minimal structural validation for Windows PE launchers.
 *
 * <p>This deliberately validates the DOS header, PE signature, machine and optional-header
 * magic. It does not claim that the executable is trusted or safe to run.
 */
public final class WindowsPeValidator {
    private static final int IMAGE_FILE_MACHINE_I386 = 0x014c;
    private static final int IMAGE_FILE_MACHINE_AMD64 = 0x8664;
    private static final int PE32_MAGIC = 0x010b;
    private static final int PE32_PLUS_MAGIC = 0x020b;

    private WindowsPeValidator() {}

    public static boolean isValid(File file) {
        if (file == null || !file.isFile()) return false;
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            if (input.length() < 0x40) return false;
            if (input.read() != 'M' || input.read() != 'Z') return false;

            input.seek(0x3c);
            int peOffset = Integer.reverseBytes(input.readInt());
            if (peOffset < 0x40 || peOffset > input.length() - 26) return false;

            input.seek(peOffset);
            if (input.read() != 'P' || input.read() != 'E'
                    || input.read() != 0 || input.read() != 0) return false;

            int machine = readUnsignedShortLE(input);
            if (machine != IMAGE_FILE_MACHINE_I386 && machine != IMAGE_FILE_MACHINE_AMD64) {
                return false;
            }

            input.skipBytes(14); // section count + timestamps + symbol table fields
            int optionalHeaderSize = readUnsignedShortLE(input);
            input.skipBytes(2);  // characteristics
            if (optionalHeaderSize < 2 || peOffset + 24L + optionalHeaderSize > input.length()) {
                return false;
            }

            int optionalMagic = readUnsignedShortLE(input);
            return optionalMagic == PE32_MAGIC || optionalMagic == PE32_PLUS_MAGIC;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static int readUnsignedShortLE(RandomAccessFile input) throws Exception {
        int low = input.read();
        int high = input.read();
        if (low < 0 || high < 0) throw new java.io.EOFException();
        return low | (high << 8);
    }
}
