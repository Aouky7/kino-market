package com.github.tvbox.osc.mobile.ext.download;

import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;

/** One queued download and its persisted state. */
final class DownloadTask {
    static final int QUEUED = 0;
    static final int DOWNLOADING = 1;
    static final int PAUSED = 2;
    static final int DONE = 3;
    static final int FAILED = 4;
    static final int WAITING = 5;

    String id = "";
    String title = "";
    String url = "";
    String kind;
    String error;
    String path;
    Map<String, String> headers = new LinkedHashMap<String, String>();
    int state = QUEUED;
    long total = -1;
    long done = 0;
    long created = System.currentTimeMillis();
    int segTotal = 0;
    int segDone = 0;
    /** Set once the parallel-parts attempt failed for this task: stay on one connection. */
    boolean segOff;

    volatile boolean pauseFlag;
    volatile boolean cancelFlag;
    volatile int generation;
    final List<HttpURLConnection> conns = Collections.synchronizedList(new ArrayList<HttpURLConnection>());

    DownloadTask() {}

    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("title", title);
            o.put("url", url);
            if (kind != null) o.put("kind", kind);
            if (error != null) o.put("error", error);
            if (path != null) o.put("path", path);
            JSONObject h = new JSONObject();
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) h.put(e.getKey(), e.getValue());
            }
            o.put("headers", h);
            o.put("state", state == DOWNLOADING ? QUEUED : state);
            o.put("total", total);
            o.put("done", done);
            o.put("created", created);
            o.put("segTotal", segTotal);
            o.put("segDone", segDone);
            o.put("segOff", segOff);
        } catch (Throwable ignored) {
        }
        return o;
    }

    static DownloadTask fromJson(JSONObject o) {
        DownloadTask t = new DownloadTask();
        t.id = o.optString("id", "");
        t.title = o.optString("title", "视频");
        t.url = o.optString("url", "");
        t.kind = o.has("kind") && !o.isNull("kind") ? o.optString("kind", null) : null;
        t.error = o.has("error") && !o.isNull("error") ? o.optString("error", null) : null;
        t.path = o.has("path") && !o.isNull("path") ? o.optString("path", null) : null;
        JSONObject h = o.optJSONObject("headers");
        if (h != null) {
            Iterator<String> it = h.keys();
            while (it.hasNext()) {
                String k = it.next();
                t.headers.put(k, h.optString(k, ""));
            }
        }
        t.state = o.optInt("state", QUEUED);
        if (t.state == DOWNLOADING) t.state = QUEUED;
        t.total = o.optLong("total", -1);
        t.done = o.optLong("done", 0);
        t.created = o.optLong("created", System.currentTimeMillis());
        t.segTotal = o.optInt("segTotal", 0);
        t.segDone = o.optInt("segDone", 0);
        t.segOff = o.optBoolean("segOff", false);
        return t;
    }

    String stateLabel() {
        switch (state) {
            case QUEUED: return "排队中";
            case DOWNLOADING: return "下载中";
            case PAUSED: return "已暂停";
            case DONE: return "已完成";
            case WAITING: return "等待链接";
            default: return "失败";
        }
    }

    int percent() {
        if (state == DONE) return 100;
        if (segTotal > 0) return Math.min(100, (int) (segDone * 100L / segTotal));
        if (total > 0) return (int) Math.min(100, done * 100L / total);
        return 0;
    }

    String line() {
        StringBuilder sb = new StringBuilder();
        sb.append(title == null || title.isEmpty() ? "视频" : title);
        sb.append("  [").append(stateLabel());
        if (state == DOWNLOADING || state == PAUSED || state == QUEUED || state == WAITING) {
            sb.append(' ').append(percent()).append('%');
        }
        sb.append(']');
        if (state == FAILED && error != null && !error.isEmpty()) {
            sb.append("\n").append(error);
        }
        return sb.toString();
    }
}
