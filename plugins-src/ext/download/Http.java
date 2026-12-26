package com.github.tvbox.osc.mobile.ext.download;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/** Tiny HTTP helper: manual redirects, caller headers, identity encoding. */
final class Http {
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private Http() {}

    static HttpURLConnection open(String url, Map<String, String> headers, String range) throws IOException {
        String current = url;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("Accept-Encoding", "identity");
            boolean hasUa = false;
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    String k = e.getKey();
                    String v = e.getValue();
                    if (k == null || v == null || k.isEmpty()) continue;
                    if ("User-Agent".equalsIgnoreCase(k)) hasUa = true;
                    if ("Range".equalsIgnoreCase(k) || "Accept-Encoding".equalsIgnoreCase(k)) continue;
                    c.setRequestProperty(k, v);
                }
            }
            if (!hasUa) c.setRequestProperty("User-Agent", UA);
            if (range != null) c.setRequestProperty("Range", range);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = c.getHeaderField("Location");
                c.disconnect();
                if (location == null) throw new IOException("重定向缺少地址");
                current = new URL(new URL(current), location).toString();
                continue;
            }
            return c;
        }
        throw new IOException("重定向过多");
    }

    static byte[] bytes(String url, Map<String, String> headers, int limit) throws IOException {
        HttpURLConnection c = open(url, headers, null);
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            InputStream in = c.getInputStream();
            try {
                return read(in, limit);
            } finally {
                in.close();
            }
        } finally {
            c.disconnect();
        }
    }

    static String text(String url, Map<String, String> headers) throws IOException {
        String s = new String(bytes(url, headers, 8 * 1024 * 1024), "UTF-8");
        if (!s.isEmpty() && s.charAt(0) == 0xFEFF) s = s.substring(1);
        return s;
    }

    private static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > limit) throw new IOException("内容过大");
        }
        return out.toByteArray();
    }
}
