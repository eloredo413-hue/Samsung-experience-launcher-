package com.sehome.experience;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.WindowManager;

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pictures of apps for the Recents cards, as Samsung Experience showed them.
 *
 * Android 10 gives task screenshots only to the system, so this uses screen
 * capture (the same permission screen recorders ask for) at a third of the
 * screen size, and keeps the last picture of each app while it was in front.
 * Android shows its screen-sharing icon in the status bar while this is on.
 */
final class Thumbs {
    private static final int MAX = 14;
    private static Intent grant;
    private static int grantCode;

    private final Context ctx;
    private final Map<String, Bitmap> pics = new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) {
            return size() > MAX;
        }
    };
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread thread;
    private Image latest;
    private int w, h;

    Thumbs(Context ctx) {
        this.ctx = ctx;
    }

    /** Called by {@link ProjectionActivity} after the user allows screen capture. */
    static void granted(int code, Intent data) {
        grantCode = code;
        grant = data;
        ExperienceService s = ExperienceService.instance;
        if (s != null) s.startThumbs();
    }

    boolean running() {
        return projection != null;
    }

    boolean start() {
        if (projection != null) return true;
        if (grant == null) return false;
        try {
            MediaProjectionManager m = (MediaProjectionManager) ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection = m.getMediaProjection(grantCode, grant);
        } catch (Exception e) {
            projection = null;
        }
        grant = null; // a grant can be used once
        if (projection == null) return false;
        Point s = new Point();
        ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealSize(s);
        w = Math.max(1, s.x / 3);
        h = Math.max(1, s.y / 3);
        thread = new HandlerThread("recents-thumbs");
        thread.start();
        Handler bg = new Handler(thread.getLooper());
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader r) {
                Image img;
                try {
                    img = r.acquireLatestImage();
                } catch (Exception e) {
                    return;
                }
                if (img == null) return;
                synchronized (Thumbs.this) {
                    if (latest != null) latest.close();
                    latest = img;
                }
            }
        }, bg);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                stop();
            }
        }, bg);
        try {
            display = projection.createVirtualDisplay("se-recents", w, h,
                    ctx.getResources().getDisplayMetrics().densityDpi / 3,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, bg);
        } catch (Exception e) {
            stop();
            return false;
        }
        return true;
    }

    synchronized void stop() {
        if (display != null) display.release();
        display = null;
        if (latest != null) latest.close();
        latest = null;
        if (reader != null) reader.close();
        reader = null;
        MediaProjection p = projection;
        projection = null;
        if (p != null) {
            try {
                p.stop();
            } catch (Exception ignored) {
            }
        }
        if (thread != null) thread.quitSafely();
        thread = null;
    }

    /** Keeps what is on screen now as the picture of {@code pkg}. */
    void capture(String pkg) {
        if (pkg == null || projection == null) return;
        Bitmap b = null;
        synchronized (this) {
            if (latest == null) return;
            try {
                Image.Plane pl = latest.getPlanes()[0];
                ByteBuffer buf = pl.getBuffer();
                int pixelStride = pl.getPixelStride(), rowStride = pl.getRowStride();
                int rowPad = rowStride - pixelStride * w;
                Bitmap full = Bitmap.createBitmap(w + rowPad / pixelStride, h, Bitmap.Config.ARGB_8888);
                buf.rewind();
                full.copyPixelsFromBuffer(buf);
                b = rowPad == 0 ? full : Bitmap.createBitmap(full, 0, 0, w, h);
            } catch (Exception e) {
                return;
            }
        }
        synchronized (pics) {
            pics.put(pkg, b);
        }
    }

    Bitmap get(String pkg) {
        synchronized (pics) {
            return pics.get(pkg);
        }
    }

    void forget(String pkg) {
        synchronized (pics) {
            pics.remove(pkg);
        }
    }

    void clear() {
        synchronized (pics) {
            pics.clear();
        }
    }
}
