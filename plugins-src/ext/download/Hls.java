package com.github.tvbox.osc.mobile.ext.download;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** HLS (m3u8) downloader: variants, segments, AES-128, merge to a local file. */
final class Hls {
    private static final class Seg {
        String url;
        long seq;
        String keyMethod = "NONE";
        String keyUri;
        byte[] iv;
    }

    private static final class Playlist {
        final List<Seg> segs = new ArrayList<Seg>();
        String mapUri;
        boolean endlist;
        long mediaSeq;
    }

    private Hls() {}

    static void download(final DownloadTask t) throws Exception {
        String base = t.url;
        String text = Http.text(base, t.headers);
        String variant = pickVariant(base, text);
        if (variant != null) {
            base = variant;
            text = Http.text(base, t.headers);
        }
        Playlist p = parse(base, text);
        if (p.segs.isEmpty()) throw new DownloadCore.ContentException("播放列表为空");
        if (!p.endlist) throw new DownloadCore.ContentException("直播流不支持下载");

        File dir = new File(DownloadCore.taskDir(t), "hls");
        if (!dir.exists() && !dir.mkdirs()) throw new DownloadCore.ContentException("无法创建下载目录");

        File mapFile = null;
        if (p.mapUri != null) {
            mapFile = new File(dir, "map.init");
            if (!mapFile.isFile() || mapFile.length() == 0) {
                fetchToFile(t, p.mapUri, mapFile);
            }
        }

        int n = p.segs.size();
        t.segTotal = n;
        int existing = 0;
        for (int i = 0; i < n; i++) {
            File f = new File(dir, String.format(Locale.US, "%05d.seg", i));
            if (f.isFile() && f.length() > 0) existing++;
        }
        t.segDone = existing;
        t.total = n;
        t.done = existing;
        DownloadCore.saveProgress(t);

        final Map<String, byte[]> keys = new HashMap<String, byte[]>();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Void>> futures = new ArrayList<Future<Void>>();
        try {
            for (int i = 0; i < n; i++) {
                final int idx = i;
                futures.add(pool.submit(new Callable<Void>() {
                    public Void call() throws Exception {
                        downloadSegment(t, p, idx, dir);
                        return null;
                    }
                }));
            }
            for (Future<Void> f : futures) {
                try {
                    f.get();
                } catch (java.util.concurrent.ExecutionException ee) {
                    Throwable cause = ee.getCause();
                    if (cause instanceof Exception) throw (Exception) cause;
                    throw new IOException(String.valueOf(cause));
                }
            }
        } finally {
            pool.shutdownNow();
        }
        if (t.pauseFlag || t.cancelFlag) throw new IOException("stopped");

        File out = DownloadCore.hlsOutput(t, p.mapUri != null);
        File tmp = new File(out.getPath() + ".merge");
        FileOutputStream os = new FileOutputStream(tmp);
        try {
            if (mapFile != null) copyFile(mapFile, os);
            for (int i = 0; i < n; i++) {
                File f = new File(dir, String.format(Locale.US, "%05d.seg", i));
                byte[] data = readFile(f);
                Seg s = p.segs.get(i);
                if (s.keyUri != null && !"NONE".equalsIgnoreCase(s.keyMethod)) {
                    if (!"AES-128".equalsIgnoreCase(s.keyMethod)) {
                        throw new DownloadCore.ContentException("不支持的加密方式: " + s.keyMethod);
                    }
                    byte[] key = keys.get(s.keyUri);
                    if (key == null) {
                        key = Http.bytes(s.keyUri, t.headers, 1024);
                        if (key.length != 16) throw new DownloadCore.ContentException("密钥长度异常");
                        keys.put(s.keyUri, key);
                    }
                    byte[] iv = s.iv != null ? s.iv : ivFromSeq(s.seq);
                    Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
                    cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
                    data = cipher.doFinal(data);
                }
                os.write(data);
            }
        } finally {
            os.close();
        }
        if (!tmp.renameTo(out)) throw new DownloadCore.ContentException("无法写入 " + out.getName());
        DownloadCore.finish(t, out);
    }

    private static void downloadSegment(final DownloadTask t, Playlist p, int idx, File dir) throws Exception {
        File target = new File(dir, String.format(Locale.US, "%05d.seg", idx));
        if (target.isFile() && target.length() > 0) return;
        Seg s = p.segs.get(idx);
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
            try {
                HttpURLConnection c = Http.open(s.url, t.headers, null);
                t.conns.add(c);
                try {
                    int code = c.getResponseCode();
                    if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
                    File tmp = new File(target.getPath() + ".part");
                    InputStream in = c.getInputStream();
                    FileOutputStream out = new FileOutputStream(tmp);
                    try {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            if (t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
                            out.write(buf, 0, n);
                        }
                    } finally {
                        try { out.close(); } catch (Throwable ignored) {}
                        try { in.close(); } catch (Throwable ignored) {}
                    }
                    if (tmp.length() == 0) throw new IOException("空分片");
                    if (!tmp.renameTo(target)) throw new IOException("分片写入失败");
                    synchronized (DownloadCore.class) {
                        t.segDone++;
                        t.done = t.segDone;
                    }
                    DownloadCore.saveProgress(t);
                    return;
                } finally {
                    try { c.disconnect(); } catch (Throwable ignored) {}
                    t.conns.remove(c);
                }
            } catch (Exception e) {
                last = e;
                if (t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
                try { Thread.sleep(800L * (attempt + 1)); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted");
                }
            }
        }
        throw new IOException("分片下载失败: " + (last == null ? "unknown" : last.getMessage()));
    }

    private static void fetchToFile(DownloadTask t, String url, File target) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                HttpURLConnection c = Http.open(url, t.headers, null);
                t.conns.add(c);
                try {
                    int code = c.getResponseCode();
                    if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
                    InputStream in = c.getInputStream();
                    File tmp = new File(target.getPath() + ".part");
                    FileOutputStream out = new FileOutputStream(tmp);
                    try {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            if (t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
                            out.write(buf, 0, n);
                        }
                    } finally {
                        try { out.close(); } catch (Throwable ignored) {}
                        try { in.close(); } catch (Throwable ignored) {}
                    }
                    if (!tmp.renameTo(target)) throw new IOException("写入失败");
                    return;
                } finally {
                    try { c.disconnect(); } catch (Throwable ignored) {}
                    t.conns.remove(c);
                }
            } catch (Exception e) {
                last = e;
                if (t.pauseFlag || t.cancelFlag) throw new IOException("stopped");
            }
        }
        throw new IOException("初始化分片下载失败: " + (last == null ? "unknown" : last.getMessage()));
    }

    private static String pickVariant(String base, String text) {
        String best = null;
        long bestBandwidth = -1;
        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (!line.startsWith("#EXT-X-STREAM-INF")) continue;
            long bw = 0;
            String attrs = line.substring(line.indexOf(':') + 1);
            for (String part : splitAttrs(attrs)) {
                int eq = part.indexOf('=');
                if (eq > 0 && "BANDWIDTH".equals(part.substring(0, eq).trim())) {
                    try { bw = Long.parseLong(part.substring(eq + 1).trim()); } catch (Throwable ignored) {}
                }
            }
            for (int j = i + 1; j < lines.length; j++) {
                String cand = lines[j].trim();
                if (cand.isEmpty() || cand.startsWith("#")) continue;
                if (bw > bestBandwidth) {
                    bestBandwidth = bw;
                    best = resolve(base, cand);
                }
                break;
            }
        }
        return best;
    }

    private static Playlist parse(String base, String text) throws Exception {
        Playlist p = new Playlist();
        String keyMethod = "NONE";
        String keyUri = null;
        byte[] keyIv = null;
        boolean hasSeq = false;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                p.mediaSeq = Long.parseLong(line.substring(line.indexOf(':') + 1).trim());
                hasSeq = true;
                continue;
            }
            if (line.startsWith("#EXT-X-ENDLIST")) {
                p.endlist = true;
                continue;
            }
            if (line.startsWith("#EXT-X-KEY:")) {
                Map<String, String> a = attrs(line.substring(line.indexOf(':') + 1));
                keyMethod = a.containsKey("METHOD") ? a.get("METHOD") : "NONE";
                keyUri = a.containsKey("URI") ? resolve(base, a.get("URI")) : null;
                keyIv = a.containsKey("IV") ? parseIv(a.get("IV")) : null;
                continue;
            }
            if (line.startsWith("#EXT-X-MAP:")) {
                Map<String, String> a = attrs(line.substring(line.indexOf(':') + 1));
                if (a.containsKey("URI")) p.mapUri = resolve(base, a.get("URI"));
                continue;
            }
            if (line.startsWith("#")) continue;
            Seg s = new Seg();
            s.url = resolve(base, line);
            s.seq = p.mediaSeq + p.segs.size();
            s.keyMethod = keyMethod;
            s.keyUri = keyUri;
            s.iv = keyIv;
            p.segs.add(s);
        }
        if (!hasSeq) p.mediaSeq = 0;
        return p;
    }

    private static Map<String, String> attrs(String text) {
        Map<String, String> out = new HashMap<String, String>();
        for (String part : splitAttrs(text)) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String k = part.substring(0, eq).trim();
            String v = part.substring(eq + 1).trim();
            if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
                v = v.substring(1, v.length() - 1);
            }
            out.put(k, v);
        }
        return out;
    }

    /** Split on commas that are outside quotes. */
    private static List<String> splitAttrs(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '"') quoted = !quoted;
            if (ch == ',' && !quoted) {
                out.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        if (sb.length() > 0) out.add(sb.toString());
        return out;
    }

    private static byte[] parseIv(String value) {
        String v = value.trim();
        if (v.startsWith("0x") || v.startsWith("0X")) v = v.substring(2);
        while (v.length() < 32) v = "0" + v;
        byte[] out = new byte[16];
        for (int i = 0; i < 16; i++) {
            out[i] = (byte) Integer.parseInt(v.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static byte[] ivFromSeq(long seq) {
        byte[] out = new byte[16];
        for (int i = 15; i >= 8; i--) {
            out[i] = (byte) (seq & 0xff);
            seq >>= 8;
        }
        return out;
    }

    private static String resolve(String base, String ref) {
        try {
            return new java.net.URL(new java.net.URL(base), ref).toString();
        } catch (Throwable e) {
            return ref;
        }
    }

    private static byte[] readFile(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void copyFile(File f, FileOutputStream os) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } finally {
            in.close();
        }
    }
}
