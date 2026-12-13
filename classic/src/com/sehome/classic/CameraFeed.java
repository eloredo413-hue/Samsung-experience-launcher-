package com.sehome.classic;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.MediaStore;
import android.util.Size;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;

/**
 * The phone's back camera, made to look like the camera of the version's era, for the old
 * Camera app (see {@link ShellWatch} and {@link PhoneView#setCamera}).
 */
final class CameraFeed {
    /** How a period camera looked. */
    static final class Look {
        final String name;
        final int previewLong;     // preview resolution, long side (the screen is 320 x 480)
        final int fps;
        final int stillW, stillH;  // photo size, landscape
        final int jpeg;            // JPEG quality
        final float sat, contrast, lift, noise, vignette, soft;
        final float r, g, b;       // white balance
        Look(String name, int previewLong, int fps, int stillW, int stillH, int jpeg, float sat, float contrast,
             float lift, float noise, float vignette, float soft, float r, float g, float b) {
            this.name = name; this.previewLong = previewLong; this.fps = fps; this.stillW = stillW; this.stillH = stillH;
            this.jpeg = jpeg; this.sat = sat; this.contrast = contrast; this.lift = lift; this.noise = noise;
            this.vignette = vignette; this.soft = soft; this.r = r; this.g = g; this.b = b;
        }
    }

    /** 2007 to early 2008: the SDKs' QCIF stand-in camera and the first prototype phones. */
    static final Look PROTOTYPE = new Look("2007 prototype camera: QCIF preview, VGA photos", 176, 10,
            640, 480, 55, 0.70f, 0.85f, 18, 22, 0.55f, 0.0f, 0.95f, 1.00f, 1.10f);
    /** Aug 2008 to early 2009: HTC Dream / T-Mobile G1, 3.2 MP, slow and warm. */
    static final Look DREAM = new Look("HTC Dream (G1): 3.2 MP, soft, warm", 240, 12,
            2048, 1536, 70, 0.85f, 0.92f, 10, 11, 0.40f, 0.55f, 1.06f, 1.03f, 0.86f);
    /** Spring 2009: HTC Magic, 3.2 MP autofocus, a little cleaner. */
    static final Look MAGIC = new Look("HTC Magic: 3.2 MP autofocus", 320, 15,
            2048, 1536, 82, 0.92f, 0.97f, 6, 7, 0.30f, 0.35f, 1.03f, 1.01f, 0.93f);

    static Look lookFor(Versions.Version v) {
        if (v.phone == Versions.PHONE_SDK) return PROTOTYPE;
        return v.phone == Versions.PHONE_MAGIC ? MAGIC : DREAM;
    }

    interface Sink { void frame(int[] argb, int w, int h); }

    private final Context ctx;
    private final Look look;
    private final Sink sink;
    private HandlerThread thread;
    private Handler handler;
    private CameraDevice device;
    private CameraCaptureSession capture;
    private ImageReader reader;
    private int sensor;                    // sensor orientation, degrees
    private volatile boolean frozen;
    private long lastFrame;
    private final Random rnd = new Random();
    // the latest camera image as Y/U/V planes, kept for the photo
    private byte[] y, u, v;
    private int yw, yh, yRow, uvRow, uvPix;
    private final Object lock = new Object();

    CameraFeed(Context c, Look look, Sink sink) { ctx = c.getApplicationContext(); this.look = look; this.sink = sink; }

    void start() throws Exception {
        CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        String id = null;
        for (String c : cm.getCameraIdList()) {
            Integer f = cm.getCameraCharacteristics(c).get(CameraCharacteristics.LENS_FACING);
            if (f != null && f == CameraCharacteristics.LENS_FACING_BACK) { id = c; break; }
        }
        if (id == null) id = cm.getCameraIdList()[0];
        CameraCharacteristics ch = cm.getCameraCharacteristics(id);
        Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
        sensor = so == null ? 90 : so;
        StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size best = pick(map.getOutputSizes(ImageFormat.YUV_420_888));
        thread = new HandlerThread("camera");
        thread.start();
        handler = new Handler(thread.getLooper());
        reader = ImageReader.newInstance(best.getWidth(), best.getHeight(), ImageFormat.YUV_420_888, 2);
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader r) {
                Image img = r.acquireLatestImage();
                if (img == null) return;
                try { onImage(img); } finally { img.close(); }
            }
        }, handler);
        cm.openCamera(id, new CameraDevice.StateCallback() {
            @Override public void onOpened(CameraDevice d) {
                device = d;
                try {
                    d.createCaptureSession(Arrays.asList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            capture = s;
                            try {
                                CaptureRequest.Builder b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                b.addTarget(reader.getSurface());
                                s.setRepeatingRequest(b.build(), null, handler);
                            } catch (Exception ignored) {}
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {}
                    }, handler);
                } catch (Exception ignored) {}
            }
            @Override public void onDisconnected(CameraDevice d) { d.close(); }
            @Override public void onError(CameraDevice d, int e) { d.close(); }
        }, handler);
    }

    void stop() {
        try { if (capture != null) capture.close(); } catch (Exception ignored) {}
        try { if (device != null) device.close(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        if (thread != null) thread.quitSafely();
        capture = null; device = null; reader = null;
    }

    /** Holds the last frame on screen, as the old phones did while saving a photo. */
    void freeze(boolean f) { frozen = f; }

    private static Size pick(Size[] sizes) {
        Size best = sizes[0];
        long bestScore = Long.MAX_VALUE;
        for (Size s : sizes) {
            // about 1280 x 960, 4:3 preferred: enough for a period-sized photo, cheap to read
            long score = Math.abs((long) s.getWidth() * s.getHeight() - 1280L * 960)
                    + (Math.abs(s.getWidth() * 3 - s.getHeight() * 4) < 8 ? 0 : 400000);
            if (score < bestScore) { bestScore = score; best = s; }
        }
        return best;
    }

    private void onImage(Image img) {
        Image.Plane[] p = img.getPlanes();
        synchronized (lock) {
            yw = img.getWidth(); yh = img.getHeight();
            yRow = p[0].getRowStride(); uvRow = p[1].getRowStride(); uvPix = p[1].getPixelStride();
            y = grab(p[0].getBuffer(), y);
            u = grab(p[1].getBuffer(), u);
            v = grab(p[2].getBuffer(), v);
        }
        long now = System.currentTimeMillis();
        if (frozen || now - lastFrame < 1000 / look.fps) return;
        lastFrame = now;
        // Portrait preview at the period's resolution; the view scales it up with hard edges.
        int ph = look.previewLong, pw = ph * 2 / 3;
        int[] out = new int[pw * ph];
        render(out, pw, ph, false, look.noise);
        sink.frame(out, pw, ph);
    }

    private static byte[] grab(ByteBuffer b, byte[] into) {
        b.rewind();
        if (into == null || into.length != b.remaining()) into = new byte[b.remaining()];
        b.get(into);
        return into;
    }

    /**
     * Fills out (w x h). Portrait: upright for a phone held upright, cropped to the screen's 2:3.
     * Landscape: the photo, upright for the phone turned left, as the old Camera app is held.
     */
    private void render(int[] out, int w, int h, boolean landscape, float noise) {
        synchronized (lock) {
            if (y == null) return;
            float sensorAspect = (float) yh / yw;       // portrait width / height of the sensor image
            float crop = landscape ? 1f : Math.min(1f, (2f / 3f) / sensorAspect);
            float cx = w / 2f, cyy = h / 2f, maxd = cx * cx + cyy * cyy;
            for (int j = 0; j < h; j++) {
                for (int i = 0; i < w; i++) {
                    float pu, pv;                    // position in the upright portrait picture
                    if (landscape) { pu = 1f - (j + 0.5f) / h; pv = (i + 0.5f) / w; }
                    else { pu = 0.5f + ((i + 0.5f) / w - 0.5f) * crop; pv = (j + 0.5f) / h; }
                    float sx, sy;                    // position in the sensor image
                    switch (sensor) {
                        case 90: sx = pv; sy = 1f - pu; break;
                        case 270: sx = 1f - pv; sy = pu; break;
                        case 180: sx = 1f - pu; sy = 1f - pv; break;
                        default: sx = pu; sy = pv;
                    }
                    int x = Math.min(yw - 1, (int) (sx * yw)), yy = Math.min(yh - 1, (int) (sy * yh));
                    int Y = y[yy * yRow + x] & 0xFF;
                    int ci = (yy / 2) * uvRow + (x / 2) * uvPix;
                    int U = (ci < u.length ? u[ci] & 0xFF : 128) - 128, V = (ci < v.length ? v[ci] & 0xFF : 128) - 128;
                    float R = Y + 1.402f * V, G = Y - 0.344f * U - 0.714f * V, B = Y + 1.772f * U;
                    // period look: white balance, flatter colour and contrast, lifted blacks, noise, dark corners
                    R *= look.r; G *= look.g; B *= look.b;
                    float L = 0.299f * R + 0.587f * G + 0.114f * B;
                    R = L + (R - L) * look.sat; G = L + (G - L) * look.sat; B = L + (B - L) * look.sat;
                    R = (R - 128) * look.contrast + 128 + look.lift;
                    G = (G - 128) * look.contrast + 128 + look.lift;
                    B = (B - 128) * look.contrast + 128 + look.lift;
                    float dx = i - cx, dy = j - cyy;
                    float vig = 1f - look.vignette * (dx * dx + dy * dy) / maxd;
                    float nz = noise == 0 ? 0 : (float) rnd.nextGaussian() * noise * (1.3f - L / 255f);
                    R = R * vig + nz; G = G * vig + nz; B = B * vig + nz * 1.2f;
                    out[j * w + i] = 0xFF000000 | (clamp(R) << 16) | (clamp(G) << 8) | clamp(B);
                }
            }
        }
    }

    private static int clamp(float f) { return f < 0 ? 0 : f > 255 ? 255 : (int) f; }

    /** Saves a photo in the period's size and quality to Pictures/Early Android. Returns its name. */
    String savePhoto(String versionId) throws Exception {
        int w = look.stillW, h = look.stillH;
        // Rendered smaller, then enlarged: the period's soft optics and processing.
        float shrink = 1f - look.soft * 0.6f;
        int rw = Math.max(160, (int) (w * shrink)), rh = rw * h / w;
        int[] px = new int[rw * rh];
        render(px, rw, rh, true, look.noise * 0.7f);
        Bitmap small = Bitmap.createBitmap(px, rw, rh, Bitmap.Config.ARGB_8888);
        Bitmap full = Bitmap.createScaledBitmap(small, w, h, true);
        String name = "IMG_" + versionId + "_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                .format(new java.util.Date()) + ".jpg";
        OutputStream o;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Early Android");
            Uri uri = ctx.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            o = ctx.getContentResolver().openOutputStream(uri);
        } else {
            File d = new File(ctx.getExternalFilesDir(null), "Photos");
            d.mkdirs();
            o = new FileOutputStream(new File(d, name));
        }
        try { full.compress(Bitmap.CompressFormat.JPEG, look.jpeg, o); } finally { o.close(); }
        small.recycle();
        full.recycle();
        return name;
    }
}
