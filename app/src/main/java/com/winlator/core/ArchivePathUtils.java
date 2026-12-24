package com.winlator.core;

import java.io.File;
import java.io.IOException;

/**
 * Path validation for archive extraction.
 *
 * <p>Archive entry names are untrusted. Resolve them against the extraction root and
 * reject absolute paths or paths that escape the root after canonical resolution.
 */
public final class ArchivePathUtils {
    private ArchivePathUtils() {}

    public static File resolveEntry(File destination, String entryName) throws IOException {
        if (destination == null || entryName == null || entryName.isEmpty()) {
            throw new IOException("Invalid archive entry path");
        }
        if (entryName.indexOf('\\') >= 0 || entryName.startsWith("/")
                || entryName.matches("^[A-Za-z]:.*")) {
            throw new IOException("Absolute or platform-specific archive path rejected: " + entryName);
        }

        StringBuilder normalized = new StringBuilder();
        for (String part : entryName.split("/")) {
            if (part.isEmpty() || ".".equals(part)) continue;
            if ("..".equals(part)) {
                throw new IOException("Archive path traversal rejected: " + entryName);
            }
            if (normalized.length() > 0) normalized.append(File.separatorChar);
            normalized.append(part);
        }

        File root = destination.getCanonicalFile();
        File candidate = normalized.length() == 0
                ? root : new File(root, normalized.toString());
        ensureInside(root, candidate.getCanonicalFile(), entryName);
        return candidate;
    }

    public static void validateSymlinkTarget(File destination, File link, String target)
            throws IOException {
        if (destination == null || link == null || target == null || target.isEmpty()
                || target.startsWith("/") || target.matches("^[A-Za-z]:.*")) {
            throw new IOException("Absolute or empty archive symlink target rejected");
        }
        File root = destination.getCanonicalFile();
        File parent = link.getParentFile();
        if (parent == null) throw new IOException("Archive symlink has no parent");
        File canonicalParent = parent.getCanonicalFile();
        ensureInside(root, canonicalParent, link.getPath());
        File resolvedTarget = new File(parent, target).getCanonicalFile();
        ensureInside(root, resolvedTarget, target);
    }

    public static void validateEntryFile(File destination, File entry) throws IOException {
        if (destination == null || entry == null) throw new IOException("Invalid archive entry target");
        ensureInside(destination.getCanonicalFile(), entry.getCanonicalFile(), entry.getPath());
    }

    public static void ensureParentInside(File destination, File entry) throws IOException {
        File root = destination.getCanonicalFile();
        File parent = entry.getParentFile();
        if (parent == null) throw new IOException("Archive entry has no parent: " + entry);
        if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("Unable to create archive entry parent: " + parent);
        }
        ensureInside(root, parent.getCanonicalFile(), entry.getPath());
    }

    private static void ensureInside(File root, File candidate, String original)
            throws IOException {
        String rootPath = root.getPath();
        String candidatePath = candidate.getPath();
        if (!candidatePath.equals(rootPath)
                && !candidatePath.startsWith(rootPath + File.separator)) {
            throw new IOException("Archive entry escapes destination: " + original);
        }
    }
}
