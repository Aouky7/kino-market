package com.koreplay.player.mpv;

import java.util.Map;

/** MPV-only settings. Neither the display policy nor the P7 mode comes from Media3. */
final class MpvDolbyVision {
    static final int AUTO = 1, DIRECT = 2;
    static final int DV_DIRECT = 1, VIDEO_DIRECT = 2, HDR10_PLUS = 4;

    static final class Screen {
        static final Screen UNKNOWN = new Screen(false, false, 0);
        final boolean dolbyVision, hdr10Plus;
        final int peak;

        Screen(boolean dolbyVision, boolean hdr10Plus, float nits) {
            this.dolbyVision = dolbyVision;
            this.hdr10Plus = hdr10Plus;
            peak = nits > 0 && nits <= 10000 ? Math.round(nits) : 0;
        }
    }

    private MpvDolbyVision() {}

    static boolean wantsDirect(int output, int decoder, boolean displaySupportsDv) {
        return (decoder == 0 || decoder == 1)
                && (output == DIRECT || (output == AUTO && displaySupportsDv));
    }

    static boolean useDirect(int output, int decoder, boolean displaySupportsDv, boolean overlayReady) {
        return overlayReady && wantsDirect(output, decoder, displaySupportsDv);
    }

    /** The factory asks what needs an overlay; startup checks again with the actual surfaces. */
    static int routes(int output, int decoder, int videoOutput, int profile7, int hdr10Plus,
                      Screen screen, boolean overlayReady) {
        if (!overlayReady || (decoder != 0 && decoder != 1)) return 0;
        int routes = useDirect(output, decoder, screen.dolbyVision, overlayReady) ? DV_DIRECT : 0;
        if (videoOutput == 1) {
            routes |= VIDEO_DIRECT;
            // The demuxer requires default MediaCodec selection and a PQ base-layer route.
            // It checks decoder capabilities, metadata, stream layout and seekability itself.
            if (hdr10Plus == 1 && decoder == 0 && profile7 == 3 && output != DIRECT
                    && screen.hdr10Plus && !screen.dolbyVision) routes |= HDR10_PLUS;
        }
        return routes;
    }

    static String audioDecoder(int mode) {
        switch (mode) {
            case 1: return "hardware";
            case 2: return "software";
            case 3: return "ffmpeg";
            default: return "auto";
        }
    }

    static String profile7(int mode) {
        switch (mode) {
            case 1: return "auto";
            case 2: return "p81";
            case 3: return "hdr10";
            default: return "preserve";
        }
    }

    static String hwdec(int decoder, boolean direct) {
        if (decoder == 2) return "no";
        // In this fork 'auto' probes mediacodec-copy, which cannot use a direct Surface.
        return decoder == 1 || direct ? "mediacodec" : "auto";
    }

    static String trackInfo(String sourceProfile, String profile) {
        String source = sourceProfile.isEmpty() ? profile : sourceProfile;
        if (source.isEmpty()) return "";
        String info = "；杜比视界片源：P" + source;
        if (!profile.isEmpty() && !profile.equals(source)) info += " → P" + profile;
        return info;
    }

    static String outputInfo(String gpuContext, String fallback, String conversion) {
        String info = "";
        if ("androidvk".equals(gpuContext)) info += "；Vulkan";
        if ("android".equals(gpuContext)) info += "；OpenGL ES";
        if (!fallback.isEmpty()) info += "；P5 回退：" + fallback;
        if ("yes".equals(conversion)) info += "；轨道已启用 HDR10+ 合成";
        return info;
    }

    /** Describes the decoded source only; output display mode is a separate question. */
    static String videoInfo(Map<String, String> values) {
        if (values == null) return "";
        boolean present = false;
        for (String value : values.values()) {
            if (value != null && !value.isEmpty()) {
                present = true;
                break;
            }
        }
        if (!present) return "";
        return "像素格式：" + value(values, "video-params/pixelformat")
                + "；色域：" + value(values, "video-params/primaries")
                + "；传递函数：" + value(values, "video-params/gamma")
                + "；色彩矩阵：" + value(values, "video-params/colormatrix")
                + "；色阶：" + value(values, "video-params/colorlevels")
                + "；片源信号峰值：" + value(values, "video-params/sig-peak")
                + "；帧率：" + value(values, "container-fps");
    }

    private static String value(Map<String, String> values, String name) {
        String value = values.get(name);
        return value == null || value.isEmpty() ? "未知" : value;
    }
}
