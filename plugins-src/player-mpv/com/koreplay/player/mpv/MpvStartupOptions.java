package com.koreplay.player.mpv;

import com.github.tvbox.osc.player.VodBufferMode;

import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;

/** Apply network defaults before mpv.conf, leaving cache=auto and explicit user choices intact. */
final class MpvStartupOptions {
    private MpvStartupOptions() {}

    static void apply(int mode, byte[] config, BiConsumer<String, String> option) {
        applyBufferMode(mode, option);
        if (config == null) return;
        for (String raw : new String(config, StandardCharsets.UTF_8).split("\r?\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String name = line.substring(0, eq).trim();
            String value = line.substring(eq + 1).trim();
            if (name.isEmpty() || value.isEmpty()) continue;
            option.accept(name, value);
        }
    }

    private static void applyBufferMode(int mode, BiConsumer<String, String> option) {
        if (mode != VodBufferMode.FAST && mode != VodBufferMode.SMOOTH) return;
        boolean fast = mode == VodBufferMode.FAST;
        option.accept("cache-secs", fast ? "20" : "180");
        option.accept("demuxer-max-bytes", fast ? "32MiB" : "160MiB");
        option.accept("cache-pause-initial", fast ? "no" : "yes");
        option.accept("cache-pause-wait", fast ? "0.5" : "3");
    }
}
