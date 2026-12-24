package com.winlator.core;

import android.app.Activity;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public abstract class HttpUtils {
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_TEXT_RESPONSE_BYTES = 8 * 1024 * 1024;
    private static final long MAX_FILE_DOWNLOAD_BYTES = 2L * 1024 * 1024 * 1024;
    private static final ExecutorService DOWNLOAD_EXECUTOR = Executors.newFixedThreadPool(2);

    private static HttpURLConnection openHttpsConnection(String address) throws Exception {
        URL url = new URL(address);
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IllegalArgumentException("Only HTTPS downloads are allowed");
        }
        HttpURLConnection connection = (HttpURLConnection)url.openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        connection.setUseCaches(false);
        try {
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new java.io.IOException("Unexpected HTTP status: " + responseCode);
            }
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new java.io.IOException("HTTPS downgrade redirect rejected");
            }
            return connection;
        } catch (Exception e) {
            connection.disconnect();
            throw e;
        }
    }

    private static void downloadAsync(String address, Callback<String> onDownloadComplete) {
        HttpURLConnection connection = null;
        try {
            connection = openHttpsConnection(address);
            long declaredLength = connection.getContentLengthLong();
            if (declaredLength > MAX_TEXT_RESPONSE_BYTES) {
                throw new java.io.IOException("Text response exceeds size limit");
            }

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = new BufferedInputStream(connection.getInputStream())) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + (long)count > MAX_TEXT_RESPONSE_BYTES) {
                        throw new java.io.IOException("Text response exceeds size limit");
                    }
                    bytes.write(buffer, 0, count);
                }
            }
            onDownloadComplete.call(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            onDownloadComplete.call(null);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    public static void download(final String url, final Callback<String> onDownloadComplete) {
        DOWNLOAD_EXECUTOR.execute(() -> downloadAsync(url, onDownloadComplete));
    }

    private static boolean downloadAsync(String address, File destination, AtomicBoolean interruptRef,
                                         Callback<Integer> onPublishProgress) {
        HttpURLConnection connection = null;
        File temp = null;
        try {
            interruptRef.set(false);
            File parent = destination.getAbsoluteFile().getParentFile();
            if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
                throw new java.io.IOException("Unable to create download directory");
            }
            temp = File.createTempFile(destination.getName() + ".download-", ".part", parent);
            connection = openHttpsConnection(address);
            long declaredLength = connection.getContentLengthLong();
            if (declaredLength > MAX_FILE_DOWNLOAD_BYTES) {
                throw new java.io.IOException("Download exceeds size limit");
            }

            long totalSize = 0;
            try (InputStream input = new BufferedInputStream(connection.getInputStream(), StreamUtils.BUFFER_SIZE);
                 FileOutputStream output = new FileOutputStream(temp)) {
                byte[] buffer = new byte[StreamUtils.BUFFER_SIZE];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (interruptRef.get()) throw new java.io.IOException("Download cancelled");
                    totalSize += count;
                    if (totalSize > MAX_FILE_DOWNLOAD_BYTES) {
                        throw new java.io.IOException("Download exceeds size limit");
                    }
                    output.write(buffer, 0, count);
                    if (onPublishProgress != null && declaredLength > 0) {
                        int progress = (int)Math.min(100L, totalSize * 100L / declaredLength);
                        onPublishProgress.call(progress);
                    }
                }
                output.flush();
                output.getFD().sync();
            }

            if (interruptRef.get()) throw new java.io.IOException("Download cancelled");
            if (declaredLength >= 0 && totalSize != declaredLength) {
                throw new java.io.IOException("Downloaded length does not match Content-Length");
            }

            try {
                Files.move(temp.toPath(), destination.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            temp = null;
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
            if (temp != null && temp.exists()) temp.delete();
        }
    }

    public static void download(final Activity activity, final String url, final File destination,
                                final Callback<Boolean> onDownloadComplete) {
        final DownloadProgressDialog dialog = new DownloadProgressDialog(activity);
        final AtomicBoolean interruptRef = new AtomicBoolean();
        dialog.show(() -> interruptRef.set(true));
        DOWNLOAD_EXECUTOR.execute(() -> {
            boolean success = downloadAsync(url, destination, interruptRef, (progress) ->
                    activity.runOnUiThread(() -> dialog.setProgress(progress)));
            activity.runOnUiThread(() -> {
                dialog.close();
                onDownloadComplete.call(success);
            });
        });
    }
}
