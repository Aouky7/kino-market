package com.koreplay.player.mpv;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Bounded SAF import; this thread never calls MPV or owns a native session. */
final class SubtitleSource {
    static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final Handler IO;
    static {
        HandlerThread thread = new HandlerThread("KoreMPV-SubtitleIO");
        thread.start();
        IO = new Handler(thread.getLooper());
    }
    interface Completion { void complete(SubtitleSource source); }
    final String input;
    volatile boolean cancelled;
    String path, error;
    File temporary;

    SubtitleSource(String input) { this.input = input; }

    void resolve(Context context, Handler worker, Completion completion) {
        IO.post(() -> {
            try {
                if (!cancelled) resolve(context);
            } catch (IOException | RuntimeException error) {
                // Do not surface content URIs, URL credentials, or provider exception text.
                this.error = "Subtitle import failed (unreadable, empty, or over 16 MiB)";
                delete();
            }
            worker.post(() -> completion.complete(this));
        });
    }

    private void resolve(Context context) throws IOException {
        if (input.length() > 8192 || input.indexOf('\0') >= 0 || input.indexOf('\n') >= 0
                || input.indexOf('\r') >= 0) throw new IOException("Invalid subtitle path");
        Uri uri = Uri.parse(input);
        String scheme = uri.getScheme();
        if (scheme != null) scheme = scheme.toLowerCase(Locale.ROOT);
        if ("http".equals(scheme) || "https".equals(scheme)) {
            if (uri.getHost() == null || uri.getHost().isEmpty()) throw new IOException("Missing host");
            path = input;
        } else if ("content".equals(scheme)) {
            File cache = context.getCacheDir();
            if (cache == null) throw new IOException("Missing cache");
            long deadline = System.nanoTime() + 15_000_000_000L;
            // A blocked provider never blocks WORK; late completion is discarded after cancellation.
            try (InputStream stream = context.getContentResolver().openInputStream(uri)) {
                if (stream == null) throw new IOException("Missing stream");
                File copy;
                FileOutputStream destination;
                synchronized (this) {
                    if (cancelled) throw new IOException("Cancelled import");
                    temporary = copy = File.createTempFile("kore-sub-", suffix(uri.getLastPathSegment()), cache);
                    destination = new FileOutputStream(copy);
                }
                try (FileOutputStream output = destination) {
                    byte[] buffer = new byte[8192];
                    int total = 0;
                    for (;;) {
                        if (cancelled || System.nanoTime() > deadline) throw new IOException("Cancelled import");
                        int count = stream.read(buffer);
                        if (count < 0) break;
                        total += count;
                        if (total > MAX_BYTES) throw new IOException("Oversized subtitle");
                        output.write(buffer, 0, count);
                    }
                    if (total == 0) throw new IOException("Empty subtitle");
                }
                path = copy.getAbsolutePath();
            }
        } else if (scheme == null || "file".equals(scheme)) {
            if (scheme != null && uri.getAuthority() != null && !uri.getAuthority().isEmpty()
                    && !"localhost".equalsIgnoreCase(uri.getAuthority())) throw new IOException("Remote file URI");
            String local = scheme == null ? input : uri.getPath();
            if (local == null) throw new IOException("Missing file path");
            File file = new File(local).getCanonicalFile();
            if (!file.isFile() || !file.canRead() || file.length() == 0 || file.length() > MAX_BYTES)
                throw new IOException("Unreadable subtitle");
            path = file.getAbsolutePath();
        } else {
            throw new IOException("Unsupported subtitle scheme");
        }
    }

    private static String suffix(String name) {
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0) {
                String ext = name.substring(dot).toLowerCase(Locale.ROOT);
                if (ext.matches("\\.(srt|ass|ssa|vtt|sub|txt)")) return ext;
            }
        }
        return ".sub";
    }

    synchronized void delete() {
        if (temporary != null) {
            try {
                if (temporary.delete() || !temporary.exists()) temporary = null;
            } catch (SecurityException error) {
                android.util.Log.w("KoreMPV", "subtitle_cache_cleanup_failed");
            }
        }
    }
}
