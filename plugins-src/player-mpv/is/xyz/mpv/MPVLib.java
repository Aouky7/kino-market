package is.xyz.mpv;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;

/** FongMi JNI contract. The player owns the single session on its worker thread. */
public final class MPVLib {
    private static final String TAG = "KoreMPV";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile ListenerRegistration registration;
    private static boolean librariesLoaded;

    private MPVLib() {}

    public interface Listener {
        default void onEvent(int eventId) {}
        default void onEndFile(int reason, int error, String message) {}
        default void onCommandReply(long requestId, int error, long result) {}
        default void onProperty(String name, Object value) {}
        default void onLog(String prefix, int level, String text) {}
    }

    private static final class ListenerRegistration {
        final Listener listener;
        ListenerRegistration(Listener listener) { this.listener = listener; }
    }

    private interface Callback { void deliver(Listener listener); }

    /** Replacing a registration also invalidates its already queued callbacks. */
    public static void setListener(Listener listener) {
        registration = listener == null ? null : new ListenerRegistration(listener);
    }

    /** Bootstrap installs these aliases in this class loader's native library path. */
    public static synchronized void loadLibraries() {
        if (librariesLoaded) return;
        for (String name : new String[]{"mpv_cxx_rt", "mpvffm", "mpv", "mpvjni"}) {
            System.loadLibrary(name);
        }
        librariesLoaded = true;
        Log.i(TAG, "native_libraries_loaded");
    }

    /** The MPV 1.2.0 bridge resolves this static method at create(); Kore has no CENC key source yet. */
    public static byte[] resolveCencKey(String request, byte[] keyId) {
        return null;
    }

    private static void dispatch(Callback callback) {
        ListenerRegistration expected = registration;
        if (expected == null) return;
        MAIN.post(() -> {
            if (registration != expected) return;
            try { callback.deliver(expected.listener); }
            catch (RuntimeException error) { Log.e(TAG, "Listener callback failed", error); }
        });
    }

    public static native void create(Context context);
    public static native void init();
    public static native int destroy();
    public static native void attachSurface(Surface surface);
    public static native void replaceSurface(Surface surface);
    public static native void detachSurface();
    public static native void attachOsdSurface(Surface surface);
    public static native void replaceOsdSurface(Surface surface);
    public static native void detachOsdSurface();
    public static native int command(String[] command);
    public static native int enqueueCommand(long requestId, String[] command);
    public static native int enqueueCommandLongResult(long requestId, String resultName, String[] command);
    public static native int observeProperty(String name, int format);
    public static native int setOptionString(String name, String value);
    public static native Boolean getPropertyBoolean(String name);
    public static native byte[] getPropertyByteArray(String name);
    public static native Double getPropertyDouble(String name);
    public static native Integer getPropertyInt(String name);
    public static native String getPropertyString(String name);
    public static native int setPropertyBoolean(String name, boolean value);
    public static native int setPropertyDouble(String name, double value);
    public static native int setPropertyInt(String name, int value);
    public static native int setPropertyString(String name, String value);
    public static native Bitmap grabThumbnail(int dimension);
    public static native BitmapSubtitleFrame getBitmapSubtitleFrame(boolean secondary);
    public static native boolean supportsAudioPcm();
    public static native int setAudioPcmCapture(boolean enabled);
    public static native int readAudioPcm(ByteBuffer buffer, long[] frame);

    // Constructed by property.cpp with descriptor (JID[Landroid/graphics/Bitmap;)V.
    public static final class BitmapSubtitleFrame {
        public final long id;
        public final int trackId;
        public final double start;
        public final Bitmap[] images;

        public BitmapSubtitleFrame(long id, int trackId, double start, Bitmap[] images) {
            this.id = id;
            this.trackId = trackId;
            this.start = start;
            this.images = images;
        }
    }

    // Native code resolves these names and descriptors, including the overloads.
    public static void event(int eventId) {
        dispatch(listener -> listener.onEvent(eventId));
    }
    public static void eventEndFile(int reason, int error, String message) {
        dispatch(listener -> listener.onEndFile(reason, error, message));
    }
    public static void eventCommandReply(long requestId, int error, long result) {
        dispatch(listener -> listener.onCommandReply(requestId, error, result));
    }
    public static void eventCommandReply(long requestId, int error) {
        eventCommandReply(requestId, error, 0L);
    }
    public static void eventProperty(String name) {
        dispatch(listener -> listener.onProperty(name, null));
    }
    public static void eventProperty(String name, boolean value) {
        dispatch(listener -> listener.onProperty(name, Boolean.valueOf(value)));
    }
    public static void eventProperty(String name, long value) {
        dispatch(listener -> listener.onProperty(name, Long.valueOf(value)));
    }
    public static void eventProperty(String name, double value) {
        dispatch(listener -> listener.onProperty(name, Double.valueOf(value)));
    }
    public static void eventProperty(String name, String value) {
        dispatch(listener -> listener.onProperty(name, value));
    }
    public static void logMessage(String prefix, int level, String text) {
        dispatch(listener -> listener.onLog(prefix, level, text));
    }

    public interface Stream {
        int read(ByteBuffer buffer);
        long seek(long offset);
        long size();
        void cancel();
        void close();
    }

    public static Stream openStream(String uri) {
        // shortcut: direct URL/file playback only; implement the ISO stream bridge when adding ISO support.
        return null;
    }
}
