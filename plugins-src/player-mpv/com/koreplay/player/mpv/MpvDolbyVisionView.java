package com.koreplay.player.mpv;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Display;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.github.tvbox.osc.player.render.SurfaceRenderView;

import xyz.doikki.videoplayer.player.AbstractPlayer;
import xyz.doikki.videoplayer.render.IRenderView;
import xyz.doikki.videoplayer.render.RenderViewFactory;

/** The video is still a SurfaceRenderView for PixelCopy. Doikki adds/removes the pair as one view. */
final class MpvDolbyVisionView extends SurfaceRenderView {
    private final FrameLayout frame;
    private final SurfaceView osd;
    private MpvPlayer player;
    private Surface videoSurface, osdSurface;
    private boolean waiting;
    private final Runnable startWithoutOverlay = () -> {
        waiting = false;
        bind(true);
    };

    static MpvDolbyVision.Screen windowScreen(Context context) {
        try {
            WindowManager windows = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            return screen(windows == null ? null : windows.getDefaultDisplay());
        } catch (RuntimeException ignored) {
            return MpvDolbyVision.Screen.UNKNOWN;
        }
    }

    static MpvDolbyVision.Screen screen(Display display) {
        if (Build.VERSION.SDK_INT < 24 || display == null) return MpvDolbyVision.Screen.UNKNOWN;
        try {
            if (!display.isValid()) return MpvDolbyVision.Screen.UNKNOWN;
            Display.HdrCapabilities caps = display.getHdrCapabilities();
            boolean dv = false, plus = false;
            int[] types = caps.getSupportedHdrTypes();
            for (int type : types) {
                if (type == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) dv = true;
                if (Build.VERSION.SDK_INT >= 29 && type == Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS) plus = true;
            }
            return new MpvDolbyVision.Screen(dv, plus, types.length == 0 ? 0 : caps.getDesiredMaxLuminance());
        } catch (RuntimeException ignored) {
            // Display removed during startup: stay on the configured renderer.
            return MpvDolbyVision.Screen.UNKNOWN;
        }
    }

    static final class Factory extends RenderViewFactory {
        @Override public IRenderView createRenderView(Context context) {
            return new MpvDolbyVisionView(context);
        }
    }

    private MpvDolbyVisionView(Context context) {
        super(context);
        osd = new SurfaceView(context);
        osd.setZOrderMediaOverlay(true);
        osd.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        osd.getHolder().addCallback(this);
        osd.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        frame = new FrameLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(widthSpec, heightSpec);
                // Follow the actual scaled/cropped video, not the full window.
                osd.measure(MeasureSpec.makeMeasureSpec(MpvDolbyVisionView.this.getMeasuredWidth(), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(MpvDolbyVisionView.this.getMeasuredHeight(), MeasureSpec.EXACTLY));
            }
        };
        frame.addView(this, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        frame.addView(osd, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
    }

    @Override public View getView() { return frame; }

    @Override public void setVideoRotation(int degree) {
        super.setVideoRotation(degree);
        osd.setRotation(degree);
    }

    @Override public void attachToPlayer(AbstractPlayer target) {
        if (!(target instanceof MpvPlayer)) {
            super.attachToPlayer(target);
            return;
        }
        player = (MpvPlayer) target;
        bind(false);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (holder == getHolder()) {
            super.surfaceCreated(holder);
            videoSurface = holder.getSurface();
        } else {
            osdSurface = holder.getSurface();
        }
        bind(false);
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (holder == getHolder()) super.surfaceChanged(holder, format, width, height);
        if (player != null && holder == osd.getHolder()) player.setOsdSize(width, height);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (holder == getHolder()) {
            super.surfaceDestroyed(holder);
            videoSurface = null;
        } else {
            osdSurface = null;
            // Release the old surface immediately, even while waiting for its replacement.
            if (player != null) player.clearOsdSurface();
        }
        bind(false);
    }

    private void bind(boolean timedOut) {
        if (player == null) return;
        if (videoSurface != null && osdSurface == null && !timedOut) {
            // Surface callbacks may arrive in either order. Never block preparation indefinitely.
            if (!waiting) waiting = postDelayed(startWithoutOverlay, 600);
            if (waiting) return;
        }
        removeCallbacks(startWithoutOverlay);
        waiting = false;
        boolean bound = videoSurface != null;
        player.setSurfaces(videoSurface, bound ? osdSurface : null,
                bound ? screen(getDisplay()) : MpvDolbyVision.Screen.UNKNOWN);
    }

    @Override public void release() {
        removeCallbacks(startWithoutOverlay);
        getHolder().removeCallback(this);
        osd.getHolder().removeCallback(this);
        if (player != null) player.setSurfaces(null, null, MpvDolbyVision.Screen.UNKNOWN);
        player = null;
        videoSurface = osdSurface = null;
        super.release();
    }
}
