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
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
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
 * The phone's back camera, made to behave like the camera of the phone the version ran on, for
 * the old Camera app (see {@link ShellWatch} and {@link PhoneView#setCamera}).
 *
 * <p>Each picture goes through a model of the period camera, in this order: lens (soft corners,
 * colour fringes, focus), sensor (exposure that adjusts slowly and runs out in dim light, then
 * gain and its noise, fixed-pattern noise in the shadows, light fall-off), and processing
 * (colour matrix, white balance, clipped highlights, crushed shadows, contrast, and a 16-bit
 * preview or a small, sharpened, compressed JPEG).
 */
final class CameraFeed {
    /** How a period camera behaved. Distances are fractions of the picture's long side. */
    static final class Look {
        String name;
        int previewLong, fps;          // preview size (long side) and best frame rate
        int stillW, stillH, jpeg;      // photo size (landscape) and JPEG quality
        float[] matrix;                // camera RGB -> output RGB, white balance included
        float exposure;                // exposure bias, stops (the old phones ran bright)
        float black, flare;            // crushed shadows, veiling glare (linear)
        float contrast;                // S-curve strength
        float shot, read, fpn, chroma; // noise: photon, read-out, column pattern, colour share
        float maxExpStops, maxGainStops, aeLag;
        float vignette, ca, blur, corner, sharpen, soft;
        boolean autofocus;
        int shutterLagMs;
        Look() {}
    }

    /**
     * Google Sooner (HTC EXCA 300), the 2006-07 prototype the m3 and m5 builds ran on: a 1.3 MP
     * fixed-focus sensor with no flash, a 320 x 240 screen and an OMAP850. Cool, flat, grainy and
     * slow; strong fall-off and colour fringes from a tiny plastic lens.
     */
    static final Look SOONER = new Look();
    /** HTC Dream / T-Mobile G1 (Android 0.9 to 1.1): 3.2 MP autofocus, no flash. Warm, soft. */
    static final Look DREAM = new Look();
    /** HTC Magic / myTouch 3G (Android 1.5): the same 3.2 MP class of sensor, better tuned. */
    static final Look MAGIC = new Look();
    static {
        Look l = SOONER;
        l.name = "Google Sooner: 1.3 MP fixed focus";
        l.previewLong = 240; l.fps = 10; l.stillW = 1280; l.stillH = 1024; l.jpeg = 60;
        l.matrix = colour(0.93f, 1.00f, 1.14f, 0.68f, 0.06f);
        l.exposure = 0.35f; l.black = 0.025f; l.flare = 0.030f; l.contrast = 0.30f;
        l.shot = 0.0014f; l.read = 0.00005f; l.fpn = 0.003f; l.chroma = 0.55f;
        l.maxExpStops = 2.5f; l.maxGainStops = 2.0f; l.aeLag = 1.3f;
        l.vignette = 0.55f; l.ca = 0.010f; l.blur = 0.0022f; l.corner = 0.0040f; l.sharpen = 0.9f; l.soft = 0.25f;
        l.autofocus = false; l.shutterLagMs = 900;

        l = DREAM;
        l.name = "HTC Dream (G1): 3.2 MP autofocus";
        l.previewLong = 320; l.fps = 15; l.stillW = 2048; l.stillH = 1536; l.jpeg = 78;
        l.matrix = colour(1.07f, 1.02f, 0.84f, 0.84f, 0.03f);
        l.exposure = 0.25f; l.black = 0.015f; l.flare = 0.018f; l.contrast = 0.22f;
        l.shot = 0.0008f; l.read = 0.00003f; l.fpn = 0.0015f; l.chroma = 0.45f;
        l.maxExpStops = 3.0f; l.maxGainStops = 2.5f; l.aeLag = 0.9f;
        l.vignette = 0.40f; l.ca = 0.007f; l.blur = 0.0014f; l.corner = 0.0032f; l.sharpen = 0.5f; l.soft = 0.30f;
        l.autofocus = true; l.shutterLagMs = 1500;

        l = MAGIC;
        l.name = "HTC Magic: 3.2 MP autofocus";
        l.previewLong = 400; l.fps = 15; l.stillW = 2048; l.stillH = 1536; l.jpeg = 85;
        l.matrix = colour(1.03f, 1.01f, 0.93f, 0.92f, 0.02f);
        l.exposure = 0.15f; l.black = 0.010f; l.flare = 0.012f; l.contrast = 0.18f;
        l.shot = 0.0006f; l.read = 0.00002f; l.fpn = 0.0009f; l.chroma = 0.40f;
        l.maxExpStops = 3.0f; l.maxGainStops = 3.0f; l.aeLag = 0.7f;
        l.vignette = 0.30f; l.ca = 0.005f; l.blur = 0.0010f; l.corner = 0.0024f; l.sharpen = 0.6f; l.soft = 0.20f;
        l.autofocus = true; l.shutterLagMs = 1200;
    }

    /** White balance, saturation and a green-to-yellow hue lean (cheap colour filters) as one matrix. */
    private static float[] colour(float wr, float wg, float wb, float sat, float skew) {
        float[] lum = {0.2126f, 0.7152f, 0.0722f};
        float[] w = {wr, wg, wb};
        float[] m = new float[9];
        for (int r = 0; r < 3; r++)
            for (int c = 0; c < 3; c++)
                m[r * 3 + c] = w[r] * (lum[c] * (1 - sat) + (r == c ? sat : 0));
        m[1] += skew;          // red picks up some green: greens go yellow, skin goes orange
        m[0 * 3 + 0] -= skew;
        return m;
    }

    static Look lookFor(Versions.Version v) {
        if (v.phone == Versions.PHONE_SDK) return SOONER;
        return v.phone == Versions.PHONE_MAGIC ? MAGIC : DREAM;
    }

    interface Sink { void frame(int[] argb, int w, int h); }
    interface Done { void saved(String name, Exception error); }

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
    private long lastFrame, lastAe;
    private static final float[] GAUSS = new float[65536];
    static { Random r = new Random(1); for (int i = 0; i < GAUSS.length; i++) GAUSS[i] = (float) r.nextGaussian(); }
    private int seed = (int) System.nanoTime() | 1;
    /** A fast normally distributed number (xorshift into a table). */
    private float gauss() { int x = seed; x ^= x << 13; x ^= x >>> 17; x ^= x << 5; seed = x; return GAUSS[x & 0xFFFF]; }
    private final float[] fpnCols = new float[4096];

    // the two latest camera images as Y/U/V planes (the older one for motion blur in dim light)
    private byte[] y, u, v, py, pu, pv;
    private int yw, yh, yRow, uvRow, uvPix;
    private final Object lock = new Object();

    // light and exposure: stops of light below "good light" (1/100 s at ISO 100)
    private volatile float sceneStops = 2f;   // as measured by the phone's own camera now
    private float aeStops = Float.NaN;        // what the period camera has adjusted to so far
    // focus: extra blur (fraction of long side) while the period autofocus hunts
    private long huntStart, huntMs;

    CameraFeed(Context c, Look look, Sink sink) {
        ctx = c.getApplicationContext(); this.look = look; this.sink = sink;
        Random r = new Random(look.name.hashCode());
        for (int i = 0; i < fpnCols.length; i++) fpnCols[i] = (float) r.nextGaussian();
    }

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
        int[] afModes = ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        final boolean continuousAf = afModes != null && contains(afModes, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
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
        if (look.autofocus) hunt(900);   // the old camera finds focus when it opens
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
                                // a sharp, clean modern picture to start from; the period camera's faults are added here
                                if (continuousAf) b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                s.setRepeatingRequest(b.build(), new CameraCaptureSession.CaptureCallback() {
                                    @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) {
                                        measure(res);
                                    }
                                }, handler);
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

    private static boolean contains(int[] a, int x) { for (int i : a) if (i == x) return true; return false; }

    void stop() {
        try { if (capture != null) capture.close(); } catch (Exception ignored) {}
        try { if (device != null) device.close(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        if (thread != null) thread.quitSafely();
        capture = null; device = null; reader = null;
    }

    /** Holds (or releases) the last frame on screen, as the old phones did while saving a photo. */
    void freeze(boolean f) { frozen = f; if (!f) shotPending = false; }

    /** A photo's shutter lag is running; the guest's preview coming back first cancels the freeze. */
    private volatile boolean shotPending;

    /**
     * Takes a photo the period way: the shutter lag (with autofocus hunting on the phones that had
     * it) runs first, the preview freezes, and the photo is processed and saved on its own thread.
     */
    void takePicture(final String versionId, final Done done) {
        final Handler h = handler;
        if (h == null) { done.saved(null, new IllegalStateException("the camera is not open")); return; }
        if (look.autofocus) hunt(look.shutterLagMs * 8 / 10);
        shotPending = true;
        h.postDelayed(new Runnable() { @Override public void run() {
            // hold the picture while it is saved, unless the old Camera app is already previewing
            // again (1.5 restarts its preview about a second after the shutter)
            if (shotPending) frozen = true;
            shotPending = false;
            new Thread("photo") { @Override public void run() {
                try { done.saved(savePhoto(versionId), null); }
                catch (Exception e) { done.saved(null, e); }
            } }.start();
        } }, look.shutterLagMs);
    }

    private void hunt(int ms) { huntStart = System.currentTimeMillis(); huntMs = ms; }

    /** Extra blur from focus hunting now: out of focus and back, overshooting once. */
    private float huntBlur() {
        long t = System.currentTimeMillis() - huntStart;
        if (huntMs <= 0 || t >= huntMs) return 0;
        float x = (float) t / huntMs;
        return 0.010f * (float) Math.abs(Math.sin(Math.PI * x * 1.5)) * (1 - x * 0.5f);
    }

    /** How much light there is, from the exposure time and gain the modern camera chose. */
    private void measure(TotalCaptureResult r) {
        Long et = r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer iso = r.get(CaptureResult.SENSOR_SENSITIVITY);
        if (et == null || iso == null || et <= 0 || iso <= 0) return;
        double e = et.doubleValue() * iso / 1e9;  // ns x ISO; 1e9 = 1/100 s at ISO 100
        sceneStops = (float) Math.max(0, Math.log(e) / Math.log(2));
    }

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

    // ---------------------------------------------------------------- exposure

    /** The period camera's exposure: what it can do with the light there is, and how fast it adapts. */
    private static final class Exposure {
        float gainStops;   // sensor gain in use (noise grows with it)
        float bright;      // brightness factor against the modern picture (under- or over-exposure)
        float expTime;     // seconds
        float smear;       // share of the previous frame mixed in (motion blur from long exposures)
    }

    private Exposure exposure(boolean adapt) {
        float scene = sceneStops;
        long now = System.currentTimeMillis();
        if (Float.isNaN(aeStops)) aeStops = scene;
        else if (adapt) {
            float dt = Math.min(1f, (now - lastAe) / 1000f);
            aeStops += (scene - aeStops) * (1f - (float) Math.exp(-dt / look.aeLag));
        }
        lastAe = now;
        Exposure e = new Exposure();
        float expStops = Math.min(aeStops, look.maxExpStops);
        e.gainStops = Math.max(0, Math.min(aeStops - expStops, look.maxGainStops));
        float under = Math.max(0, scene - look.maxExpStops - look.maxGainStops);   // out of exposure and gain
        float lag = Math.max(-2f, Math.min(2f, Math.min(aeStops, look.maxExpStops + look.maxGainStops)
                - Math.min(scene, look.maxExpStops + look.maxGainStops)));          // still set for other light
        e.bright = (float) Math.pow(2, look.exposure + lag - under);
        e.expTime = 0.01f * (float) Math.pow(2, expStops);
        e.smear = Math.max(0, Math.min(0.55f, (e.expTime - 1 / 30f) * 6f));
        return e;
    }

    // ---------------------------------------------------------------- frames

    private void onImage(Image img) {
        Image.Plane[] p = img.getPlanes();
        synchronized (lock) {
            yw = img.getWidth(); yh = img.getHeight();
            yRow = p[0].getRowStride(); uvRow = p[1].getRowStride(); uvPix = p[1].getPixelStride();
            byte[] t;
            t = py; py = y; y = grab(p[0].getBuffer(), t);
            t = pu; pu = u; u = grab(p[1].getBuffer(), t);
            t = pv; pv = v; v = grab(p[2].getBuffer(), t);
        }
        long now = System.currentTimeMillis();
        Exposure e = exposure(true);
        // long exposures in dim light slow the preview down
        float fps = Math.min(look.fps, Math.max(3f, 1f / e.expTime));
        if (frozen || now - lastFrame < 1000f / fps) return;
        lastFrame = now;
        // Portrait preview at the period's resolution, cropped to the screen's 2:3 and shown in
        // 16-bit colour like the old screens; the view scales it up with hard edges.
        int ph = look.previewLong, pw = ph * 2 / 3;
        int[] out = new int[pw * ph];
        render(out, pw, ph, false, e, huntBlur(), true);
        sink.frame(out, pw, ph);
    }

    private static byte[] grab(ByteBuffer b, byte[] into) {
        b.rewind();
        if (into == null || into.length != b.remaining()) into = new byte[b.remaining()];
        b.get(into);
        return into;
    }

    // ---------------------------------------------------------------- the period camera

    private static final float[] TO_LIN = new float[1024];
    private static final int[] TO_GAMMA = new int[4097];
    static {
        for (int i = 0; i < TO_LIN.length; i++) TO_LIN[i] = (float) Math.pow(i / 1023.0, 2.2);
        for (int i = 0; i < TO_GAMMA.length; i++) TO_GAMMA[i] = (int) Math.round(255 * Math.pow(i / 4096.0, 1 / 2.2));
    }

    private static float lin(float g) {
        int i = (int) (g * (1023f / 255f));
        return TO_LIN[i < 0 ? 0 : i > 1023 ? 1023 : i];
    }

    private final float[] s = new float[3];

    /** Camera colour (0..255, gamma) at a point of the sensor image, nearest pixel, with the older frame mixed in. */
    private void sample(float sx, float sy, float smear, float[] acc, int ch) {
        int x = (int) (sx * yw), yy = (int) (sy * yh);
        x = x < 0 ? 0 : x >= yw ? yw - 1 : x;
        yy = yy < 0 ? 0 : yy >= yh ? yh - 1 : yy;
        int yi = yy * yRow + x, ci = (yy / 2) * uvRow + (x / 2) * uvPix;
        float Y = y[yi] & 0xFF, U = (ci < u.length ? u[ci] & 0xFF : 128) - 128, V = (ci < v.length ? v[ci] & 0xFF : 128) - 128;
        if (smear > 0 && py != null && py.length == y.length && pu.length == u.length) {
            Y += ((py[yi] & 0xFF) - Y) * smear;
            U += ((ci < pu.length ? pu[ci] & 0xFF : 128) - 128 - U) * smear;
            V += ((ci < pv.length ? pv[ci] & 0xFF : 128) - 128 - V) * smear;
        }
        float c = ch == 0 ? Y + 1.402f * V : ch == 1 ? Y - 0.344f * U - 0.714f * V : Y + 1.772f * U;
        acc[ch] += c;
    }

    /** Camera colour channel at upright-portrait position (qu, qv). */
    private float sensorSample(float qu, float qv, float smear, int ch) {
        float sx, sy;
        switch (sensor) {
            case 90: sx = qv; sy = 1f - qu; break;
            case 270: sx = 1f - qv; sy = qu; break;
            case 180: sx = 1f - qu; sy = 1f - qv; break;
            default: sx = qu; sy = qv;
        }
        s[ch] = 0;
        sample(sx, sy, smear, s, ch);
        return s[ch];
    }

    private float[] planeR, planeG, planeB, planeT;

    /**
     * Fills out (w x h) with the period camera's picture. Portrait: upright for a phone held
     * upright. Landscape: the photo, upright for the phone turned left, as the old Camera app is
     * held. Either is cropped from the middle of the sensor to w:h.
     */
    private void render(int[] out, int w, int h, boolean landscape, Exposure e, float hunt, boolean preview) {
        synchronized (lock) {
            if (y == null) return;
            Look l = look;
            int n = w * h;
            if (planeR == null || planeR.length < n) { planeR = new float[n]; planeG = new float[n]; planeB = new float[n]; planeT = new float[n]; }
            float[] R = planeR, G = planeG, B = planeB;
            float srcAspect = landscape ? (float) Math.max(yw, yh) / Math.min(yw, yh) : (float) Math.min(yw, yh) / Math.max(yw, yh);
            float outAspect = (float) w / h;
            float cropX = Math.min(1f, outAspect / srcAspect), cropY = Math.min(1f, srcAspect / outAspect);
            float diag = 0.25f * (outAspect * outAspect + 1);
            // lens, 1: colour fringes (red and blue focused at slightly different sizes); sampled
            // without filtering, so a small preview aliases like the old sensors' skipped read-out
            for (int j = 0; j < h; j++) {
                float oy = (j + 0.5f) / h - 0.5f;
                for (int i = 0; i < w; i++) {
                    float ox = (i + 0.5f) / w - 0.5f;
                    float r2 = (ox * ox * outAspect * outAspect + oy * oy) / diag;   // 0 centre, 1 corners
                    int o = j * w + i;
                    for (int ch = 0; ch < 3; ch++) {
                        float k = 1f + (ch == 0 ? l.ca : ch == 2 ? -l.ca : 0) * r2;
                        float px = 0.5f + ox * cropX * k, py2 = 0.5f + oy * cropY * k;
                        float c = landscape ? sensorSample(1f - py2, px, e.smear, ch) : sensorSample(px, py2, e.smear, ch);
                        if (ch == 0) R[o] = c; else if (ch == 1) G[o] = c; else B[o] = c;
                    }
                }
            }
            // lens, 2: focus (and autofocus hunting) over the whole picture, then soft corners
            int outLong = Math.max(w, h);
            float focus = (l.blur + hunt) * outLong;
            if (focus >= 0.5f) { blur(R, w, h, focus); blur(G, w, h, focus); blur(B, w, h, focus); }
            float corner = l.corner * outLong;
            if (corner >= 0.5f) {
                float[] T = planeT;
                float[][] chans = {R, G, B};
                for (float[] c : chans) {
                    System.arraycopy(c, 0, T, 0, n);
                    blur(T, w, h, corner);
                    for (int j = 0; j < h; j++) {
                        float oy = (j + 0.5f) / h - 0.5f;
                        for (int i = 0; i < w; i++) {
                            float ox = (i + 0.5f) / w - 0.5f;
                            float r2 = (ox * ox * outAspect * outAspect + oy * oy) / diag;
                            int o = j * w + i;
                            c[o] += (T[o] - c[o]) * r2 * r2;
                        }
                    }
                }
            }
            // sensor and processing
            float noiseGain = (float) Math.pow(2, 0.5 * e.gainStops);
            float[] m = l.matrix;
            float fpn = l.fpn * noiseGain;
            for (int j = 0; j < h; j++) {
                float oy = (j + 0.5f) / h - 0.5f;
                for (int i = 0; i < w; i++) {
                    float ox = (i + 0.5f) / w - 0.5f;
                    float r2 = (ox * ox * outAspect * outAspect + oy * oy) / diag;
                    int o = j * w + i;
                    // to linear light: exposure and light fall-off
                    float gain = e.bright * (1f - l.vignette * r2);
                    float r = lin(R[o]) * gain, g = lin(G[o]) * gain, b = lin(B[o]) * gain;
                    // noise: photon and read-out noise grow with gain; a column pattern in the shadows
                    float L = 0.2126f * r + 0.7152f * g + 0.0722f * b;
                    float sigma = (float) Math.sqrt(l.shot * Math.max(0, L) + l.read) * noiseGain;
                    float nl = gauss() * sigma * (1 - l.chroma) + fpnCols[i & 4095] * fpn * Math.max(0, 1 - L * 10);
                    float cs = sigma * l.chroma;
                    r += nl + gauss() * cs;
                    g += nl + gauss() * cs * 0.7f;
                    b += nl + gauss() * cs * 1.3f;
                    // the sensor clips each channel: blown skies and highlights shift colour
                    r = r > 1 ? 1 : r; g = g > 1 ? 1 : g; b = b > 1 ? 1 : b;
                    // colour matrix and white balance, then glare, crushed blacks, contrast, gamma
                    float rr = m[0] * r + m[1] * g + m[2] * b;
                    float gg = m[3] * r + m[4] * g + m[5] * b;
                    float bb = m[6] * r + m[7] * g + m[8] * b;
                    int px = 0xFF000000 | (tone(rr, l) << 16) | (tone(gg, l) << 8) | tone(bb, l);
                    out[o] = preview ? px & 0xFFF8FCF8 : px;   // the preview in RGB565, as the old screens showed it
                }
            }
        }
    }

    private float[] line;

    /** A soft blur of about the given radius: three box passes each way (close to a Gaussian). */
    private void blur(float[] a, int w, int h, float radius) {
        int r = Math.max(1, Math.round(radius / 1.7f));
        int len = Math.max(w, h);
        if (line == null || line.length < len) line = new float[len];
        for (int pass = 0; pass < 3; pass++) {
            for (int j = 0; j < h; j++) box(a, j * w, 1, w, r);
            for (int i = 0; i < w; i++) box(a, i, w, h, r);
        }
    }

    /** Running-sum box filter of radius r along one row or column (ends clamped). */
    private void box(float[] a, int start, int step, int count, int r) {
        float[] t = line;
        for (int i = 0; i < count; i++) t[i] = a[start + i * step];
        float sum = 0;
        for (int i = -r; i <= r; i++) sum += t[Math.max(0, Math.min(count - 1, i))];
        float inv = 1f / (2 * r + 1);
        for (int i = 0; i < count; i++) {
            a[start + i * step] = sum * inv;
            sum += t[Math.min(count - 1, i + r + 1)] - t[Math.max(0, i - r)];
        }
    }

    /** Linear value to 0..255: glare lifts blacks, the black level crushes them, a soft S-curve, gamma. */
    private static int tone(float x, Look l) {
        x = (x + l.flare) / (1 + l.flare);
        x = (x - l.black) / (1 - l.black);
        if (x <= 0) return 0;
        if (x >= 1) return 255;
        int gm = TO_GAMMA[(int) (x * 4096)];
        float g = gm / 255f;
        g = g + l.contrast * g * (1 - g) * (2 * g - 1);      // S-curve around mid grey
        return (int) (g <= 0 ? 0 : g >= 1 ? 255 : g * 255);
    }

    // ---------------------------------------------------------------- photos

    /** Saves a photo in the period's size and quality to Pictures/Early Android. Returns its name. */
    String savePhoto(String versionId) throws Exception {
        int w = look.stillW, h = look.stillH;
        // The sensor's detail: rendered smaller and enlarged, then sharpened the way the phones'
        // processing did (bright edges, halos), then a period JPEG.
        int rw = Math.max(160, (int) (w * (1f - look.soft))), rh = rw * h / w;
        int[] px = new int[rw * rh];
        Exposure e = exposure(false);
        e.smear = Math.min(0.6f, e.smear * 1.5f);       // hand shake over a long exposure
        render(px, rw, rh, true, e, 0, false);
        synchronized (lock) { planeR = planeG = planeB = planeT = null; }   // tens of MB; the preview makes its own again
        Bitmap small = Bitmap.createBitmap(px, rw, rh, Bitmap.Config.ARGB_8888);
        Bitmap full = Bitmap.createScaledBitmap(small, w, h, true);
        small.recycle();
        if (look.sharpen > 0) sharpen(full, look.sharpen);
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
        full.recycle();
        return name;
    }

    /** Unsharp mask with a 3 x 3 box, row by row (keeps memory to a few rows). */
    private static void sharpen(Bitmap b, float amount) {
        int w = b.getWidth(), h = b.getHeight();
        int[] a = new int[w], m = new int[w], z = new int[w], o = new int[w];
        b.getPixels(a, 0, w, 0, 0, w, 1);
        System.arraycopy(a, 0, m, 0, w);
        for (int j = 0; j < h; j++) {
            b.getPixels(z, 0, w, 0, Math.min(h - 1, j + 1), w, 1);
            for (int i = 0; i < w; i++) {
                int i0 = Math.max(0, i - 1), i1 = Math.min(w - 1, i + 1);
                int c = m[i], res = 0xFF000000;
                for (int sh = 16; sh >= 0; sh -= 8) {
                    int sum = 0;
                    sum += ((a[i0] >> sh) & 255) + ((a[i] >> sh) & 255) + ((a[i1] >> sh) & 255);
                    sum += ((m[i0] >> sh) & 255) + ((m[i] >> sh) & 255) + ((m[i1] >> sh) & 255);
                    sum += ((z[i0] >> sh) & 255) + ((z[i] >> sh) & 255) + ((z[i1] >> sh) & 255);
                    int v = (c >> sh) & 255;
                    int nv = (int) (v + amount * (v - sum / 9f));
                    res |= (nv < 0 ? 0 : nv > 255 ? 255 : nv) << sh;
                }
                o[i] = res;
            }
            b.setPixels(o, 0, w, 0, j, w, 1);
            int[] t = a; a = m; m = z; z = t;
        }
    }
}
