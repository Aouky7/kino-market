package com.koreplay.player.mpv;

/** MPV-only settings. Neither the display policy nor the P7 mode comes from Media3. */
final class MpvDolbyVision {
    static final int AUTO = 1, DIRECT = 2;

    private MpvDolbyVision() {}

    static boolean wantsDirect(int output, int decoder, boolean displaySupportsDv) {
        return (decoder == 0 || decoder == 1)
                && (output == DIRECT || (output == AUTO && displaySupportsDv));
    }

    static boolean useDirect(int output, int decoder, boolean displaySupportsDv, boolean overlayReady) {
        return overlayReady && wantsDirect(output, decoder, displaySupportsDv);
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
}
