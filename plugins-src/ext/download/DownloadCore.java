package com.github.tvbox.osc.mobile.ext.download;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import org.json.JSONArray;
import org.json.JSONObject;

/** Download engine: queue, persistence, direct (Range) and HLS downloads. */
public final class DownloadCore {
    static final String TAG = "KinoDownload";
    private static final String TASKS_FILE = "tasks.json";
    private static Context appContext;
    private static final LinkedHashMap<String, DownloadTask> TASKS = new LinkedHashMap<String, DownloadTask>();
    private static final Set<String> RUNNING = new HashSet<String>();
    private static final ExecutorService POOL = Executors.newCachedThreadPool();
    private static boolean loaded;
    private static long lastSave;
    /** Read by the settings row during composition, so the row refreshes without leaving the page. */
    private static final androidx.compose.runtime.MutableState<String> SUMMARY_STATE =
            androidx.compose.runtime.SnapshotStateKt.mutableStateOf("",
                    androidx.compose.runtime.SnapshotStateKt.structuralEqualityPolicy());
    private static final Handler SUMMARY_HANDLER = new Handler(Looper.getMainLooper());
    private static final Runnable SUMMARY_TICK = new Runnable() {
        public void run() {
            try {
                String next = summaryShort();
                if (!next.equals(SUMMARY_STATE.getValue())) SUMMARY_STATE.setValue(next);
            } catch (Throwable ignored) {
            }
            SUMMARY_HANDLER.postDelayed(this, 1000L);
        }
    };
    private static boolean summaryStarted;

    private DownloadCore() {}

    /** Error that retrying cannot fix (expired link, 4xx). */
    static final class FatalException extends IOException {
        FatalException(String message) {
            super(message);
        }
    }

    /** Error about the content or the local storage itself: never fixed by a fresh link. */
    static final class ContentException extends IOException {
        ContentException(String message) {
            super(message);
        }
    }

    /** The server ignored our Range request, so parts cannot be fetched in parallel. */
    static final class SegUnsupported extends IOException {
        SegUnsupported() {
            super("服务器不支持分段");
        }
    }

    private static final int SEG_PARTS = 4;
    private static final long SEG_MIN_TOTAL = 8L * 1024 * 1024;

    /** One byte range of a direct download, fetched by its own connection. */
    static final class Seg {
        final long start;
        final long end;
        volatile long done;

        Seg(long start, long end) {
            this.start = start;
            this.end = end;
        }

        long size() {
            return end - start;
        }
    }

    static Context context() {
        if (appContext == null) {
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                Object app = at.getMethod("currentApplication").invoke(null);
                if (app instanceof Context) appContext = ((Context) app).getApplicationContext();
            } catch (Throwable ignored) {
            }
        }
        return appContext;
    }

    public static void attach(Context c) {
        if (c == null) return;
        ensureSummaryTicker();
        boolean any;
        synchronized (DownloadCore.class) {
            if (appContext == null) appContext = c.getApplicationContext();
            loadLocked();
            for (DownloadTask t : TASKS.values()) {
                if (t.state == DownloadTask.DOWNLOADING || t.state == DownloadTask.WAITING) {
                    // A worker alive in this process keeps its state; only stale rows from a previous process are re-queued.
                    if (RUNNING.contains(t.id)) continue;
                    t.state = DownloadTask.QUEUED;
                    t.error = null;
                }
            }
            scheduleLocked();
            any = hasActive();
        }
        if (any) startService(c);
    }

    public static void resumePending(Context c) {
        attach(c);
    }

    public static String enqueue(String url, Map<String, String> headers, String title) {
        if (url == null || url.trim().isEmpty()) return null;
        Context c = context();
        if (c == null) return null;
        String id;
        synchronized (DownloadCore.class) {
            loadLocked();
            String cleanUrl = url.trim();
            String cleanTitle = title == null || title.trim().isEmpty() ? "视频" : title.trim();
            // Re-adding the same media from the player refreshes an expired link instead of duplicating it.
            for (DownloadTask e : TASKS.values()) {
                boolean sameBase = redact(cleanUrl).equals(redact(e.url));
                boolean sameTitle = !"视频".equals(cleanTitle) && cleanTitle.equals(e.title);
                if (!sameBase && !sameTitle) continue;
                if (e.state == DownloadTask.DOWNLOADING || e.state == DownloadTask.QUEUED) return e.id;
                if (e.state == DownloadTask.DONE) return e.id;
                e.url = cleanUrl;
                if (headers != null) {
                    for (Map.Entry<String, String> h : headers.entrySet()) {
                        if (h.getKey() != null && h.getValue() != null) e.headers.put(h.getKey(), h.getValue());
                    }
                }
                e.generation++;
                e.pauseFlag = false;
                e.cancelFlag = false;
                e.error = null;
                e.state = DownloadTask.QUEUED;
                saveLocked();
                log("refresh " + e.id + " title=" + e.title + " url=" + redact(e.url));
                scheduleLocked();
                startService(c);
                return e.id;
            }
            DownloadTask t = new DownloadTask();
            id = "d" + System.currentTimeMillis() + "_" + (TASKS.size() + 1);
            t.id = id;
            t.url = cleanUrl;
            t.title = cleanTitle;
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) t.headers.put(e.getKey(), e.getValue());
                }
            }
            t.created = System.currentTimeMillis();
            TASKS.put(id, t);
            saveLocked();
            log("enqueue " + id + " title=" + t.title + " url=" + redact(t.url));
            scheduleLocked();
        }
        startService(c);
        return id;
    }

    static void startService(Context c) {
        try {
            Intent i = new Intent();
            i.setClassName(c.getPackageName(), "com.github.tvbox.osc.mobile.download.DownloadService");
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable e) {
            Log.w(TAG, "startService failed", e);
        }
    }

    private static void loadLocked() {
        if (loaded) return;
        loaded = true;
        Context c = context();
        if (c == null) return;
        File f = new File(c.getFilesDir(), "kino-download/" + TASKS_FILE);
        if (!f.isFile()) return;
        try {
            String text = readText(f);
            JSONArray arr = new JSONArray(text);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                DownloadTask t = DownloadTask.fromJson(o);
                if (t.id != null && !t.id.isEmpty()) TASKS.put(t.id, t);
            }
        } catch (Throwable e) {
            Log.w(TAG, "load tasks failed", e);
        }
    }

    private static void saveLocked() {
        Context c = context();
        if (c == null) return;
        try {
            File dir = new File(c.getFilesDir(), "kino-download");
            if (!dir.exists()) dir.mkdirs();
            JSONArray arr = new JSONArray();
            for (DownloadTask t : TASKS.values()) arr.put(t.toJson());
            File tmp = new File(dir, TASKS_FILE + ".tmp");
            FileOutputStream os = new FileOutputStream(tmp);
            OutputStreamWriter w = new OutputStreamWriter(os, "UTF-8");
            try {
                w.write(arr.toString());
            } finally {
                w.close();
            }
            File target = new File(dir, TASKS_FILE);
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete();
                tmp.renameTo(target);
            }
            lastSave = System.currentTimeMillis();
        } catch (Throwable e) {
            Log.w(TAG, "save tasks failed", e);
        }
    }

    static void saveProgress(DownloadTask t) {
        synchronized (DownloadCore.class) {
            long now = System.currentTimeMillis();
            if (now - lastSave >= 500) saveLocked();
        }
    }

    private static void scheduleLocked() {
        for (final DownloadTask t : new ArrayList<DownloadTask>(TASKS.values())) {
            if (t.state == DownloadTask.QUEUED && !RUNNING.contains(t.id)) {
                RUNNING.add(t.id);
                try {
                    POOL.execute(new Runnable() {
                        public void run() {
                            runTask(t);
                        }
                    });
                } catch (Throwable e) {
                    RUNNING.remove(t.id);
                }
            }
        }
    }

    private static void runTask(final DownloadTask t) {
        int gen;
        synchronized (DownloadCore.class) {
            if (t.state != DownloadTask.QUEUED) {
                RUNNING.remove(t.id);
                return;
            }
            gen = t.generation;
            t.state = DownloadTask.DOWNLOADING;
            t.error = null;
            saveLocked();
        }
        int outcome = runAttempts(t, gen);
        synchronized (DownloadCore.class) {
            RUNNING.remove(t.id);
            if (t.generation != gen || t.cancelFlag) {
                if (t.state == DownloadTask.QUEUED && !t.cancelFlag) scheduleLocked();
                return;
            }
            if (outcome == 1) t.state = DownloadTask.PAUSED;
            else if (outcome == 2) t.state = DownloadTask.FAILED;
            else if (t.state != DownloadTask.DONE) t.state = DownloadTask.FAILED;
            saveLocked();
            if (t.state == DownloadTask.QUEUED) scheduleLocked();
        }
    }

    /** 0 = done, 1 = paused, 2 = failed, 3 = superseded or cancelled. */
    private static int runAttempts(DownloadTask t, int gen) {
        for (int attempt = 0; attempt < 3; attempt++) {
            synchronized (DownloadCore.class) {
                t.error = null;
            }
            try {
                downloadOnce(t);
                return 0;
            } catch (Throwable e) {
                if (t.pauseFlag) return 1;
                if (t.cancelFlag || t.generation != gen) return 3;
                t.error = String.valueOf(e.getMessage());
                log("task " + t.id + " attempt " + attempt + " " + e.getClass().getSimpleName() + ": " + e.getMessage() + trace(e));
                if (e instanceof ContentException) return 2;
                if (e instanceof FatalException) {
                    if (isLocalUrl(t.url)) return waitForLink(t, gen);
                    return 2;
                }
                if (attempt == 2) {
                    if (isLocalUrl(t.url)) return waitForLink(t, gen);
                    return 2;
                }
                try {
                    Thread.sleep(1000L * (attempt + 1));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        return 2;
    }

    /** The link points at a local proxy that lost its key; keep retrying for a while. */
    private static int waitForLink(DownloadTask t, int gen) {
        synchronized (DownloadCore.class) {
            t.state = DownloadTask.WAITING;
            saveLocked();
        }
        for (int i = 0; i < 60; i++) {
            try {
                Thread.sleep(15000L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return 2;
            }
            if (t.pauseFlag) return 1;
            if (t.cancelFlag || t.generation != gen) return 3;
            try {
                downloadOnce(t);
                return 0;
            } catch (Throwable e) {
                if (t.pauseFlag) return 1;
                if (t.cancelFlag || t.generation != gen) return 3;
                t.error = String.valueOf(e.getMessage());
                if (e instanceof ContentException) return 2;
                if (!(e instanceof FatalException)) {
                    log("wait " + t.id + " retry " + i + " " + e.getClass().getSimpleName() + ": " + e.getMessage());
                }
            }
        }
        return 2;
    }

    private static boolean isLocalUrl(String url) {
        if (url == null) return false;
        try {
            String host = new java.net.URL(url).getHost();
            return "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "::1".equals(host);
        } catch (Throwable e) {
            return url.contains("127.0.0.1") || url.contains("localhost");
        }
    }

    /** Called when the player resolves a play request: refresh a matching task's link and resume it. */
    public static void refreshFromPlay(String url, Map<String, String> headers, String title) {
        if (url == null || url.trim().isEmpty()) return;
        Context c = context();
        if (c == null) return;
        boolean any = false;
        synchronized (DownloadCore.class) {
            loadLocked();
            String clean = url.trim();
            String cleanTitle = title == null ? "" : title.trim();
            for (DownloadTask t : TASKS.values()) {
                if (t.state == DownloadTask.DONE || t.state == DownloadTask.PAUSED) continue;
                if (cleanTitle.isEmpty() || !cleanTitle.equals(t.title)) continue;
                if (clean.equals(t.url)) continue;
                t.url = clean;
                if (headers != null) {
                    for (Map.Entry<String, String> h : headers.entrySet()) {
                        if (h.getKey() != null && h.getValue() != null) t.headers.put(h.getKey(), h.getValue());
                    }
                }
                t.error = null;
                t.pauseFlag = false;
                t.cancelFlag = false;
                t.generation++;
                t.state = DownloadTask.QUEUED;
                any = true;
                log("refresh from play " + t.id + " title=" + t.title + " url=" + redact(t.url));
            }
            if (any) {
                saveLocked();
                scheduleLocked();
            }
        }
        if (any) startService(c);
    }

    private static void downloadOnce(final DownloadTask t) throws Exception {
        File dir = taskDir(t);
        if (!dir.exists() && !dir.mkdirs()) throw new ContentException("无法创建下载目录");
        if (t.kind == null) {
            HttpURLConnection c = Http.open(t.url, t.headers, "bytes=0-");
            t.conns.add(c);
            int code = c.getResponseCode();
            log("probe " + t.id + " code=" + code + " len=" + c.getContentLengthLong() + " ct=" + c.getContentType()
                    + " url=" + redact(t.url) + " hdr=" + (t.headers.isEmpty() ? "-" : t.headers.keySet()));
            if (code < 200 || code >= 300) {
                c.disconnect();
                t.conns.remove(c);
                if (code == 403 || code == 404 || code == 410) {
                    throw new FatalException("HTTP " + code + "（下载地址已失效，重播该视频会自动续上）");
                }
                throw new IOException("HTTP " + code);
            }
            InputStream in = new BufferedInputStream(c.getInputStream(), 65536);
            in.mark(1024);
            byte[] peek = new byte[64];
            int n = in.read(peek);
            in.reset();
            if ((n > 0 && startsWith(peek, n, "#EXTM3U")) || isM3u8Url(t.url)) {
                try { in.close(); } catch (Throwable ignored) {}
                c.disconnect();
                t.conns.remove(c);
                t.kind = "hls";
                synchronized (DownloadCore.class) { saveLocked(); }
                Hls.download(t);
                return;
            }
            t.kind = "direct";
            synchronized (DownloadCore.class) { saveLocked(); }
            downloadDirect(t, c, in);
            return;
        }
        if ("hls".equals(t.kind)) {
            Hls.download(t);
            return;
        }
        downloadDirect(t, null, null);
    }

    private static void downloadDirect(DownloadTask t, HttpURLConnection given, InputStream givenStream) throws Exception {
        File dir = taskDir(t);
        File part = new File(dir, "video.part");
        File sf = segFile(t);
        // A parallel-parts download interrupted earlier continues where its parts left off.
        List<Seg> segs = loadSegs(t, part);
        if (segs != null) {
            boolean done = false;
            try {
                done = runSegments(t, part, segs);
            } catch (Throwable e) {
                if (t.pauseFlag || t.cancelFlag) throw e;
                if (e instanceof FatalException || e instanceof ContentException) throw e;
                log("seg fail " + t.id + " " + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
            if (done) return;
            long prefix = segPrefix(segs);
            truncate(part, prefix);
            sf.delete();
            markNoSeg(t);
            log("seg fallback " + t.id + " prefix=" + prefix);
        } else if (sf.isFile()) {
            sf.delete();
        }
        long existing = part.isFile() ? part.length() : 0;
        HttpURLConnection conn = given;
        InputStream stream = givenStream;
        if (conn == null) {
            conn = Http.open(t.url, t.headers, existing > 0 ? "bytes=" + existing + "-" : "bytes=0-");
            t.conns.add(conn);
            int code = conn.getResponseCode();
            log("resume " + t.id + " code=" + code + " existing=" + existing + " len=" + conn.getContentLengthLong()
                    + " url=" + redact(t.url) + " hdr=" + (t.headers.isEmpty() ? "-" : t.headers.keySet()));
            if (existing > 0 && (code == 403 || code == 404 || code == 410)) {
                // Some links reject a Range resume (expired or no range support): retry from the beginning.
                conn.disconnect();
                t.conns.remove(conn);
                existing = 0;
                conn = Http.open(t.url, t.headers, "bytes=0-");
                t.conns.add(conn);
                code = conn.getResponseCode();
                log("restart " + t.id + " code=" + code + " len=" + conn.getContentLengthLong());
            }
            if (code == 416) {
                conn.disconnect();
                t.conns.remove(conn);
                if (t.total > 0 && existing >= t.total) {
                    finish(t, directOutput(t, part));
                    return;
                }
                throw new IOException("HTTP 416");
            }
            if (code == 200) {
                existing = 0;
                long len = conn.getContentLengthLong();
                if (len > 0) t.total = len;
            } else if (code == 206) {
                String cr = conn.getHeaderField("Content-Range");
                if (cr != null) {
                    int slash = cr.lastIndexOf('/');
                    if (slash > 0) {
                        try {
                            long total = Long.parseLong(cr.substring(slash + 1).trim());
                            if (total > 0) t.total = total;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } else {
                conn.disconnect();
                t.conns.remove(conn);
                if (code == 403 || code == 404 || code == 410) {
                    throw new FatalException("HTTP " + code + "（下载地址已失效，重播该视频会自动续上）");
                }
                throw new IOException("HTTP " + code);
            }
            stream = conn.getInputStream();
        } else {
            existing = 0;
            long len = conn.getContentLengthLong();
            if (len > 0) t.total = len;
        }
        // A big fresh file on a server that honours Range: fetch it in parallel parts.
        if (existing == 0 && given != null && !t.segOff && t.total >= SEG_MIN_TOTAL) {
            try { stream.close(); } catch (Throwable ignored) {}
            try { conn.disconnect(); } catch (Throwable ignored) {}
            t.conns.remove(conn);
            boolean ok = false;
            try {
                ok = runSegments(t, part, planSegs(t.total));
            } catch (Throwable e) {
                if (t.pauseFlag || t.cancelFlag) throw e;
                if (e instanceof FatalException || e instanceof ContentException) throw e;
                log("seg fail " + t.id + " " + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
            if (ok) return;
            truncate(part, 0);
            sf.delete();
            markNoSeg(t);
            log("seg fallback " + t.id + " prefix=0");
            conn = Http.open(t.url, t.headers, "bytes=0-");
            t.conns.add(conn);
            int code = conn.getResponseCode();
            if (code != 200 && code != 206) {
                conn.disconnect();
                t.conns.remove(conn);
                if (code == 403 || code == 404 || code == 410) {
                    throw new FatalException("HTTP " + code + "（下载地址已失效，重播该视频会自动续上）");
                }
                throw new IOException("HTTP " + code);
            }
            stream = conn.getInputStream();
        }
        log("direct " + t.id + " existing=" + existing + " total=" + t.total + " given=" + (given != null));
        RandomAccessFile raf = new RandomAccessFile(part, "rw");
        long t0 = System.currentTimeMillis();
        try {
            raf.setLength(existing);
            raf.seek(existing);
            long done = existing;
            byte[] buf = new byte[65536];
            int n;
            long last = 0;
            while ((n = stream.read(buf)) > 0) {
                if (t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
                raf.write(buf, 0, n);
                done += n;
                t.done = done;
                long now = System.currentTimeMillis();
                if (now - last > 500) {
                    last = now;
                    saveProgress(t);
                }
            }
        } finally {
            try { raf.close(); } catch (Throwable ignored) {}
            try { stream.close(); } catch (Throwable ignored) {}
            try { conn.disconnect(); } catch (Throwable ignored) {}
            t.conns.remove(conn);
        }
        log("direct end " + t.id + " done=" + t.done + " total=" + t.total + " speed=" + speedOf(t.done - existing, t0));
        if (t.total > 0 && t.done < t.total) throw new IOException("连接中断");
        File out = directOutput(t, part);
        finish(t, out);
    }

    private static void markNoSeg(DownloadTask t) {
        t.segOff = true;
        synchronized (DownloadCore.class) {
            saveLocked();
        }
    }

    private static String speedOf(long bytes, long since) {
        long ms = Math.max(1L, System.currentTimeMillis() - since);
        return String.format(java.util.Locale.US, "%.2fMB/s", bytes / 1048576.0 / (ms / 1000.0));
    }

    static File segFile(DownloadTask t) {
        return new File(taskDir(t), "segs.json");
    }

    private static List<Seg> planSegs(long total) {
        List<Seg> list = new ArrayList<Seg>();
        long each = total / SEG_PARTS;
        long pos = 0;
        for (int i = 0; i < SEG_PARTS; i++) {
            long end = i == SEG_PARTS - 1 ? total : pos + each;
            list.add(new Seg(pos, end));
            pos = end;
        }
        return list;
    }

    private static List<Seg> loadSegs(DownloadTask t, File part) {
        File f = segFile(t);
        if (!f.isFile() || !part.isFile()) return null;
        try {
            JSONObject o = new JSONObject(readText(f));
            long total = o.optLong("total", -1);
            JSONArray arr = o.optJSONArray("parts");
            if (total <= 0 || arr == null || arr.length() == 0) return null;
            if (part.length() != total) return null;
            List<Seg> list = new ArrayList<Seg>();
            long expect = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.optJSONObject(i);
                if (s == null) return null;
                long a = s.optLong("s", -1);
                long b = s.optLong("e", -1);
                if (a != expect || b <= a || b > total) return null;
                Seg seg = new Seg(a, b);
                long d = s.optLong("d", 0);
                seg.done = Math.max(0, Math.min(d, seg.size()));
                list.add(seg);
                expect = b;
            }
            if (expect != total) return null;
            return list;
        } catch (Throwable e) {
            return null;
        }
    }

    private static void saveSegs(DownloadTask t, long total, List<Seg> segs) {
        try {
            JSONObject o = new JSONObject();
            o.put("total", total);
            JSONArray arr = new JSONArray();
            for (Seg s : segs) {
                JSONObject j = new JSONObject();
                j.put("s", s.start);
                j.put("e", s.end);
                j.put("d", s.done);
                arr.put(j);
            }
            o.put("parts", arr);
            File f = segFile(t);
            File tmp = new File(f.getPath() + ".tmp");
            FileOutputStream os = new FileOutputStream(tmp);
            try {
                os.write(o.toString().getBytes("UTF-8"));
            } finally {
                os.close();
            }
            if (!tmp.renameTo(f)) {
                f.delete();
                tmp.renameTo(f);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Bytes covered contiguously from offset 0: a single stream can resume from there. */
    private static long segPrefix(List<Seg> segs) {
        long p = 0;
        for (Seg s : segs) {
            if (s.start != p) break;
            if (s.done >= s.size()) {
                p = s.end;
                continue;
            }
            p = s.start + s.done;
            break;
        }
        return p;
    }

    private static void truncate(File f, long len) {
        if (!f.isFile()) return;
        try {
            RandomAccessFile raf = new RandomAccessFile(f, "rw");
            try {
                raf.setLength(len);
            } finally {
                raf.close();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Fetch every part over its own connection; true when the file is complete and finished. */
    private static boolean runSegments(final DownloadTask t, final File part, final List<Seg> segs) throws Exception {
        final long total = segs.get(segs.size() - 1).end;
        RandomAccessFile raf = new RandomAccessFile(part, "rw");
        try {
            raf.setLength(total);
        } finally {
            raf.close();
        }
        saveSegs(t, total, segs);
        long startDone = 0;
        for (Seg s : segs) startDone += s.done;
        t.total = total;
        t.done = startDone;
        log("seg start " + t.id + " total=" + total + " parts=" + segs.size() + " done=" + startDone);
        final AtomicBoolean abort = new AtomicBoolean(false);
        final long[] lastSave = new long[]{System.currentTimeMillis()};
        ExecutorService pool = Executors.newFixedThreadPool(segs.size());
        List<Future<Void>> futures = new ArrayList<Future<Void>>();
        try {
            for (final Seg s : segs) {
                futures.add(pool.submit(new Callable<Void>() {
                    public Void call() throws Exception {
                        segWorker(t, part, segs, s, abort, lastSave);
                        return null;
                    }
                }));
            }
            while (true) {
                boolean all = true;
                for (Future<Void> f : futures) {
                    if (!f.isDone()) {
                        all = false;
                        continue;
                    }
                    try {
                        f.get();
                    } catch (ExecutionException ee) {
                        abort.set(true);
                        disconnect(t);
                        Throwable cause = ee.getCause();
                        if (cause instanceof Exception) throw (Exception) cause;
                        throw new IOException(String.valueOf(cause));
                    }
                }
                if (all) break;
                if (t.pauseFlag || t.cancelFlag) {
                    abort.set(true);
                    disconnect(t);
                    throw new IOException("stopped");
                }
                Thread.sleep(100);
            }
        } finally {
            pool.shutdownNow();
            saveSegs(t, total, segs);
        }
        for (Seg s : segs) {
            if (s.done < s.size()) throw new IOException("分片未完成");
        }
        log("seg done " + t.id + " total=" + total + " parts=" + segs.size());
        File out = directOutput(t, part);
        finish(t, out);
        segFile(t).delete();
        return true;
    }

    private static void segWorker(final DownloadTask t, File part, final List<Seg> segs, Seg s,
                                  AtomicBoolean abort, long[] lastSave) throws Exception {
        int attempt = 0;
        while (true) {
            if (abort.get() || t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
            long remaining = s.size() - s.done;
            if (remaining <= 0) return;
            long from = s.start + s.done;
            HttpURLConnection c = null;
            try {
                c = Http.open(t.url, t.headers, "bytes=" + from + "-" + (s.end - 1));
                t.conns.add(c);
                int code = c.getResponseCode();
                if (code == 200) throw new SegUnsupported();
                if (code == 403 || code == 404 || code == 410) {
                    throw new FatalException("HTTP " + code + "（下载地址已失效，重播该视频会自动续上）");
                }
                if (code != 206) throw new IOException("HTTP " + code);
                String cr = c.getHeaderField("Content-Range");
                if (cr != null) {
                    int dash = cr.indexOf('-');
                    if (dash > 0) {
                        String head = cr.substring(0, dash).replace("bytes", "").trim();
                        try {
                            if (Long.parseLong(head) != from) throw new SegUnsupported();
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
                InputStream in = c.getInputStream();
                RandomAccessFile raf = new RandomAccessFile(part, "rw");
                try {
                    raf.seek(from);
                    byte[] buf = new byte[65536];
                    while (s.done < s.size()) {
                        if (abort.get() || t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
                        int want = (int) Math.min(buf.length, s.size() - s.done);
                        int n = in.read(buf, 0, want);
                        if (n < 0) break;
                        raf.write(buf, 0, n);
                        s.done += n;
                        segProgress(t, segs, lastSave);
                    }
                } finally {
                    try { raf.close(); } catch (Throwable ignored) {}
                    try { in.close(); } catch (Throwable ignored) {}
                }
                if (s.done >= s.size()) {
                    segProgress(t, segs, lastSave);
                    return;
                }
                throw new IOException("分片中断");
            } catch (SegUnsupported e) {
                throw e;
            } catch (FatalException e) {
                throw e;
            } catch (Exception e) {
                if (abort.get() || t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
                attempt++;
                log("seg " + t.id + " part " + s.start + " attempt " + attempt + " "
                        + e.getClass().getSimpleName() + ": " + e.getMessage());
                if (attempt >= 4) throw new IOException("分片下载失败: " + e.getMessage());
                try {
                    Thread.sleep(800L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted");
                }
            } finally {
                if (c != null) {
                    try { c.disconnect(); } catch (Throwable ignored) {}
                    t.conns.remove(c);
                }
            }
        }
    }

    private static void segProgress(DownloadTask t, List<Seg> segs, long[] lastSave) {
        long sum = 0;
        for (Seg s : segs) sum += s.done;
        t.done = sum;
        long now = System.currentTimeMillis();
        if (now - lastSave[0] >= 500) {
            lastSave[0] = now;
            saveSegs(t, segs.get(segs.size() - 1).end, segs);
            saveProgress(t);
        }
    }

    static File taskDir(DownloadTask t) {
        return new File(baseDir(), ".parts/" + t.id);
    }

    static File directOutput(DownloadTask t, File part) {
        if (t.path != null) return new File(t.path);
        String title = readableTitle(t.title);
        File out = uniqueFile(baseDir(), sanitize(title) + directExtension(t.url, title));
        if (part.isFile() && !part.equals(out)) {
            if (out.exists()) out.delete();
            part.renameTo(out);
        }
        return out;
    }

    static File hlsOutput(DownloadTask t, boolean fmp4) {
        if (t.path != null) return new File(t.path);
        return uniqueFile(baseDir(), sanitize(readableTitle(t.title)) + (fmp4 ? ".mp4" : ".ts"));
    }

    static void finish(DownloadTask t, File out) {
        synchronized (DownloadCore.class) {
            t.path = out.getAbsolutePath();
            t.total = out.length();
            t.done = out.length();
            t.error = null;
            t.state = DownloadTask.DONE;
            saveLocked();
        }
        log("done " + t.id + " -> " + out.getAbsolutePath() + " bytes=" + out.length());
        try {
            Context c = context();
            if (c != null) MediaScannerConnection.scanFile(c, new String[]{out.getAbsolutePath()}, null, null);
        } catch (Throwable ignored) {
        }
    }

    static File baseDir() {
        Context c = context();
        File base = null;
        try {
            if (c != null) {
                boolean granted = c.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
                if (Build.VERSION.SDK_INT >= 30) {
                    try {
                        if (Environment.isExternalStorageManager()) granted = true;
                    } catch (Throwable ignored) {
                    }
                }
                if (granted) {
                    base = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Kino");
                }
                if (base == null) {
                    File ext = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if (ext != null) base = new File(ext, "Kino");
                }
                if (base == null) base = new File(c.getFilesDir(), "KinoDownloads");
            }
        } catch (Throwable ignored) {
        }
        if (base == null) base = new File("/sdcard/Download/Kino");
        if (!base.exists()) base.mkdirs();
        return base;
    }

    private static File uniqueFile(File base, String name) {
        File f = new File(base, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            f = new File(base, stem + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
        return new File(base, stem + "_" + System.currentTimeMillis() + ext);
    }

    // Keep the persisted title untouched: renewed playback URLs are matched by it.
    private static String readableTitle(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.indexOf('%') >= 0) {
            try {
                String decoded = java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
                if (decoded.indexOf('\uFFFD') < 0) s = decoded;
            } catch (IllegalArgumentException | java.io.UnsupportedEncodingException ignored) {
                // Keep literal percent signs in normal titles.
            }
        }
        if (s.regionMatches(true, 0, "file://", 0, 7)) s = s.substring(s.lastIndexOf('/') + 1);
        return s.trim();
    }

    private static final String MEDIA_EXT = "mp4|mkv|avi|mov|webm|flv|ts|m4v|3gp";

    private static String mediaStem(String s) {
        return s.replaceFirst("(?i)(?:\\.(?:" + MEDIA_EXT + "|m3u8?))+$", "").trim();
    }

    private static String sanitize(String title) {
        String s = mediaStem(title);
        s = s.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", " ");
        s = s.replaceAll("[\\s\\p{Cntrl}]+", " ").trim();
        if (s.length() > 80) s = s.substring(0, 80).trim();
        if (s.isEmpty()) s = "视频";
        return s;
    }

    private static String mediaExtension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) return "";
        String suffix = name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        return suffix.matches(MEDIA_EXT) ? "." + suffix : "";
    }

    private static String directExtension(String url, String title) {
        try {
            String ext = mediaExtension(new java.net.URL(url).getPath());
            if (!ext.isEmpty()) return ext;
        } catch (java.net.MalformedURLException ignored) {
        }
        String ext = mediaExtension(title);
        return ext.isEmpty() ? ".mp4" : ext;
    }

    static boolean isM3u8Url(String url) {
        try {
            String path = new java.net.URL(url).getPath().toLowerCase();
            return path.endsWith(".m3u8") || path.endsWith(".m3u");
        } catch (Throwable e) {
            return url != null && url.toLowerCase().contains(".m3u8");
        }
    }

    private static boolean startsWith(byte[] data, int n, String prefix) {
        byte[] p = prefix.getBytes();
        if (n < p.length) return false;
        for (int i = 0; i < p.length; i++) if (data[i] != p[i]) return false;
        return true;
    }

    public static void pause(String id) {
        synchronized (DownloadCore.class) {
            DownloadTask t = TASKS.get(id);
            if (t == null) return;
            t.generation++;
            t.pauseFlag = true;
            t.state = DownloadTask.PAUSED;
            disconnect(t);
            saveLocked();
        }
    }

    public static void resume(String id) {
        Context c = context();
        synchronized (DownloadCore.class) {
            DownloadTask t = TASKS.get(id);
            if (t == null) return;
            if (t.state != DownloadTask.PAUSED && t.state != DownloadTask.FAILED && t.state != DownloadTask.WAITING) return;
            t.generation++;
            t.pauseFlag = false;
            t.cancelFlag = false;
            t.error = null;
            t.state = DownloadTask.QUEUED;
            saveLocked();
            scheduleLocked();
        }
        if (c != null) startService(c);
    }

    public static void cancel(String id) {
        synchronized (DownloadCore.class) {
            DownloadTask t = TASKS.get(id);
            if (t == null) return;
            t.generation++;
            t.cancelFlag = true;
            disconnect(t);
            TASKS.remove(id);
            saveLocked();
        }
        deleteTree(new File(baseDir(), ".parts/" + id));
    }

    public static void remove(String id) {
        DownloadTask t;
        synchronized (DownloadCore.class) {
            t = TASKS.get(id);
            if (t == null) return;
            t.generation++;
            t.cancelFlag = true;
            disconnect(t);
            TASKS.remove(id);
            saveLocked();
        }
        deleteTree(new File(baseDir(), ".parts/" + id));
        if (t.path != null) {
            try { new File(t.path).delete(); } catch (Throwable ignored) {}
        }
    }

    public static void pauseAll() {
        synchronized (DownloadCore.class) {
            for (DownloadTask t : TASKS.values()) {
                if (t.state == DownloadTask.DOWNLOADING || t.state == DownloadTask.QUEUED || t.state == DownloadTask.WAITING) {
                    t.generation++;
                    t.pauseFlag = true;
                    t.state = DownloadTask.PAUSED;
                    disconnect(t);
                }
            }
            saveLocked();
        }
    }

    public static void resumeAll() {
        Context c = context();
        synchronized (DownloadCore.class) {
            for (DownloadTask t : TASKS.values()) {
                if (t.state == DownloadTask.PAUSED || t.state == DownloadTask.FAILED) {
                    t.generation++;
                    t.pauseFlag = false;
                    t.cancelFlag = false;
                    t.error = null;
                    t.state = DownloadTask.QUEUED;
                }
            }
            saveLocked();
            scheduleLocked();
        }
        if (c != null) startService(c);
    }

    private static void disconnect(DownloadTask t) {
        List<HttpURLConnection> list;
        synchronized (t.conns) {
            list = new ArrayList<HttpURLConnection>(t.conns);
        }
        for (HttpURLConnection c : list) {
            try { c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    static List<DownloadTask> listTasks() {
        synchronized (DownloadCore.class) {
            loadLocked();
            List<DownloadTask> list = new ArrayList<DownloadTask>(TASKS.values());
            Collections.sort(list, new Comparator<DownloadTask>() {
                public int compare(DownloadTask a, DownloadTask b) {
                    return Long.compare(b.created, a.created);
                }
            });
            return list;
        }
    }

    public static boolean hasActive() {
        synchronized (DownloadCore.class) {
            loadLocked();
            for (DownloadTask t : TASKS.values()) {
                if (t.state == DownloadTask.QUEUED || t.state == DownloadTask.DOWNLOADING || t.state == DownloadTask.WAITING) return true;
            }
            return false;
        }
    }

    private static void ensureSummaryTicker() {
        if (summaryStarted) return;
        synchronized (DownloadCore.class) {
            if (summaryStarted) return;
            summaryStarted = true;
        }
        SUMMARY_HANDLER.postDelayed(SUMMARY_TICK, 500L);
    }

    /** Live summary for the settings screen: reading the Compose state makes the row recompose. */
    public static String summaryLive() {
        ensureSummaryTicker();
        Object value = SUMMARY_STATE.getValue();
        return value == null ? "" : (String) value;
    }

    public static String summaryShort() {
        synchronized (DownloadCore.class) {
            loadLocked();
            int active = 0;
            int paused = 0;
            int done = 0;
            int failed = 0;
            int waiting = 0;
            long pct = 0;
            for (DownloadTask t : TASKS.values()) {
                if (t.state == DownloadTask.QUEUED || t.state == DownloadTask.DOWNLOADING) {
                    active++;
                    pct += t.percent();
                } else if (t.state == DownloadTask.PAUSED) paused++;
                else if (t.state == DownloadTask.DONE) done++;
                else if (t.state == DownloadTask.WAITING) waiting++;
                else failed++;
            }
            if (active > 0) return "正在下载 " + active + " 个 · " + (pct / active) + "%";
            if (waiting > 0) return "等待链接 " + waiting + " 个（重播该视频会自动接上）";
            if (paused > 0) return "已暂停 " + paused + " 个";
            if (failed > 0) return "有 " + failed + " 个任务失败";
            if (done > 0) return "已完成 " + done + " 个";
            return "没有下载任务";
        }
    }

    public static void openManager() {
        Context c = context();
        if (c == null) return;
        try {
            Intent i = new Intent();
            i.setClassName(c.getPackageName(), "com.github.tvbox.osc.mobile.ext.download.DownloadActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable e) {
            Log.w(TAG, "openManager failed", e);
            try {
                Toast.makeText(c, "下载管理需要先安装 1.6.1 本体", Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
            }
        }
    }

    static boolean playLocal(Context c, DownloadTask t) {
        if (c == null || t == null || t.path == null) return false;
        File f = new File(t.path);
        if (!f.isFile()) return false;
        String mime = f.getName().endsWith(".ts") ? "video/mp2t" : "video/mp4";
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, f.getName());
            v.put(MediaStore.Video.Media.MIME_TYPE, mime);
            v.put(MediaStore.Video.Media.DATA, f.getAbsolutePath());
            Uri uri = c.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
            if (uri != null) {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, mime);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            try {
                Class.forName("android.os.StrictMode").getMethod("disableDeathOnFileUriExposure").invoke(null);
            } catch (Throwable ignored) {
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.fromFile(f), mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Route local files to Kino's own parser, not the configured sharing site. */
    static String pushContent(String title, File f) {
        if (f == null) return null;
        String name = safePushName(mediaStem(readableTitle(title)));
        if (name.isEmpty()) name = safePushName(mediaStem(readableTitle(f.getName())));
        if (name.isEmpty()) name = "本地视频";
        // Kino selects push_fallback for marked push:// requests and removes
        // the empty header block before playback. Never decode the actual path.
        return "push://" + Uri.encode(name + "$" + Uri.fromFile(f) + "@Headers=%7B%7D@");
    }

    static String safePushName(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '$' || c == '#' || c == '\n' || c == '\r' || c == '\t'
                    || Character.isISOControl(c)) {
                c = ' ';
            }
            b.append(c);
        }
        return b.toString().trim().replaceAll(" {2,}", " ").replace("://", "：//");
    }

    static void log(String msg) {
        try {
            Context c = context();
            File dir = c != null ? baseDir() : new File("/sdcard/Download/Kino");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, ".debug.log");
            if (f.length() > 200000) f.delete();
            FileOutputStream os = new FileOutputStream(f, true);
            try {
                os.write((new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                        + " " + msg + "\n").getBytes("UTF-8"));
            } finally {
                os.close();
            }
        } catch (Throwable ignored) {
        }
    }

    static String redact(String url) {
        if (url == null) return "null";
        int q = url.indexOf('?');
        if (q < 0) return url;
        StringBuilder sb = new StringBuilder(url.substring(0, q)).append('?');
        String[] parts = url.substring(q + 1).split("&");
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (i > 0) sb.append('&');
            sb.append(eq >= 0 ? parts[i].substring(0, eq) : parts[i]).append("=*");
        }
        return sb.toString();
    }

    private static String trace(Throwable e) {
        StringBuilder sb = new StringBuilder();
        StackTraceElement[] st = e.getStackTrace();
        int n = Math.min(st.length, 6);
        for (int i = 0; i < n; i++) sb.append(" | ").append(st[i].toString());
        return sb.toString();
    }

    static String readText(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[(int) f.length()];
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            return new String(buf, 0, off, "UTF-8");
        } finally {
            in.close();
        }
    }
}
