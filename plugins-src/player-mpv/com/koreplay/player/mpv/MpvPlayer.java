package com.koreplay.player.mpv;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;

import com.github.tvbox.osc.player.TrackInfo;
import com.github.tvbox.osc.player.TrackInfoBean;
import com.github.tvbox.osc.player.VodBufferMode;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import is.xyz.mpv.MPVLib;
import xyz.doikki.videoplayer.player.AbstractPlayer;
import xyz.doikki.videoplayer.render.RenderViewFactory;

/** Doikki adapter for the process-wide, single-session MPV runtime. */
public final class MpvPlayer extends AbstractPlayer {
    private static final String TAG = "KoreMPV";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Handler WORK;
    // All native ownership and calls live on WORK, including calls from different players.
    private static Session active;
    private static Request pending;
    private static long nextSession;
    static {
        HandlerThread thread = new HandlerThread("KoreMPV");
        thread.start();
        WORK = new Handler(thread.getLooper());
    }

    private final Context context;
    private final AtomicLong lifecycle = new AtomicLong();
    private volatile Object callbackToken;
    private volatile boolean released;
    private volatile long positionMs;
    private volatile long durationMs;
    private volatile long tcpSpeed;
    private volatile int bufferedPercent;
    private volatile float speed = 1f;
    private volatile boolean playing;
    private volatile boolean seekable;
    private volatile TrackSnapshot tracks = TrackSnapshot.EMPTY;
    private volatile TracksListener tracksListener;
    private volatile DecoderSnapshot decoder = DecoderSnapshot.EMPTY;
    private final AtomicLong mediaVersion = new AtomicLong();
    private volatile SubtitleStatus subtitleStatus = SubtitleStatus.EMPTY;
    private volatile AudioSnapshot audio = AudioSnapshot.EMPTY;
    private static final String DECODER_PREFS = "kore_mpv_decoder";
    private static final String VIDEO_MODE = "video_mode";
    private static final String RENDERER_MODE = "renderer_mode";
    private static final String DV_OUTPUT = "dv_output";
    private static final String DV_PROFILE7 = "dv_profile7";
    private static final String DV_HDR10PLUS = "dv_hdr10plus";
    private static final String VIDEO_DIRECT = "video_direct";
    private static final String AUDIO_MODE = "audio_mode";

    private static int dvPreference(Context context, String key) {
        try {
            return context.getSharedPreferences(DECODER_PREFS, Context.MODE_PRIVATE).getInt(key, 0);
        } catch (ClassCastException invalidPreference) { return 0; }
    }

    /** Optional UI bridge: never replace the normal factory unless this MPV session opts in. */
    public static RenderViewFactory dolbyVisionRenderFactory(Context context, Display display) {
        int routes = MpvDolbyVision.routes(dvPreference(context, DV_OUTPUT), getVideoDecodeMode(context),
                dvPreference(context, VIDEO_DIRECT), dvPreference(context, DV_PROFILE7),
                dvPreference(context, DV_HDR10PLUS), MpvDolbyVisionView.screen(display), true);
        return routes != 0 ? new MpvDolbyVisionView.Factory() : null;
    }

    /** Older UI and MPV plugins can still use the original factory and preference ranges. */
    public static int getAudioDecodeMode(Context context) {
        int mode = dvPreference(context, AUDIO_MODE);
        return mode >= 0 && mode <= 3 ? mode : 0;
    }

    public static int getVideoDecodeMode(Context context) {
        try {
            int mode = context.getSharedPreferences(DECODER_PREFS, Context.MODE_PRIVATE).getInt(VIDEO_MODE, 0);
            return mode >= 0 && mode <= 2 ? mode : 0;
        } catch (ClassCastException invalidPreference) { return 0; }
    }

    public static void setVideoDecodeMode(Context context, int mode) {
        if (mode < 0 || mode > 2) throw new IllegalArgumentException("MPV decode mode must be 0..2");
        context.getSharedPreferences(DECODER_PREFS, Context.MODE_PRIVATE).edit().putInt(VIDEO_MODE, mode).apply();
    }

    /** 0 = gpu, 1 = gpu-next (OpenGL ES), 2 = gpu-next (prefer Vulkan). */
    public static int getRendererMode(Context context) {
        try {
            int mode = context.getSharedPreferences(DECODER_PREFS, Context.MODE_PRIVATE).getInt(RENDERER_MODE, 0);
            return mode >= 0 && mode <= 2 ? mode : 0;
        } catch (ClassCastException invalidPreference) { return 0; }
    }

    public static void setRendererMode(Context context, int mode) {
        if (mode < 0 || mode > 2) throw new IllegalArgumentException("MPV renderer mode must be 0..2");
        context.getSharedPreferences(DECODER_PREFS, Context.MODE_PRIVATE).edit().putInt(RENDERER_MODE, mode).apply();
    }

    /** UI getters only read immutable snapshots; native queries stay on WORK. */
    public String getDecoderInfo() { return currentDecoder().info(); }
    public String getHwdecCurrent() { return currentDecoder().hwdec; }
    public String getVideoDecoder() { return currentDecoder().videoDecoder; }
    public String getVideoOutput() { return currentDecoder().videoOutput; }
    public String getVideoInfo() { return currentDecoder().videoInfo(); }

    // These fields are used only on WORK.
    private Surface surface;
    private Surface osdSurface;
    private final MpvDolbyVision.Screen windowScreen;
    private MpvDolbyVision.Screen screen;
    private String osdSize;
    private String source;
    private String headerFields = "";
    private String sourceError;
    private boolean playWhenReady = true;
    private boolean looping;
    private float volume = 100f;
    private long pendingSeek = -1;
    private String subtitlePath = "";
    private long subtitleDelay;
    private boolean subtitleEnabled = true;
    private SubtitleStyle subtitleStyle;
    private String subtitleFont = "";
    private float subtitleViewportLeft, subtitleViewportTop, subtitleViewportRight = 1f, subtitleViewportBottom = 1f;
    private long audioDelay, audioDelayRevision;
    private String audioError = "";

    public MpvPlayer(Context context) {
        windowScreen = screen = MpvDolbyVisionView.windowScreen(context);
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
    }

    @Override public void initPlayer() { released = false; }
    @Override public void setOptions() { /* Applied before native init in Session.start(). */ }
    @Override public boolean keepRenderViewOnReset() { return true; }
    @Override public long getCurrentPosition() { return positionMs; }
    @Override public long getDuration() { return durationMs; }
    @Override public long getTcpSpeed() { return tcpSpeed; }
    @Override public int getBufferedPercentage() { return bufferedPercent; }
    @Override public float getSpeed() { return speed; }
    @Override public boolean isPlaying() { return playing; }
    @Override public boolean isSeekable() { return seekable && !isLive(); }

    /** Returns a copy: host/UI mutation never changes the WORK-owned snapshot. */
    public TrackInfo getTrackInfo() {
        TrackSnapshot snapshot = tracks;
        TrackInfo result = new TrackInfo();
        if (snapshot.session == null || snapshot.session.stopping || !snapshot.session.request.valid()) return result;
        for (Track track : snapshot.entries) {
            TrackInfoBean bean = new TrackInfoBean();
            bean.index = bean.trackId = track.id;
            bean.renderId = track.kind;
            bean.name = track.name;
            bean.language = track.language;
            bean.selected = track.selected;
            if (track.kind == 1) result.addAudio(bean);
            else if (track.kind == 2) result.addVideo(bean);
            else result.addSubtitle(bean);
        }
        return result;
    }

    public void selectTrack(int kind, int mpvId) {
        TrackSnapshot expected = tracks;
        if ((kind < 1 || kind > 3) || !(kind == 3 && mpvId == -1) && !expected.contains(kind, mpvId)) return;
        WORK.post(() -> {
            Session owner = expected.session;
            if (owner != null && active == owner && owner.valid()) owner.selectTrack(kind, mpvId);
        });
    }

    /** Milliseconds: positive delays sound, negative makes sound lead video. Audio-only failures are nonfatal. */
    public void setAudioDelay(long milliseconds) {
        long epoch = lifecycle.get(), media = mediaVersion.get();
        WORK.post(() -> {
            if (released || lifecycle.get() != epoch || mediaVersion.get() != media) return;
            try {
                if (milliseconds < -10000 || milliseconds > 10000) {
                    audioError = "Audio delay must be within -10000..10000 ms";
                    publishAudioRequest();
                    return;
                }
                AudioSnapshot actual = currentAudio();
                if (audioDelay == milliseconds && audioError.isEmpty()
                        && actual.delay != null && actual.delay == milliseconds && !actual.pending) return;
                audioDelay = milliseconds;
                audioDelayRevision++;
                audioError = "";
                if (ownsSession()) active.applyAudioDelaySoon();
                publishAudioRequest();
            } catch (RuntimeException | LinkageError error) {
                audioError = "Audio delay operation failed";
                publishAudioRequest();
            }
        });
    }

    /** Confirmed MPV readback only; getAudioInfo distinguishes unknown from confirmed zero. */
    public long getAudioDelay() { Long value = currentAudio().delay; return value == null ? 0 : value; }
    public String getAudioInfo() { return currentAudio().info(); }
    public String getAudioError() { return currentAudio().error; }

    private AudioSnapshot currentAudio() {
        AudioSnapshot value = audio;
        return released || value.epoch != lifecycle.get() || value.media != mediaVersion.get()
                || value.session != null && (value.session.stopping || !value.session.request.valid())
                ? AudioSnapshot.EMPTY : value;
    }

    private void publishAudioRequest() {
        if (ownsSession()) active.publishAudio();
        else audio = new AudioSnapshot(null, lifecycle.get(), mediaVersion.get(), audioDelay,
                null, true, new LinkedHashMap<>(), null, audioError);
    }

    private void resetAudio() {
        audioDelay = audioDelayRevision = 0;
        audioError = "";
        audio = AudioSnapshot.EMPTY;
    }

    /** -1 means no confirmed primary/secondary track. These getters never enter JNI. */
    public int getSubtitleId() { return currentSubtitles().primary; }
    public int getSecondarySubtitleId() { return currentSubtitles().secondary; }
    public String getSubtitleError() { return currentSubtitles().error; }

    public void selectSecondarySubtitle(int mpvId) {
        TrackSnapshot expected = tracks;
        if (mpvId != -1 && !expected.contains(3, mpvId)) return;
        subtitlePost(() -> {
            Session owner = expected.session;
            if (owner != null && active == owner && owner.valid()) owner.selectSubtitle(true, mpvId);
        });
    }

    /** Empty/null removes this adapter's external subtitle, not embedded tracks. */
    public void setSubtitlePath(String path) {
        final String value = path == null ? "" : path.trim();
        subtitlePost(() -> {
            if (subtitlePath.equals(value)) return;
            subtitlePath = value;
            if (ownsSession()) active.changeSubtitlePath();
        });
    }

    /** Visibility preserves both chosen IDs; selectTrack(3, -1) disables only the primary. */
    public void setSubtitleEnabled(boolean enabled) {
        subtitlePost(() -> {
            subtitleEnabled = enabled;
            if (ownsSession()) active.applySubtitleVisibility();
        });
    }

    /** Positive milliseconds make subtitles appear later. Reset on each data source. */
    public void setSubtitleDelay(long milliseconds) {
        subtitlePost(() -> {
            if (milliseconds < -86400000 || milliseconds > 86400000) {
                subtitleError("Subtitle delay must be within 24 hours"); return;
            }
            subtitleDelay = milliseconds;
            if (ownsSession()) active.subtitleSet("sub-delay", Double.toString(milliseconds / 1000.0));
        });
    }

    /** Explicit user override; size is Android sp, border is physical px, bottom margin is percent. */
    public void setSubtitleStyle(float size, int argbColor, float strokeWidth, float bottomMargin) {
        subtitlePost(() -> {
            if (!finite(size) || !finite(strokeWidth) || !finite(bottomMargin)
                    || size < 1 || size > 200 || strokeWidth < 0 || strokeWidth > 20
                    || bottomMargin < 0 || bottomMargin > 100) {
                subtitleError("Invalid subtitle style"); return;
            }
            subtitleStyle = new SubtitleStyle(size, argbColor, strokeWidth, bottomMargin);
            if (ownsSession()) active.applySubtitleStyle();
        });
    }

    /** Restore authored ASS styling. Hosts should call this for their default style preset. */
    public void clearSubtitleStyle() {
        subtitlePost(() -> {
            subtitleStyle = null;
            subtitleFont = "";
            if (ownsSession()) active.applySubtitleStyle();
        });
    }

    /** Font family installed in libass's font provider; a filesystem path is not a family. */
    public void setSubtitleFont(String family) {
        subtitlePost(() -> {
            String value = family == null ? "" : family.trim();
            if (value.length() > 128 || !value.matches("[^\\p{Cntrl}/\\\\]*")) {
                subtitleError("Subtitle font must be an installed font family"); return;
            }
            subtitleFont = value;
            if (ownsSession()) active.applySubtitleStyle();
        });
    }

    private static boolean finite(float value) { return !Float.isNaN(value) && !Float.isInfinite(value); }

    private void subtitlePost(Runnable action) {
        long epoch = lifecycle.get(), media = mediaVersion.get();
        WORK.post(() -> {
            if (released || lifecycle.get() != epoch || mediaVersion.get() != media) return;
            try { action.run(); }
            catch (RuntimeException | LinkageError error) { subtitleError("Subtitle operation failed"); }
        });
    }

    private SubtitleStatus currentSubtitles() {
        SubtitleStatus value = subtitleStatus;
        return released || value.epoch != lifecycle.get() || value.media != mediaVersion.get()
                || value.session != null && (value.session.stopping || !value.session.request.valid())
                ? SubtitleStatus.EMPTY : value;
    }

    private void subtitleError(String message) {
        SubtitleStatus old = currentSubtitles();
        if (old.error.equals(message)) return;
        subtitleStatus = new SubtitleStatus(ownsSession() ? active : null, lifecycle.get(), mediaVersion.get(),
                old.primary, old.secondary, message);
        if (ownsSession()) notifyTracksChanged(tracks);
    }

    private void resetSubtitles() {
        subtitlePath = "";
        subtitleDelay = 0;
        subtitleEnabled = true;
        subtitleViewportLeft = subtitleViewportTop = 0f;
        subtitleViewportRight = subtitleViewportBottom = 1f;
        subtitleStatus = SubtitleStatus.EMPTY;
    }

    public void setOnTracksChangedListener(Runnable listener) {
        tracksListener = listener == null || released ? null : new TracksListener(listener);
    }

    @Override public void setDataSource(String path, Map<String, String> headers) {
        mediaVersion.incrementAndGet();
        Map<String, String> copy = headers == null ? null : new LinkedHashMap<>(headers);
        post(() -> {
            resetSubtitles();
            resetAudio();
            source = path;
            sourceError = null;
            try { headerFields = encodeHeaders(copy); }
            catch (IllegalArgumentException error) { sourceError = error.getMessage(); }
        });
    }

    @Override public void setDataSource(AssetFileDescriptor descriptor) {
        mediaVersion.incrementAndGet();
        post(() -> {
            resetSubtitles();
            resetAudio();
            source = null;
            sourceError = "AssetFileDescriptor requires a separate bounded stream adapter";
        });
    }

    @Override public void prepareAsync() {
        if (released) return;
        long epoch = lifecycle.get(), media = mediaVersion.get();
        Object token = new Object();
        callbackToken = token;
        clearPlaybackCache();
        post(() -> {
            if (callbackToken != token || mediaVersion.get() != media) return;
            if (sourceError != null || source == null || source.trim().isEmpty() || source.indexOf('\0') >= 0) {
                if (pending != null && pending.player == this) pending = null;
                if (active != null && active.request.player == this) active.stop();
                error(epoch, token, sourceError == null ? "Empty or invalid data source" : sourceError);
                return;
            }
            Request request = new Request(this, epoch, token, source, headerFields, getStartPosition());
            publishAudioRequest();
            if (active != null && active.shutdownFailed) {
                error(epoch, token, "Previous native shutdown has not completed");
                return;
            }
            pending = request;
            if (active != null) active.stop();
            drain();
        });
    }

    @Override public void start() {
        post(() -> {
            playWhenReady = true;
            if (ownsSession()) {
                if (active.completed) {
                    pendingSeek = 0;
                    prepareAsync();
                    return;
                }
                active.command("set", "pause", "no");
            }
        });
    }

    @Override public void pause() {
        post(() -> {
            playWhenReady = false;
            playing = false;
            if (ownsSession()) active.command("set", "pause", "yes");
        });
    }

    @Override public void stop() {
        post(() -> {
            playWhenReady = false;
            playing = false;
            positionMs = 0;
            if (ownsSession()) {
                active.command("set", "pause", "yes");
                active.command("seek", "0", "absolute+exact");
            }
        });
    }

    @Override public void seekTo(long position) {
        post(() -> {
            pendingSeek = Math.max(0, position);
            if (ownsSession()) {
                active.startupSeek = -1;
                if (active.loaded) active.applySeek();
            }
        });
    }

    @Override public void setSpeed(float value) {
        post(() -> {
            if (Float.isNaN(value) || Float.isInfinite(value) || value <= 0) {
                throw new IllegalArgumentException("Playback speed must be positive and finite");
            }
            speed = value;
            if (ownsSession()) active.command("set", "speed", Float.toString(value));
        });
    }

    @Override public void setVolume(float left, float right) {
        post(() -> {
            if (Float.isNaN(left) || Float.isNaN(right)) throw new IllegalArgumentException("Invalid volume");
            volume = (clampVolume(left) + clampVolume(right)) * 50f;
            if (ownsSession()) active.command("set", "volume", Float.toString(volume));
        });
    }

    @Override public void setLooping(boolean value) {
        post(() -> {
            looping = value;
            if (ownsSession()) active.command("set", "loop-file", value ? "inf" : "no");
        });
    }

    @Override public void setDisplay(SurfaceHolder holder) {
        setSurface(holder == null ? null : holder.getSurface());
    }

    @Override public void setSurface(Surface value) {
        setSurfaces(value, null, windowScreen);
    }

    void setSurfaces(Surface video, Surface osd, MpvDolbyVision.Screen display) {
        post(() -> {
            surface = video;
            osdSurface = osd;
            screen = display;
            if (ownsSession()) active.updateSurface();
            drain();
        });
    }

    void setOsdSize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        post(() -> {
            osdSize = width + "x" + height;
            if (ownsSession()) active.updateOsdSize();
        });
    }

    void clearOsdSurface() {
        post(() -> {
            osdSurface = null;
            osdSize = null;
            if (ownsSession() && active.routes != 0) active.updateOsdSurface(null);
        });
    }

    @Override public void reset() { dispose(false); }
    @Override public void release() { dispose(true); }

    private void dispose(boolean permanent) {
        lifecycle.incrementAndGet();
        callbackToken = null;
        tracksListener = null;
        released = permanent;
        clearPlaybackCache();
        WORK.post(() -> {
            if (pending != null && pending.player == this) pending = null;
            if (active != null && active.request.player == this) active.stop();
            resetSubtitles();
            resetAudio();
            source = null;
            sourceError = null;
            headerFields = "";
            pendingSeek = -1;
            playWhenReady = true;
            if (permanent) {
                surface = osdSurface = null;
                osdSize = null;
            }
        });
    }

    private void clearPlaybackCache() {
        positionMs = durationMs = tcpSpeed = 0;
        bufferedPercent = 0;
        playing = seekable = false;
        tracks = TrackSnapshot.EMPTY;
        decoder = DecoderSnapshot.EMPTY;
        subtitleStatus = SubtitleStatus.EMPTY;
        audio = AudioSnapshot.EMPTY;
    }

    private boolean ownsSession() {
        return active != null && active.request.player == this && active.valid();
    }

    private void post(Runnable action) {
        long epoch = lifecycle.get();
        WORK.post(() -> {
            if (released || lifecycle.get() != epoch) return;
            try { action.run(); }
            catch (RuntimeException | LinkageError error) {
                error(epoch, callbackToken, error.toString());
                if (active != null && active.request.player == this) active.stop();
            }
        });
    }

    private void error(long epoch, Object token, String message) {
        playing = false;
        Log.e(TAG, "player_error " + message);
        notify(epoch, token, null, PlayerEventListener::onError);
    }

    private interface Notification { void deliver(PlayerEventListener listener); }

    private void notify(long epoch, Object token, Session session, Notification notification) {
        MAIN.post(() -> {
            if (released || lifecycle.get() != epoch || token != callbackToken
                    || (session != null && session.stopping)) return;
            PlayerEventListener listener = mPlayerEventListener;
            if (listener != null) notification.deliver(listener);
        });
    }

    private static float clampVolume(float value) { return Math.max(0f, Math.min(1f, value)); }
    private static long millis(double seconds) {
        if (Double.isNaN(seconds) || seconds <= 0) return 0;
        return seconds >= Long.MAX_VALUE / 1000.0 ? Long.MAX_VALUE : Math.round(seconds * 1000.0);
    }

    private static String encodeHeaders(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) return "";
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String name = entry.getKey(), value = entry.getValue();
            if (name == null || !name.matches("[!#$%&'*+.^_`|~a-zA-Z0-9-]+") || value == null
                    || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Invalid HTTP header");
            }
            if (result.length() != 0) result.append(',');
            result.append((name + ": " + value).replace("\\", "\\\\").replace(",", "\\,"));
            if (result.length() > 65536) throw new IllegalArgumentException("HTTP headers exceed 64 KiB");
        }
        return result.toString();
    }

    private static final class TracksListener {
        final Runnable callback;
        TracksListener(Runnable callback) { this.callback = callback; }
    }

    private static final class Track {
        final int kind, id;
        final String name, language;
        final boolean selected;
        Track(int kind, int id, String name, String language, boolean selected) {
            this.kind = kind; this.id = id; this.name = name; this.language = language; this.selected = selected;
        }
        boolean same(Track other) {
            return kind == other.kind && id == other.id && selected == other.selected
                    && name.equals(other.name) && language.equals(other.language);
        }
    }

    private static final class TrackSnapshot {
        static final TrackSnapshot EMPTY = new TrackSnapshot(null, new Track[0]);
        final Session session;
        final Track[] entries;
        TrackSnapshot(Session session, Track[] entries) { this.session = session; this.entries = entries; }
        boolean contains(int kind, int id) {
            if (id <= 0) return false;
            for (Track track : entries) if (track.kind == kind && track.id == id) return true;
            return false;
        }
        boolean same(TrackSnapshot other) {
            if (session != other.session || entries.length != other.entries.length) return false;
            for (int i = 0; i < entries.length; i++) if (!entries[i].same(other.entries[i])) return false;
            return true;
        }
    }

    private static final class SubtitleStatus {
        static final SubtitleStatus EMPTY = new SubtitleStatus(null, -1, -1, -1, -1, "");
        final Session session;
        final long epoch, media;
        final int primary, secondary;
        final String error;
        SubtitleStatus(Session session, long epoch, long media, int primary, int secondary, String error) {
            this.session = session; this.epoch = epoch; this.media = media;
            this.primary = primary; this.secondary = secondary; this.error = error;
        }
    }

    private static final class SubtitleStyle {
        final float size, border, margin;
        final int color;
        SubtitleStyle(float size, int color, float border, float margin) {
            this.size = size; this.color = color; this.border = border; this.margin = margin;
        }
    }

    private static final class AudioSnapshot {
        static final AudioSnapshot EMPTY = new AudioSnapshot(null, -1, -1, 0, null, false,
                new LinkedHashMap<>(), null, "");
        final Session session;
        final long epoch, media, requestedDelay;
        final Long delay;
        final boolean pending;
        final Map<String, String> values;
        final Boolean pitchCorrection;
        final String error;
        AudioSnapshot(Session session, long epoch, long media, long requestedDelay, Long delay,
                      boolean pending, Map<String, String> values, Boolean pitchCorrection, String error) {
            this.session = session; this.epoch = epoch; this.media = media; this.requestedDelay = requestedDelay;
            this.delay = delay; this.pending = pending;
            this.values = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(values));
            this.pitchCorrection = pitchCorrection; this.error = error;
        }
        String value(String name) { String result = values.get(name); return result == null || result.isEmpty() ? "未知" : result; }
        String channels(String prefix) {
            return value(prefix + "/channels") + "（" + value(prefix + "/channel-count") + " 声道）";
        }
        String info() {
            String codec = values.get("audio-codec-name");
            if (codec == null || codec.isEmpty()) codec = value("audio-codec");
            StringBuilder text = new StringBuilder("源音频：编码：").append(codec)
                    .append("；采样率：").append(value("audio-params/samplerate")).append(" Hz")
                    .append("；声道：").append(channels("audio-params"))
                    .append("；格式：").append(value("audio-params/format"))
                    .append("\nMPV输出参数：后端：").append(value("current-ao"))
                    .append("；采样率：").append(value("audio-out-params/samplerate")).append(" Hz")
                    .append("；声道：").append(channels("audio-out-params"))
                    .append("；格式：").append(value("audio-out-params/format"))
                    .append("\n音频延迟：").append(delay == null ? "未知" : delay + " ms");
            if (pending || delay == null || delay != requestedDelay) {
                text.append("（请求：").append(requestedDelay).append(" ms");
                if (pending) text.append("，待确认");
                text.append("）");
            }
            text.append("；音调校正（MPV）：").append(pitchCorrection == null ? "未知" : pitchCorrection ? "开启" : "关闭");
            if (!error.isEmpty()) text.append("\n音频设置/查询：").append(error);
            return text.toString();
        }
    }

    private static final class DecoderSnapshot {
        static final DecoderSnapshot EMPTY = new DecoderSnapshot(null, 0, "", "", "", "", new LinkedHashMap<>());
        final Session session;
        final int requestedMode;
        final String hwdec, videoDecoder, videoOutput, dvInfo;
        final Map<String, String> videoValues;
        DecoderSnapshot(Session session, int requestedMode, String hwdec, String videoDecoder, String videoOutput, String dvInfo,
                        Map<String, String> videoValues) {
            this.session = session; this.requestedMode = requestedMode;
            this.hwdec = cleanDecoderValue(hwdec); this.videoDecoder = cleanDecoderValue(videoDecoder);
            this.videoOutput = cleanDecoderValue(videoOutput);
            this.dvInfo = dvInfo;
            this.videoValues = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(videoValues));
        }
        String videoInfo() { return MpvDolbyVision.videoInfo(videoValues); }
        String info() {
            String requested = requestedMode == 1 ? "硬件" : requestedMode == 2 ? "FFmpeg 软件" : "自动";
            String actual = hwdec.isEmpty() ? "待确认" : "no".equalsIgnoreCase(hwdec) ? "FFmpeg 软件解码" : "硬件解码（" + hwdec + "）";
            StringBuilder text = new StringBuilder("请求：").append(requested).append("；实际：").append(actual);
            if (!videoDecoder.isEmpty()) text.append("；编码：").append(videoDecoder);
            text.append(dvInfo);
            if (!videoOutput.isEmpty()) text.append("；输出：").append(videoOutput);
            if ("mediacodec_embed".equals(videoOutput)) text.append("（MediaCodec 直出）");
            return text.toString();
        }
    }

    private static String cleanDecoderValue(String value) {
        if (value == null) return "";
        String clean = value.substring(0, Math.min(value.length(), 128)).replaceAll("[\\p{Cntrl}]", " ").trim();
        return clean;
    }

    private DecoderSnapshot currentDecoder() {
        DecoderSnapshot value = decoder;
        Session owner = value.session;
        return owner == null || owner.stopping || !owner.request.valid()
                ? new DecoderSnapshot(null, getVideoDecodeMode(context), "", "", "", "", new LinkedHashMap<>()) : value;
    }


    private void publishTracks(TrackSnapshot snapshot) {
        if (tracks.same(snapshot)) return;
        tracks = snapshot;
        notifyTracksChanged(snapshot);
    }

    private void notifyTracksChanged(TrackSnapshot snapshot) {
        TracksListener expected = tracksListener;
        if (expected == null) return;
        MAIN.post(() -> {
            Session owner = snapshot.session;
            if (tracksListener != expected || tracks != snapshot || owner == null
                    || owner.stopping || !owner.request.valid()) return;
            try { expected.callback.run(); }
            catch (RuntimeException error) { Log.w(TAG, "tracks_listener_failed", error); }
        });
    }

    private static final class Request {
        final MpvPlayer player;
        final long epoch, media;
        final Object token;
        final String source, headers;
        final long startMs;
        final int decoderMode;
        final int dvOutput, dvProfile7, hdr10Plus, videoDirect, audioMode;
        final int bufferMode;
        Request(MpvPlayer player, long epoch, Object token, String source, String headers, long startMs) {
            this.player = player; this.epoch = epoch; this.token = token; this.media = player.mediaVersion.get();
            this.source = source; this.headers = headers; this.startMs = startMs;
            this.decoderMode = getVideoDecodeMode(player.context);
            this.dvOutput = dvPreference(player.context, DV_OUTPUT);
            this.dvProfile7 = dvPreference(player.context, DV_PROFILE7);
            this.hdr10Plus = dvPreference(player.context, DV_HDR10PLUS);
            this.videoDirect = dvPreference(player.context, VIDEO_DIRECT);
            this.audioMode = getAudioDecodeMode(player.context);
            this.bufferMode = VodBufferMode.forPlayback(player.isLive());
        }
        int routes() {
            Surface osd = player.osdSurface;
            return MpvDolbyVision.routes(dvOutput, decoderMode, videoDirect, dvProfile7, hdr10Plus,
                    player.screen, osd != null && osd.isValid());
        }
        boolean valid() {
            return !player.released && player.lifecycle.get() == epoch && player.mediaVersion.get() == media
                    && player.callbackToken == token;
        }
    }

    private static void drain() {
        if (active != null || pending == null) return;
        if (!pending.valid()) { pending = null; return; }
        Surface surface = pending.player.surface;
        if (surface == null || !surface.isValid()) return;
        Request request = pending;
        pending = null;
        active = new Session(request);
        active.start();
    }

    /** Fixed mpv.conf location shared with the UI plugin's editor. */
    static File mpvConfFile(Context context) {
        return context == null ? null : new File(new File(context.getFilesDir(), "mpv"), "mpv.conf");
    }

    private static byte[] readConf(File file) {
        final int limit = 64 * 1024;
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[limit];
            int size = 0;
            while (size < limit) {
                int read = input.read(buffer, size, limit - size);
                if (read < 0) break;
                size += read;
            }
            return size == limit ? buffer : java.util.Arrays.copyOf(buffer, size);
        } catch (IOException | SecurityException error) {
            Log.w(TAG, "mpv_conf_unreadable", error);
            return null;
        }
    }

    private static final class Session implements MPVLib.Listener {
        final Request request;
        final long id = ++nextSession;
        private boolean created, initialized, loaded, completed, failed, buffering, rendering;
        private boolean paused = true;
        private boolean seekabilityUnknown = true;
        long startupSeek = -1;
        private volatile boolean stopping;
        private boolean shutdownFailed;
        private Surface attached;
        private Surface attachedOsd;
        private int routes;
        private long commandId;
        private int width, height, rotation;
        private double cacheTime;
        private String hwdecCurrent = "", videoDecoder = "", videoOutput = "";
        private static final String DV_PROFILE = "current-tracks/video/dolby-vision-profile";
        private static final String DV_SOURCE = "current-tracks/video/source-dolby-vision-profile";
        private static final String HDR10_PLUS = "current-tracks/video/dolby-vision-hdr10plus-conversion";
        private static final String P5_FALLBACK = "dolby-vision-p5-fallback-reason";
        private static final String GPU_CONTEXT = "current-gpu-context";
        private static final String[] DECODER_PROPERTIES = {"hwdec-current", "video-codec-name", "current-vo",
                DV_PROFILE, DV_SOURCE, HDR10_PLUS, P5_FALLBACK, GPU_CONTEXT};
        private static final String[] VIDEO_PROPERTIES = {
                "video-params/pixelformat", "video-params/primaries", "video-params/gamma",
                "video-params/colormatrix", "video-params/colorlevels",
                "video-params/sig-peak", "container-fps"};
        private final Map<String, String> videoValues = new LinkedHashMap<>();
        private String dvProfile = "", dvSource = "";
        private String hdr10Plus = "", p5Fallback = "", gpuContext = "";
        private static final int MAX_TRACKS = 128;
        private final Set<Long> trackCommands = new HashSet<>();
        private boolean tracksRefreshQueued;
        private final Map<String, String> audioValues = new LinkedHashMap<>();
        private Long confirmedAudioDelay;
        private Boolean pitchCorrection;
        private String audioQueryError = "";
        private long audioCommandId, sentAudioRevision, sentAudioDelay, appliedAudioRevision = -1;
        private boolean audioAwaitingReply, audioDelayFailed, audioRefreshQueued, audioApplyQueued;
        // Names confirmed on the shipped v9 runtime (reports/audio/audio-properties-v9.json); audio-delay and
        // audio-pitch-correction are queried separately. Source and output format stay distinct (floatp vs float).
        private static final String[] AUDIO_PROPERTIES = {
                "audio-codec-name", "audio-codec",
                "audio-params/format", "audio-params/samplerate", "audio-params/channels", "audio-params/channel-count",
                "audio-out-params/format", "audio-out-params/samplerate", "audio-out-params/channels", "audio-out-params/channel-count",
                "current-ao"};
        private final Map<Long, SubtitleReply> subtitleCommands = new LinkedHashMap<>();
        private final Map<String, String> subtitleSettings = new LinkedHashMap<>();
        private final Set<String> optionalSubtitleSettings = new HashSet<>(), unsupportedSubtitleSettings = new HashSet<>();
        private final List<ExternalSubtitle> externalSubtitles = new ArrayList<>();
        private ExternalSubtitle externalSubtitle;
        private int primaryTarget = Integer.MIN_VALUE, secondaryTarget = -1;
        private long primaryRevision, secondaryRevision;
        private boolean secondaryVisibility = true;
        private interface SubtitleReply { void complete(int error); }

        private static final class ExternalSubtitle {
            final SubtitleSource source;
            final long selectionRevision;
            boolean imported, submitted, replied, rejected, owned, retired, removing, selected;
            int trackId = -1;
            ExternalSubtitle(String path, long revision) {
                source = new SubtitleSource(path); selectionRevision = revision;
            }
        }

        Session(Request request) { this.request = request; publishDecoder(); publishAudio(); }
        boolean valid() { return active == this && !stopping && !failed && request.valid(); }

        void publishDecoder() {
            request.player.decoder = new DecoderSnapshot(this, request.decoderMode, hwdecCurrent, videoDecoder, videoOutput,
                    MpvDolbyVision.trackInfo(dvSource, dvProfile)
                            + MpvDolbyVision.outputInfo(gpuContext, p5Fallback, hdr10Plus), videoValues);
        }
        void setDecoderProperty(String name, String value) {
            String clean = cleanDecoderValue(value);
            if ("hwdec-current".equals(name)) hwdecCurrent = clean;
            else if ("video-codec-name".equals(name)) videoDecoder = clean;
            else if ("current-vo".equals(name)) videoOutput = clean;
            else if (DV_PROFILE.equals(name)) dvProfile = clean;
            else if (DV_SOURCE.equals(name)) dvSource = clean;
            else if (HDR10_PLUS.equals(name)) hdr10Plus = clean;
            else if (P5_FALLBACK.equals(name)) p5Fallback = clean;
            else if (GPU_CONTEXT.equals(name)) gpuContext = clean;
            else return;
        }
        void refreshDecoder() {
            if (!valid() || !loaded) return;
            try {
                for (String property : DECODER_PROPERTIES) setDecoderProperty(property, MPVLib.getPropertyString(property));
                for (String property : VIDEO_PROPERTIES) {
                    videoValues.put(property, cleanDecoderValue(MPVLib.getPropertyString(property)));
                }
                publishDecoder();
            } catch (RuntimeException | LinkageError error) {
                Log.w(TAG, "decoder_query_failed id=" + id, error);
            }
        }

        void publishAudio() {
            MpvPlayer player = request.player;
            boolean waiting = audioAwaitingReply || appliedAudioRevision != player.audioDelayRevision
                    || !audioDelayFailed && (confirmedAudioDelay == null || confirmedAudioDelay != player.audioDelay);
            String message = player.audioError;
            if (!audioQueryError.isEmpty()) message = message.isEmpty() ? audioQueryError : message + "; " + audioQueryError;
            player.audio = new AudioSnapshot(this, request.epoch, request.media, player.audioDelay,
                    confirmedAudioDelay, waiting, audioValues, pitchCorrection, message);
        }

        /** Coalesces bursts of +-50 ms taps into one native write; the last revision wins. */
        void applyAudioDelaySoon() {
            if (!valid() || !loaded || audioApplyQueued) return;
            audioApplyQueued = true;
            WORK.post(() -> { audioApplyQueued = false; applyAudioDelay(); });
        }

        void applyAudioDelay() {
            if (!valid() || !loaded || audioAwaitingReply || appliedAudioRevision == request.player.audioDelayRevision) return;
            sentAudioRevision = request.player.audioDelayRevision;
            sentAudioDelay = request.player.audioDelay;
            audioCommandId = -(++commandId);
            audioDelayFailed = false;
            appliedAudioRevision = sentAudioRevision;
            // The "set audio-delay" command is rejected (-4) on the shipped v9 runtime, while the option channel is
            // the path confirmed on device (reports/audio/audio-properties-v9.json: -0.25 -> -0.250000, 0 resets).
            int result;
            try {
                result = MPVLib.setOptionString("audio-delay", Double.toString(sentAudioDelay / 1000.0));
            } catch (RuntimeException | LinkageError error) { result = -1; }
            if (sentAudioRevision == request.player.audioDelayRevision) {
                audioDelayFailed = result < 0;
                request.player.audioError = result < 0 ? "Audio delay rejected (" + result + ")" : "";
            }
            publishAudio();
            refreshAudio();
            applyAudioDelay();
        }

        boolean audioReply(long id, int error) {
            if (!audioAwaitingReply || id != audioCommandId) return false;
            audioAwaitingReply = false;
            appliedAudioRevision = sentAudioRevision;
            if (sentAudioRevision == request.player.audioDelayRevision) {
                audioDelayFailed = error < 0;
                request.player.audioError = error < 0 ? "Audio delay rejected (" + error + ")" : "";
            }
            refreshAudio();
            applyAudioDelay();
            return true;
        }

        void refreshAudioSoon() {
            if (!loaded || audioRefreshQueued) return;
            audioRefreshQueued = true;
            WORK.post(() -> { audioRefreshQueued = false; if (valid()) refreshAudio(); });
        }

        void refreshAudio() {
            if (!valid() || !loaded) return;
            audioQueryError = "";
            audioValues.clear();
            for (String name : AUDIO_PROPERTIES) {
                try {
                    if (name.endsWith("/samplerate") || name.endsWith("/channel-count")) {
                        Integer value = MPVLib.getPropertyInt(name);
                        if (value != null && value > 0) audioValues.put(name, value.toString());
                    } else {
                        String value = cleanDecoderValue(MPVLib.getPropertyString(name));
                        if (!value.isEmpty()) audioValues.put(name, value);
                    }
                } catch (RuntimeException | LinkageError error) { audioQueryError = "Audio property query failed: " + name; }
            }
            confirmedAudioDelay = null;
            pitchCorrection = null;
            try {
                Double value = MPVLib.getPropertyDouble("audio-delay");
                if (value != null && !Double.isNaN(value) && !Double.isInfinite(value)
                        && Math.abs(value) < Long.MAX_VALUE / 1000.0) confirmedAudioDelay = Math.round(value * 1000.0);
            } catch (RuntimeException | LinkageError error) { audioQueryError = "Audio property query failed: audio-delay"; }
            try { pitchCorrection = MPVLib.getPropertyBoolean("audio-pitch-correction"); }
            catch (RuntimeException | LinkageError error) { audioQueryError = "Audio property query failed: audio-pitch-correction"; }
            publishAudio();
        }

        void observeAudio() {
            for (String name : AUDIO_PROPERTIES) {
                try { observe(name, 1); }
                catch (RuntimeException | LinkageError error) { Log.w(TAG, "audio_observe_failed property=" + name); }
            }
            try { observe("audio-delay", 5); observe("audio-pitch-correction", 3); }
            catch (RuntimeException | LinkageError error) { Log.w(TAG, "audio_observe_failed"); }
        }

        void start() {
            try {
                MPVLib.loadLibraries();
                MPVLib.setListener(this);
                MPVLib.create(request.player.context);
                created = true;
                Log.i(TAG, "session_created id=" + id);
                applyConfig();
                option("config", "no"); option("terminal", "no"); option("msg-level", "all=warn");
                option("idle", "yes"); option("keep-open", "no");
                int renderer = getRendererMode(request.player.context);
                option("vo", renderer == 0 ? "gpu" : "gpu-next");
                option("gpu-context", renderer == 2 ? "androidvk,android" : "android");
                option("gpu-api", renderer == 2 ? "vulkan,opengl" : "opengl");
                option("ao", "audiotrack");
                // Manual decoder selection is incompatible with compressed passthrough.
                if (request.audioMode == 0) option("audio-spdif", "ac3,eac3,dts,dts-hd,truehd");
                else option("audio-decoder-mode", MpvDolbyVision.audioDecoder(request.audioMode));
                // Only the MPV dual SurfaceView factory supplies an overlay. A missing layer,
                // old UI, TextureView or software decode must never leave mpv waiting for one.
                routes = request.routes();
                option("android-dovi-fel", "no");
                option("android-dolby-vision-output", (routes & MpvDolbyVision.DV_DIRECT) != 0 ? "direct" : "configured");
                option("android-prefer-direct-video-output", (routes & MpvDolbyVision.VIDEO_DIRECT) != 0 ? "yes" : "no");
                option("demuxer-dovi-hdr10plus", (routes & MpvDolbyVision.HDR10_PLUS) != 0 ? "yes" : "no");
                if (request.player.screen.peak > 0) {
                    option("android-dolby-vision-peak", Integer.toString(request.player.screen.peak));
                }
                if (request.dvProfile7 != 0) {
                    option("demuxer-dovi-profile7", MpvDolbyVision.profile7(request.dvProfile7));
                }
                option("hwdec", MpvDolbyVision.hwdec(request.decoderMode, routes != 0));
                if (request.decoderMode != 0) {
                    option("video-software-only", request.decoderMode == 2 ? "yes" : "no");
                    option("vd-mediacodec-mode", request.decoderMode == 1 ? "hardware" : "auto");
                }
                option("hwdec-software-fallback", request.decoderMode == 1 ? "no" : "yes");
                option("pause", "yes");
                // Default rendering respects ASS styling; optional subtitle failures are nonfatal.
                subtitleOption("sub-ass-override", "no");
                option("volume", Float.toString(request.player.volume));
                option("speed", Float.toString(request.player.speed));
                option("loop-file", request.player.looping ? "inf" : "no");
                if (!request.headers.isEmpty()) option("http-header-fields", request.headers);
                MPVLib.init();
                initialized = true;
                updateSurface();
                for (String property : new String[]{"time-pos", "duration", "speed", "demuxer-cache-time", "cache-speed"}) {
                    observe(property, 5);
                }
                for (String property : new String[]{"pause", "paused-for-cache", "seekable"}) observe(property, 3);
                for (String property : new String[]{"width", "height", "video-params/rotate"}) observe(property, 4);
                for (String property : new String[]{"track-list/count", "aid", "vid", "sid", "secondary-sid"}) observe(property, 4);
                observe("track-list", 0);
                observe("osd-height", 4);
                observeAudio();
                for (String property : DECODER_PROPERTIES) observe(property, 1);
                command("loadfile", request.source, "replace");
            } catch (RuntimeException | LinkageError error) {
                fail(error.toString());
                if (created) stop();
                else finish();
            }
        }

        void option(String name, String value) {
            int result = MPVLib.setOptionString(name, value);
            if (result < 0) throw new IllegalStateException("MPV option " + name + ": " + result);
        }
        void optionalOption(String name, String value) {
            try {
                int result = MPVLib.setOptionString(name, value);
                if (result < 0) Log.w(TAG, "mpv_conf_option_rejected " + name + " " + result);
            } catch (RuntimeException error) {
                Log.w(TAG, "mpv_conf_option_failed " + name, error);
            }
        }
        /** Apply the preset even when there is no readable user config. */
        void applyConfig() {
            File file = mpvConfFile(request.player.context);
            byte[] config = file != null && file.isFile() ? readConf(file) : null;
            MpvStartupOptions.apply(request.bufferMode, config, this::optionalOption);
        }
        void observe(String name, int format) {
            int result = MPVLib.observeProperty(name, format);
            if (result < 0) Log.w(TAG, "observe_failed property=" + name + " code=" + result);
        }
        void command(String... values) { enqueue(values); }
        boolean enqueue(String... values) {
            if (!valid() || !initialized) return false;
            int result = MPVLib.enqueueCommand(++commandId, values);
            if (result < 0) throw new IllegalStateException("MPV command " + values[0] + ": " + result);
            return true;
        }
        void updateSurface() {
            if (!valid() || !initialized) return;
            Surface next = request.player.surface;
            if (next != null && !next.isValid()) next = null;
            if (routes != 0) {
                Surface osd = request.player.osdSurface;
                // Recreated video, but the overlay timed out or the active display changed.
                if (next != null && (routes & request.routes()) != routes) {
                    fallBackToRenderer();
                }
                updateOsdSurface(next != null && routes != 0 ? osd : null);
            }
            if (next == attached) return;
            if (next == null) MPVLib.detachSurface();
            else if (attached == null) MPVLib.attachSurface(next);
            else MPVLib.replaceSurface(next);
            attached = next;
        }

        void updateOsdSize() {
            if (attachedOsd != null && request.player.osdSize != null) {
                subtitleSetOptional("android-osd-surface-size", request.player.osdSize);
            }
        }

        void updateOsdSurface(Surface next) {
            if (next != null && !next.isValid()) next = null;
            if (next == attachedOsd) return;
            try {
                if (next == null) MPVLib.detachOsdSurface();
                else if (attachedOsd == null) MPVLib.attachOsdSurface(next);
                else MPVLib.replaceOsdSurface(next);
                attachedOsd = next;
                updateOsdSize();
            } catch (RuntimeException | LinkageError error) {
                Log.w(TAG, "osd_surface_failed id=" + id, error);
                fallBackToRenderer();
            }
        }

        void fallBackToRenderer() {
            if (routes == 0) return;
            routes = 0;
            command("set", "android-dolby-vision-output", "configured");
            command("set", "android-prefer-direct-video-output", "no");
            command("set", "demuxer-dovi-hdr10plus", "no");
            if (request.decoderMode == 0) command("set", "hwdec", "auto");
        }

        void stop() {
            if (active != this || stopping) return;
            stopping = true;
            for (ExternalSubtitle external : externalSubtitles) external.source.cancelled = true;
            request.player.playing = false;
            if (initialized && attached != null) {
                try { MPVLib.detachSurface(); }
                catch (RuntimeException | LinkageError error) { Log.w(TAG, "detach_failed id=" + id, error); }
                attached = null;
            }
            if (initialized && attachedOsd != null) {
                try { MPVLib.detachOsdSurface(); }
                catch (RuntimeException | LinkageError error) { Log.w(TAG, "osd_detach_failed id=" + id, error); }
                attachedOsd = null;
            }
            try {
                int result = MPVLib.destroy();
                Log.i(TAG, "shutdown_requested id=" + id + " accepted=" + result);
                if (result < 0) {
                    shutdownFailed = true;
                    fail("Native destroy rejected: " + result);
                    failPending();
                } else if (!initialized) {
                    finish();
                    return;
                }
            } catch (RuntimeException | LinkageError error) {
                shutdownFailed = true;
                fail(error.toString());
                failPending();
            }
            // An accepted destroy is asynchronous after init; only event(1) releases ownership.
            WORK.postDelayed(() -> {
                if (active != this || !stopping) return;
                shutdownFailed = true;
                Log.e(TAG, "shutdown_timeout id=" + id);
                fail("Timed out waiting for native event(1)");
                failPending();
            }, 8000);
        }

        void failPending() {
            Request waiting = pending;
            pending = null;
            if (waiting != null && waiting.valid()) {
                waiting.player.error(waiting.epoch, waiting.token, "Previous native shutdown has not completed");
            }
        }
        void finish() {
            if (active != this) return;
            stopping = true;
            boolean hadNative = created;
            created = initialized = false;
            for (ExternalSubtitle external : externalSubtitles) {
                external.source.cancelled = true;
                external.source.delete();
            }
            externalSubtitles.clear();
            subtitleCommands.clear();
            MPVLib.setListener(null);
            active = null;
            Log.i(TAG, (hadNative ? "shutdown_complete id=" : "session_not_created id=") + id);
            drain();
        }
        void fail(String message) {
            if (failed) return;
            failed = true;
            request.player.error(request.epoch, request.token, "session=" + id + " " + message);
        }
        void notify(Notification notification) {
            request.player.notify(request.epoch, request.token, this, notification);
        }
        void callback(Runnable action) {
            WORK.post(() -> {
                if (active != this) return;
                try { action.run(); }
                catch (RuntimeException | LinkageError error) { fail(error.toString()); stop(); }
            });
        }

        @Override public void onEvent(int event) {
            callback(() -> {
                if (event == 1) {
                    if (!stopping) fail("Unexpected native shutdown");
                    finish();
                    return;
                }
                if (!valid()) return;
                if (event == 8) {
                    loaded = true;
                    if (request.player.pendingSeek < 0 && request.startMs > 0 && !request.player.isLive()) {
                        startupSeek = request.startMs;
                    }
                    refreshTracks();
                    subtitleAction(() -> {
                        updateOsdSize();
                        applySubtitleVisibility();
                        subtitleSet("sub-delay", Double.toString(request.player.subtitleDelay / 1000.0));
                        applySubtitleStyle();
                        changeSubtitlePath();
                    });
                    sampleMetadata();
                    refreshDecoder();
                    refreshAudio();
                    applyAudioDelay();
                    applySeek();
                    notify(PlayerEventListener::onPrepared);
                    command("set", "pause", request.player.playWhenReady ? "no" : "yes");
                    Log.i(TAG, "prepared id=" + id + " durationMs=" + request.player.durationMs);
                } else if (event == 17) {
                    refreshTracksSoon();
                    sampleMetadata();
                } else if (event == 18 && loaded) {
                    refreshAudioSoon();
                } else if (event == 21 && loaded) {
                    refreshTracksSoon();
                    refreshAudioSoon();
                    setBuffering(false);
                    if (!rendering && request.player.playWhenReady) {
                        rendering = true;
                        notify(listener -> listener.onInfo(MEDIA_INFO_RENDERING_START, 0));
                        Log.i(TAG, "playback_restart id=" + id);
                    }
                }
            });
        }

        void applySeek() {
            MpvPlayer player = request.player;
            if (!valid() || !initialized || !loaded) return;
            boolean startup = player.pendingSeek < 0;
            long target = startup ? startupSeek : player.pendingSeek;
            if (target < 0) return;
            if (!player.isSeekable()) {
                if (!startup) player.pendingSeek = -1;
                if (player.isLive()) startupSeek = -1;
                return;
            }
            if (player.durationMs > 0) target = Math.min(target, Math.max(0, player.durationMs - 1));
            if (!enqueue("seek", Double.toString(target / 1000.0), "absolute+exact")) return;
            player.pendingSeek = startupSeek = -1;
            player.markStartPositionApplied();
            completed = false;
            player.positionMs = target;
        }

        private static String displayText(String value, String fallback) {
            if (value == null) return fallback;
            String text = value.substring(0, Math.min(value.length(), 256)).replaceAll("[\\p{Cntrl}]", " ").trim();
            return text.isEmpty() ? fallback : text;
        }

        boolean refreshTracks() {
            if (!valid() || !loaded) return false;
            try {
                Integer count = MPVLib.getPropertyInt("track-list/count");
                int limit = count == null ? 0 : Math.max(0, Math.min(MAX_TRACKS, count));
                Integer audio = MPVLib.getPropertyInt("aid"), video = MPVLib.getPropertyInt("vid");
                int primary = subtitleId("sid"), secondary = subtitleId("secondary-sid");
                for (ExternalSubtitle item : externalSubtitles) item.trackId = -1;
                List<Track> entries = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (int i = 0; i < limit; i++) {
                    String root = "track-list/" + i + "/";
                    String type = MPVLib.getPropertyString(root + "type");
                    int kind = "audio".equals(type) ? 1 : "video".equals(type) ? 2 : "sub".equals(type) ? 3 : 0;
                    if (kind == 0) continue;
                    Integer mpvId = MPVLib.getPropertyInt(root + "id");
                    if (mpvId == null || mpvId <= 0
                            || Boolean.TRUE.equals(MPVLib.getPropertyBoolean(root + "albumart"))
                            || Boolean.TRUE.equals(MPVLib.getPropertyBoolean(root + "image"))
                            || !seen.add(kind + ":" + mpvId)) continue;
                    String title = displayText(MPVLib.getPropertyString(root + "title"),
                            (kind == 1 ? "Audio " : kind == 2 ? "Video " : "Subtitle ") + mpvId);
                    if (kind == 3) {
                        boolean external = Boolean.TRUE.equals(MPVLib.getPropertyBoolean(root + "external"));
                        title = displayText((external ? "[External] " : "[Internal] ") + title, "Subtitle " + mpvId);
                        if (external) {
                            String filename = MPVLib.getPropertyString(root + "external-filename");
                            for (ExternalSubtitle item : externalSubtitles) {
                                if (item.source.path != null && item.source.path.equals(filename)) item.trackId = mpvId;
                            }
                        }
                    }
                    String language = displayText(MPVLib.getPropertyString(root + "lang"), "und");
                    Integer chosen = kind == 1 ? audio : kind == 2 ? video : Integer.valueOf(primary);
                    boolean selected = chosen != null ? chosen.equals(mpvId)
                            : Boolean.TRUE.equals(MPVLib.getPropertyBoolean(root + "selected"));
                    entries.add(new Track(kind, mpvId, title, language, selected));
                }
                MpvPlayer player = request.player;
                SubtitleStatus old = player.currentSubtitles();
                player.subtitleStatus = new SubtitleStatus(this, request.epoch, request.media, primary, secondary, old.error);
                TrackSnapshot snapshot = new TrackSnapshot(this, entries.toArray(new Track[0]));
                boolean same = player.tracks.same(snapshot);
                player.publishTracks(snapshot);
                if (same && (primary != old.primary || secondary != old.secondary)) player.notifyTracksChanged(player.tracks);
                reconcileExternalSubtitles();
                return true;
            } catch (RuntimeException | LinkageError error) {
                Log.w(TAG, "tracks_query_failed id=" + id, error);
                return false;
            }
        }

        void refreshTracksSoon() {
            if (!loaded || tracksRefreshQueued) return;
            tracksRefreshQueued = true;
            WORK.post(() -> {
                tracksRefreshQueued = false;
                if (valid()) refreshTracks();
            });
        }

        void selectTrack(int kind, int mpvId) {
            if (kind == 3) { selectSubtitle(false, mpvId); return; }
            if (!valid() || !loaded || !refreshTracks()
                    || !request.player.tracks.contains(kind, mpvId)) return;
            if (trackCommands.size() >= 32) {
                Log.w(TAG, "track_selection_busy id=" + id);
                return;
            }
            long requestId = -(++commandId);
            trackCommands.add(requestId);
            try {
                int result = MPVLib.enqueueCommand(requestId,
                        new String[]{"set", kind == 1 ? "aid" : "vid", Integer.toString(mpvId)});
                if (result < 0) {
                    trackCommands.remove(requestId);
                    Log.w(TAG, "track_selection_rejected id=" + id + " request=" + requestId + " code=" + result);
                }
            } catch (RuntimeException | LinkageError error) {
                // Retain its ID: a late native reply must still be treated as a track-only failure.
                Log.w(TAG, "track_selection_failed id=" + id + " request=" + requestId, error);
            }
        }

        int subtitleId(String property) {
            try {
                Integer value = MPVLib.getPropertyInt(property);
                return value != null && value > 0 ? value : -1;
            } catch (RuntimeException | LinkageError error) { return -1; }
        }

        void subtitleOption(String name, String value) {
            try {
                if (MPVLib.setOptionString(name, value) < 0) request.player.subtitleError("Unsupported subtitle option: " + name);
            } catch (RuntimeException | LinkageError error) { request.player.subtitleError("Subtitle option failed: " + name); }
        }

        void subtitleAction(Runnable action) {
            try { action.run(); }
            catch (RuntimeException | LinkageError error) { request.player.subtitleError("Subtitle operation failed"); }
        }

        void subtitleCommand(SubtitleReply reply, String... values) {
            if (!valid() || !initialized || !loaded) return;
            if (subtitleCommands.size() >= 64) { reply.complete(-1); return; }
            long requestId = -(++commandId);
            subtitleCommands.put(requestId, reply);
            int result;
            try { result = MPVLib.enqueueCommand(requestId, values); }
            catch (RuntimeException | LinkageError error) { result = -1; }
            if (result < 0) {
                subtitleCommands.remove(requestId);
                reply.complete(result);
            }
        }

        void subtitleSet(String name, String value) {
            if (!valid() || !loaded) return;
            boolean selection = "sid".equals(name) || "secondary-sid".equals(name);
            if (value.equals(subtitleSettings.get(name)) && (!selection ||
                    ("no".equals(value) ? -1 : Integer.parseInt(value)) == subtitleId(name))) return;
            subtitleSettings.put(name, value);
            subtitleCommand(error -> {
                if (error < 0 && value.equals(subtitleSettings.get(name))) {
                    subtitleSettings.remove(name);
                    if ("sid".equals(name)) primaryTarget = subtitleId(name);
                    if ("secondary-sid".equals(name)) secondaryTarget = subtitleId(name);
                    if (optionalSubtitleSettings.contains(name)) {
                        unsupportedSubtitleSettings.add(name);
                        Log.w(TAG, "optional_subtitle_option_rejected id=" + id + " option=" + name + " code=" + error);
                    } else request.player.subtitleError("Subtitle option failed: " + name + " (" + error + ")");
                }
            }, "set", name, value);
        }

        void subtitleSetOptional(String name, String value) {
            if (unsupportedSubtitleSettings.contains(name)) return;
            optionalSubtitleSettings.add(name);
            subtitleSet(name, value);
        }

        void subtitleBorder(String value) {
            if (!valid() || !loaded || value.equals(subtitleSettings.get("sub-border-size"))) return;
            subtitleSettings.put("sub-border-size", value);
            subtitleCommand(error -> {
                // This alias is retried only after the actual runtime rejects the established name.
                if (error < 0 && value.equals(subtitleSettings.get("sub-border-size"))) subtitleSet("sub-outline-size", value);
            }, "set", "sub-border-size", value);
        }

        void applySubtitleVisibility() {
            if (!loaded) return;
            subtitleSet("sub-visibility", request.player.subtitleEnabled ? "yes" : "no");
            String visible = request.player.subtitleEnabled ? "yes" : "no";
            if (secondaryVisibility) {
                if (!visible.equals(subtitleSettings.get("secondary-sub-visibility"))) {
                    subtitleSettings.put("secondary-sub-visibility", visible);
                    subtitleCommand(error -> {
                        if (error < 0 && visible.equals(subtitleSettings.get("secondary-sub-visibility"))) {
                            // Compatibility for older runtimes: preserve intent while hiding the second track.
                            secondaryVisibility = false;
                            applySubtitleVisibility();
                        }
                    }, "set", "secondary-sub-visibility", visible);
                }
            } else {
                subtitleSet("secondary-sid", request.player.subtitleEnabled && secondaryTarget > 0
                        ? Integer.toString(secondaryTarget) : "no");
            }
        }

        private final Map<String, String> subtitleDefaults = new LinkedHashMap<>();
        private boolean styleApplied, viewportApplied, viewportScaleApplied;

        void applySubtitleStyle() {
            if (!valid() || !loaded) return;
            MpvPlayer player = request.player;
            SubtitleStyle style = player.subtitleStyle;
            boolean explicit = style != null || !player.subtitleFont.isEmpty();
            boolean cropped = player.subtitleViewportLeft > 0f || player.subtitleViewportTop > 0f
                    || player.subtitleViewportRight < 1f || player.subtitleViewportBottom < 1f;
            boolean wasViewportApplied = viewportApplied, wasViewportScaleApplied = viewportScaleApplied;
            subtitleSet("sub-ass-override", explicit ? "force" : cropped ? "scale" : "no");
            if (subtitleDefaults.isEmpty() && (explicit || cropped)) {
                for (String key : new String[]{"sub-font-size", "sub-border-size", "sub-outline-size", "sub-color",
                        "sub-pos", "sub-font", "sub-scale", "secondary-sub-pos"}) {
                    try {
                        String value = MPVLib.getPropertyString(key);
                        if (value != null) subtitleDefaults.put(key, value);
                    } catch (RuntimeException | LinkageError error) { /* Optional property; leave its native default alone. */ }
                }
            }
            if (styleApplied && !explicit) {
                for (Map.Entry<String, String> item : subtitleDefaults.entrySet()) {
                    if ("secondary-sub-pos".equals(item.getKey())) subtitleSetOptional(item.getKey(), item.getValue());
                    else subtitleSet(item.getKey(), item.getValue());
                }
                styleApplied = false;
            }
            if (!cropped && wasViewportApplied) {
                if (style == null) {
                    String original = subtitleDefaults.get("sub-pos");
                    if (original != null) subtitleSet("sub-pos", original);
                }
                String secondary = subtitleDefaults.get("secondary-sub-pos");
                if (secondary != null) subtitleSetOptional("secondary-sub-pos", secondary);
            }
            if (wasViewportScaleApplied && (explicit || !cropped)) {
                String originalScale = subtitleDefaults.get("sub-scale");
                if (originalScale != null) subtitleSet("sub-scale", originalScale);
            }
            if (style != null) {
                android.util.DisplayMetrics metrics = player.context.getResources().getDisplayMetrics();
                Integer osd = MPVLib.getPropertyInt("osd-height");
                // shortcut: before a VO reports its height, use the display; osd-height reapplies after layout.
                float viewport = osd != null && osd > 0 ? osd : Math.max(1, metrics.heightPixels);
                float scale = 720f / viewport;
                subtitleSet("sub-font-size", Float.toString(style.size * metrics.scaledDensity * scale));
                subtitleBorder(Float.toString(style.border * scale));
                subtitleSet("sub-color", String.format(java.util.Locale.ROOT, "#%08X", style.color));
            }
            if (!player.subtitleFont.isEmpty()) subtitleSet("sub-font", player.subtitleFont);
            else if (explicit && subtitleDefaults.containsKey("sub-font")) subtitleSet("sub-font", subtitleDefaults.get("sub-font"));

            float primaryPosition = style == null ? subtitleDefaultPosition("sub-pos", 100f) : 100f - style.margin;
            float secondaryPosition = subtitleDefaultPosition("secondary-sub-pos", 0f);
            if (cropped) {
                subtitleSet("sub-pos", Float.toString(mapSubtitlePosition(primaryPosition,
                        player.subtitleViewportTop, player.subtitleViewportBottom)));
                subtitleSetOptional("secondary-sub-pos", Float.toString(mapSubtitlePosition(secondaryPosition,
                        player.subtitleViewportTop, player.subtitleViewportBottom)));
                if (!explicit) {
                    Float originalScale = subtitleDefaultScale();
                    if (originalScale != null) {
                        float visibleScale = Math.min(player.subtitleViewportRight - player.subtitleViewportLeft,
                                player.subtitleViewportBottom - player.subtitleViewportTop);
                        subtitleSet("sub-scale", Float.toString(originalScale * visibleScale));
                        viewportScaleApplied = true;
                    } else viewportScaleApplied = false;
                } else viewportScaleApplied = false;
            } else {
                if (style != null) subtitleSet("sub-pos", Float.toString(primaryPosition));
                viewportScaleApplied = false;
            }
            viewportApplied = cropped;
            styleApplied = explicit;
        }

        private float subtitleDefaultPosition(String name, float fallback) {
            String value = subtitleDefaults.get(name);
            if (value == null) return fallback;
            try {
                float parsed = Float.parseFloat(value);
                return finite(parsed) ? Math.max(0f, Math.min(100f, parsed)) : fallback;
            } catch (NumberFormatException ignored) { return fallback; }
        }

        private Float subtitleDefaultScale() {
            String value = subtitleDefaults.get("sub-scale");
            if (value == null) return null;
            try {
                float parsed = Float.parseFloat(value);
                return finite(parsed) && parsed >= 0f ? parsed : null;
            } catch (NumberFormatException ignored) { return null; }
        }

        private float mapSubtitlePosition(float position, float top, float bottom) {
            return top * 100f + (bottom - top) * position;
        }

        void selectSubtitle(boolean secondary, int mpvId) {
            if (!valid() || !loaded || !refreshTracks()
                    || mpvId != -1 && !request.player.tracks.contains(3, mpvId)) return;
            long revision = secondary ? ++secondaryRevision : ++primaryRevision;
            if (primaryTarget == Integer.MIN_VALUE) primaryTarget = request.player.getSubtitleId();
            String target = secondary ? "secondary-sid" : "sid";
            String other = secondary ? "sid" : "secondary-sid";
            int otherId = secondary ? primaryTarget : secondaryTarget;
            if (secondary) secondaryTarget = mpvId; else primaryTarget = mpvId;
            Runnable choose = () -> {
                if (revision != (secondary ? secondaryRevision : primaryRevision)) return;
                subtitleSet(target, mpvId > 0 && (!secondary || secondaryVisibility || request.player.subtitleEnabled)
                        ? Integer.toString(mpvId) : "no");
            };
            if (mpvId > 0 && (mpvId == otherId || mpvId == subtitleId(other))) {
                if (secondary) { primaryTarget = -1; primaryRevision++; }
                else { secondaryTarget = -1; secondaryRevision++; }
                subtitleSettings.put(other, "no");
                // Wait for native readback before moving the same track between primary and secondary.
                subtitleCommand(error -> {
                    if (revision != (secondary ? secondaryRevision : primaryRevision)) return;
                    if (error < 0 || subtitleId(other) == mpvId) {
                        subtitleSettings.remove(other);
                        primaryTarget = subtitleId("sid"); secondaryTarget = subtitleId("secondary-sid");
                        request.player.subtitleError("Subtitle track move failed");
                    } else choose.run();
                }, "set", other, "no");
            } else choose.run();
        }

        void changeSubtitlePath() {
            if (!valid() || !loaded) return;
            String path = request.player.subtitlePath;
            if (externalSubtitle == null && path.isEmpty()
                    || externalSubtitle != null && path.equals(externalSubtitle.source.input)) return;
            if (externalSubtitle != null) {
                externalSubtitle.retired = true;
                externalSubtitle.source.cancelled = true;
                externalSubtitle = null;
                reconcileExternalSubtitles();
            }
            request.player.subtitleError("");
            if (path.isEmpty()) return;
            if (externalSubtitles.size() >= 16) { request.player.subtitleError("Subtitle import is busy"); return; }
            ExternalSubtitle item = new ExternalSubtitle(path, primaryRevision);
            externalSubtitle = item;
            externalSubtitles.add(item);
            item.source.resolve(request.player.context, WORK, source -> subtitleAction(() -> {
                item.imported = true;
                if (!valid() || item.retired || source.cancelled) {
                    source.delete(); externalSubtitles.remove(item); return;
                }
                if (source.error != null) {
                    request.player.subtitleError(source.error); return;
                }
                refreshTracks();
                reconcileExternalSubtitles();
            }));
            WORK.postDelayed(() -> subtitleAction(() -> {
                if (!valid() || item.retired || item.selected || item.source.error != null) return;
                if (!item.imported || item.submitted && !item.replied || item.trackId < 0) {
                    item.retired = true; item.source.cancelled = true;
                    if (item == externalSubtitle) request.player.subtitleError("External subtitle load timed out");
                    reconcileExternalSubtitles();
                }
            }), 15000);
        }

        void reconcileExternalSubtitles() {
            if (!valid()) return;
            for (ExternalSubtitle item : new ArrayList<>(externalSubtitles)) {
                if (item.retired) {
                    if (!item.imported) continue;
                    if (!item.submitted || item.rejected && item.trackId < 0) {
                        item.source.delete(); externalSubtitles.remove(item);
                    } else if (item.replied && item.trackId > 0 && item.owned && !item.removing) {
                        item.removing = true;
                        subtitleCommand(error -> {
                            if (error < 0) request.player.subtitleError("External subtitle removal failed (" + error + ")");
                            else {
                                item.source.delete(); externalSubtitles.remove(item);
                                refreshTracksSoon();
                            }
                        }, "sub-remove", Integer.toString(item.trackId));
                    } else if (!item.owned) {
                        item.source.delete(); externalSubtitles.remove(item);
                    }
                } else if (item == externalSubtitle && item.replied && item.trackId > 0 && !item.selected) {
                    item.selected = true;
                    if (item.selectionRevision == primaryRevision) {
                        selectSubtitle(false, item.trackId);
                    } else if (primaryTarget != Integer.MIN_VALUE) {
                        // sub-add auto may auto-select; restore a newer explicit user choice.
                        subtitleSettings.remove("sid");
                        subtitleSet("sid", primaryTarget > 0 ? Integer.toString(primaryTarget) : "no");
                    }
                }
            }
            ExternalSubtitle next = externalSubtitle;
            if (next == null || next.retired || !next.imported || next.source.error != null || next.submitted || next.replied) return;
            for (ExternalSubtitle other : externalSubtitles) if (other != next && other.submitted) return;
            if (next.trackId > 0) {
                next.replied = true;
                reconcileExternalSubtitles();
                return;
            }
            Integer count = MPVLib.getPropertyInt("track-list/count");
            if (count != null && count >= MAX_TRACKS) {
                next.retired = true;
                next.source.delete(); externalSubtitles.remove(next);
                request.player.subtitleError("Subtitle track limit reached (128)");
                return;
            }
            next.submitted = true;
            next.owned = true;
            subtitleCommand(error -> {
                next.replied = true;
                if (error < 0) {
                    if (!next.retired) request.player.subtitleError("External subtitle load failed (" + error + ")");
                    next.retired = true;
                    next.rejected = true;
                }
                refreshTracks();
            }, "sub-add", next.source.path, "auto");
        }

        void sampleMetadata() {
            Boolean canSeek = MPVLib.getPropertyBoolean("seekable");
            seekabilityUnknown = canSeek == null;
            property("duration", MPVLib.getPropertyDouble("duration"));
            request.player.seekable = canSeek != null ? canSeek : request.player.durationMs > 0;
            Integer w = MPVLib.getPropertyInt("width"), h = MPVLib.getPropertyInt("height");
            if (w != null) property("width", w);
            if (h != null) property("height", h);
            applySeek();
        }

        @Override public void onProperty(String name, Object value) {
            callback(() -> { if (valid()) property(name, value); });
        }
        void property(String name, Object value) {
            if (value == null || value instanceof String) {
                for (String property : DECODER_PROPERTIES) {
                    if (!property.equals(name)) continue;
                    setDecoderProperty(name, (String) value);
                    publishDecoder();
                    return;
                }
            }
            if ("audio-delay".equals(name) || "audio-pitch-correction".equals(name)) {
                refreshAudioSoon();
                return;
            }
            for (String property : AUDIO_PROPERTIES) {
                if (property.equals(name)) { refreshAudioSoon(); return; }
            }
            if ("aid".equals(name) || "speed".equals(name)) refreshAudioSoon();
            if ("track-list".equals(name) || "track-list/count".equals(name)
                    || "aid".equals(name) || "vid".equals(name) || "sid".equals(name) || "secondary-sid".equals(name)) {
                if ("vid".equals(name)) refreshDecoder();
                refreshTracksSoon();
                return;
            }
            if ("osd-height".equals(name)) {
                try { applySubtitleStyle(); }
                catch (RuntimeException | LinkageError error) { request.player.subtitleError("Subtitle layout update failed"); }
                return;
            }
            MpvPlayer player = request.player;
            if (value instanceof Number) {
                double number = ((Number) value).doubleValue();
                if (Double.isNaN(number) || Double.isInfinite(number)) return;
                switch (name) {
                    case "time-pos": player.positionMs = millis(number); break;
                    case "duration":
                        player.durationMs = millis(number);
                        if (seekabilityUnknown) {
                            player.seekable = player.durationMs > 0;
                            applySeek();
                        }
                        break;
                    case "speed": if (number > 0) player.speed = (float) number; break;
                    case "cache-speed": player.tcpSpeed = (long) Math.max(0, number); break;
                    case "demuxer-cache-time": cacheTime = Math.max(0, number); break;
                    case "width": width = (int) number; notifySize(); break;
                    case "height": height = (int) number; notifySize(); break;
                    case "video-params/rotate":
                        int next = (int) number;
                        if (next != rotation) {
                            rotation = next;
                            notify(listener -> listener.onInfo(MEDIA_INFO_VIDEO_ROTATION_CHANGED, next));
                        }
                        break;
                    default: break;
                }
                if (player.durationMs > 0) {
                    double end = Math.max(player.positionMs, cacheTime * 1000.0);
                    player.bufferedPercent = (int) Math.min(100, end * 100 / player.durationMs);
                }
            } else if (value instanceof Boolean) {
                boolean flag = (Boolean) value;
                if ("pause".equals(name)) paused = flag;
                else if ("seekable".equals(name)) {
                    seekabilityUnknown = false;
                    player.seekable = flag;
                    if (flag) applySeek();
                }
                else if ("paused-for-cache".equals(name) && loaded) setBuffering(flag);
            }
            player.playing = loaded && !paused && !completed && !failed && !stopping;
        }
        void notifySize() {
            if (width <= 0 || height <= 0) return;
            int w = width, h = height;
            notify(listener -> listener.onVideoSizeChanged(w, h));
        }
        void setBuffering(boolean value) {
            if (buffering == value) return;
            buffering = value;
            notify(listener -> listener.onInfo(value ? MEDIA_INFO_BUFFERING_START : MEDIA_INFO_BUFFERING_END,
                    request.player.bufferedPercent));
        }
        @Override public void onEndFile(int reason, int error, String message) {
            callback(() -> {
                if (!valid()) return;
                if (error < 0 || reason == 4) { fail("end_file reason=" + reason + " code=" + error); stop(); }
                else if (reason == 0 && !completed && !request.player.looping) {
                    completed = true;
                    request.player.playing = false;
                    notify(PlayerEventListener::onCompletion);
                    Log.i(TAG, "eof id=" + id);
                }
            });
        }
        @Override public void onCommandReply(long requestId, int error, long result) {
            callback(() -> {
                if (!valid()) return;
                if (requestId < 0) {
                    if (audioReply(requestId, error)) return;
                    SubtitleReply subtitle = subtitleCommands.remove(requestId);
                    if (subtitle != null) { subtitleAction(() -> subtitle.complete(error)); refreshTracksSoon(); return; }
                    trackCommands.remove(requestId);
                    if (error < 0) Log.w(TAG, "track_selection_reply id=" + id + " request=" + requestId + " code=" + error);
                    refreshTracksSoon();
                    return;
                }
                if (error < 0) { fail("command_reply id=" + requestId + " code=" + error); stop(); }
            });
        }
    }

    /** Normalized visible video rectangle in the renderer surface; full bounds restore authored positioning. */
    public void setSubtitleViewport(float left, float top, float right, float bottom) {
        subtitlePost(() -> {
            if (!finite(left) || !finite(top) || !finite(right) || !finite(bottom)
                    || left < 0f || top < 0f || right > 1f || bottom > 1f || left >= right || top >= bottom) {
                subtitleError("Invalid subtitle viewport");
                return;
            }
            if ("Invalid subtitle viewport".equals(currentSubtitles().error)) subtitleError("");
            if (left == subtitleViewportLeft && top == subtitleViewportTop
                    && right == subtitleViewportRight && bottom == subtitleViewportBottom) return;
            subtitleViewportLeft = left;
            subtitleViewportTop = top;
            subtitleViewportRight = right;
            subtitleViewportBottom = bottom;
            if (ownsSession()) active.applySubtitleStyle();
        });
    }
}
