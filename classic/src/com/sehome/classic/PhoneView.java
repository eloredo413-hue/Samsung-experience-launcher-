package com.sehome.classic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Draws the emulated screen inside a phone of its era and turns touches on the screen, the
 * keys, the trackball or d-pad and the keyboard into emulator input. All phones are drawn
 * here from shapes; there are no images.
 */
final class PhoneView extends View {
    // Linux input key codes, as the kernels of these releases read them.
    static final int K_HOME = 102, K_MENU = 229, K_BACK = 158, K_CALL = 231, K_END = 107, K_SEARCH = 217,
            K_CENTER = 232, K_UP = 103, K_DOWN = 108, K_LEFT = 105, K_RIGHT = 106, K_VOLUP = 115,
            K_VOLDN = 114, K_POWER = 116, K_CAMERA = 212, K_SHIFT = 42, K_ALT = 56, K_SYM = 127,
            K_AT = 215, K_DEL = 14, K_ENTER = 28, K_SPACE = 57, K_COMMA = 51, K_DOT = 52, K_SLASH = 53;

    static final int G_NONE = 0, G_HOME = 1, G_MENU = 2, G_BACK = 3, G_SEARCH = 4, G_CALL = 5, G_END = 6,
            G_UP = 7, G_DOWN = 8, G_LEFT = 9, G_RIGHT = 10, G_POWER = 11;

    static final int SHAPE_KEY = 0, SHAPE_BALL = 1, SHAPE_SIDE = 2, SHAPE_DPAD = 3, SHAPE_SKIN = 4;

    /** Original SDK emulator phone (Google's skin), phone drawn here, or Android alone. */
    static final int STYLE_SKIN = 0, STYLE_DRAWN = 1, STYLE_ALONE = 2;

    /** Loads a skin image from the app's assets/skin folder. */
    interface Images { Bitmap load(String name); }
    static Images images;

    static final class Button {
        final RectF r;
        final int key, shape, glyph;
        final String label;
        int color, ink;
        boolean pressed;
        Bitmap img;
        Button(float l, float t, float rr, float b, int key, int shape, int glyph, String label, int color, int ink) {
            r = new RectF(l, t, rr, b);
            this.key = key; this.shape = shape; this.glyph = glyph; this.label = label;
            this.color = color; this.ink = ink;
        }
    }

    /** Coordinates are in screen pixels; the emulated screen is 320 x 480. */
    static final class Layout {
        RectF body, screen;
        float bodyRadius;
        int bodyTop, bodyBottom, chin, bezel;
        boolean chinBand;
        final List<Button> buttons = new ArrayList<Button>();
        RectF keyboard;     // keyboard deck, or null
        int keyboardColor;
        Bitmap device, keyboardImg;  // Google SDK skin images
    }

    interface Listener {
        void onMenu();
        /** The old Camera app's stand-in test pattern appeared on (or left) the screen. */
        void onTestPattern(boolean visible);
    }

    private EmuSession session;
    private final Layout layout;
    private final boolean frame, skin;
    private boolean keyboardShown;
    private final int phone;
    private Listener listener;

    private Bitmap screen;
    private final EmuSession.Frame info = new EmuSession.Frame();
    private int lastCounter = -1;
    private boolean haveFrame;
    private int backlight = 255;
    private byte[] row;

    // ---- the phone's own camera shown in place of the old Camera app's test pattern
    private volatile int[] cam;          // ARGB, camW x camH, upright for a phone held upright
    private volatile int camW, camH, camSeq;
    private int camDrawn = -1;
    private Bitmap mixed;
    private int[] mixPix;
    private short[] raw565;
    private static boolean[] KEY;

    /** Shows {@code argb} (w x h) wherever the guest draws its fake camera; null stops it. */
    void setCamera(int[] argb, int w, int h) {
        camW = w; camH = h; cam = argb; camSeq++;
        post(new Runnable() { @Override public void run() { if (pollCamera()) invalidate(); } });
    }

    /** Colors of the checkerboard and moving square of the SDK's stand-in camera (RGB565). */
    private static boolean[] key() {
        if (KEY != null) return KEY;
        boolean[] k = new boolean[65536];
        int[][] refs = {{16, 16, 16, 14}, {224, 228, 224, 14}, {136, 140, 136, 5}, {128, 128, 128, 6}, {80, 80, 80, 5}, {40, 40, 40, 5}};
        for (int v = 0; v < 65536; v++) {
            int r = (v >> 11) << 3, g = ((v >> 5) & 63) << 2, b = (v & 31) << 3;
            for (int[] q : refs)
                if (Math.abs(r - q[0]) <= q[3] && Math.abs(g - q[1]) <= q[3] && Math.abs(b - q[2]) <= q[3]) { k[v] = true; break; }
        }
        return KEY = k;
    }

    private boolean pollCamera() {
        int[] c = cam;
        if (c == null || screen == null || screen.getConfig() != Bitmap.Config.RGB_565) {
            boolean had = camDrawn != -1;
            camDrawn = -1;
            return had;
        }
        if (camDrawn == camSeq && !camDirty) return false;
        camDirty = false;
        camDrawn = camSeq;
        int w = screen.getWidth(), h = screen.getHeight(), n = w * h;
        if (mixed == null || mixed.getWidth() != w || mixed.getHeight() != h) {
            mixed = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            mixPix = new int[n];
            raw565 = new short[n];
        }
        java.nio.ShortBuffer sb = java.nio.ShortBuffer.wrap(raw565);
        screen.copyPixelsToBuffer(sb);
        boolean[] k = key();
        if (lastRaw == null || lastRaw.length != n) lastRaw = new short[n];
        if (!java.util.Arrays.equals(raw565, lastRaw)) {
            System.arraycopy(raw565, 0, lastRaw, 0, n);
            findSeeThrough(w, h, k);
        }
        int cw = camW, ch = camH;
        for (int y = 0; y < h; y++) {
            int cy = y * ch / h;
            for (int x = 0; x < w; x++) {
                int i = y * w + x, v = raw565[i] & 0xFFFF;
                if (k[v]) mixPix[i] = c[cy * cw + x * cw / w];
                else if (seeOk[v]) {
                    // a translucent menu over the test pattern: the menu's own colour plus the camera through it
                    int t = seeT[v], cam1 = c[cy * cw + x * cw / w], b = seeBase[v];
                    int r = ((b >> 16) & 255) + (((cam1 >> 16) & 255) * t >> 8);
                    int g = ((b >> 8) & 255) + (((cam1 >> 8) & 255) * t >> 8);
                    int bl = (b & 255) + ((cam1 & 255) * t >> 8);
                    mixPix[i] = 0xFF000000 | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, bl);
                }
                else mixPix[i] = 0xFF000000 | (((v >> 11) << 3) << 16) | ((((v >> 5) & 63) << 2) << 8) | ((v & 31) << 3);
            }
        }
        mixed.setPixels(mixPix, 0, w, 0, 0, w, h);
        return true;
    }
    private boolean camDirty;
    // colours (RGB565) of a translucent overlay over the test pattern: how much pattern shows
    // through (0..256), the overlay's own colour, the colour over the other stripe, and evidence
    private final int[] seeT = new int[65536], seeBase = new int[65536], seePartner = new int[65536], seeCount = new int[65536];
    private final boolean[] seeOk = new boolean[65536];
    private short[] lastRaw;

    /**
     * Finds the colours of a translucent overlay (the Camera app's side menu) over the test
     * pattern. There a pixel is overlay + t x stripe colour, and the stripes are dark (16,16,16) or
     * light (224,228,224), so across a stripe edge the colour changes by t x (208,212,208), which
     * gives t and the overlay's colour. Only edges that slant like the pattern's stripes count, and
     * both colours of a pair must agree, so opaque buttons, text and icons are left alone.
     */
    private void findSeeThrough(int w, int h, boolean[] k) {
        java.util.Arrays.fill(seeCount, 0);
        java.util.Arrays.fill(seeOk, false);
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                int v = raw565[y * w + x] & 0xFFFF;
                if (k[v]) continue;
                int other = pairRun(x, y, w, h, 1, 0, k);
                if (other < 0) other = pairRun(x, y, w, h, 0, 1, k);
                if (other < 0) continue;
                int pr = (v >> 11) << 3, pg = ((v >> 5) & 63) << 2, pb = (v & 31) << 3;
                int qr = (other >> 11) << 3, qg = ((other >> 5) & 63) << 2, qb = (other & 31) << 3;
                int dg = qg - pg;
                float t = Math.abs(dg) / 212f;
                if (t < 0.10f || t > 0.93f) continue;
                int sign = dg > 0 ? 1 : -1;
                if (Math.abs((qr - pr) - sign * t * 208) > 18 || Math.abs((qb - pb) - sign * t * 208) > 18) continue;
                // the darker of the pair lies over a dark stripe
                int kr = dg > 0 ? 16 : 224, kg = dg > 0 ? 16 : 228, kb = dg > 0 ? 16 : 224;
                int br = Math.max(0, Math.round(pr - t * kr)), bg = Math.max(0, Math.round(pg - t * kg)), bb = Math.max(0, Math.round(pb - t * kb));
                seeCount[v]++;
                seeT[v] = Math.round(t * 256);
                seeBase[v] = (br << 16) | (bg << 8) | bb;
                seePartner[v] = other;
            }
        }
        for (int v = 0; v < 65536; v++) {
            if (seeCount[v] < 5) continue;
            int o = seePartner[v];
            if (seeCount[o] < 5 || Math.abs(seeT[o] - seeT[v]) > 13) continue;
            int a = seeBase[v], b = seeBase[o];
            if (Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) > 12 || Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) > 12
                    || Math.abs((a & 255) - (b & 255)) > 12) continue;
            seeOk[v] = true;
        }
    }

    private static int near(int a, int b) {
        int dr = Math.abs((a >> 11) - (b >> 11)) * 8, dg = Math.abs(((a >> 5) & 63) - ((b >> 5) & 63)) * 4, db = Math.abs((a & 31) - (b & 31)) * 8;
        return Math.max(dr, Math.max(dg, db));
    }

    /**
     * Looks along a line (both ways) from (x, y): past pixels of its own colour, across an edge
     * that slants like the test pattern's stripes, through a run of one other colour (3 to 40
     * pixels), and back to its own colour. Returns that other colour (RGB565) or -1.
     */
    private int pairRun(int x, int y, int w, int h, int dx, int dy, boolean[] k) {
        int p = raw565[y * w + x] & 0xFFFF;
        for (int dir = -1; dir <= 1; dir += 2) {
            int cand = -1, run = 0, edge = 0;
            for (int s = 1; s <= 64; s++) {
                int xx = x + dir * dx * s, yy = y + dir * dy * s;
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) break;
                int q = raw565[yy * w + xx] & 0xFFFF;
                if (k[q]) break;
                if (cand < 0) {
                    if (near(q, p) <= 12) continue;
                    if (!slants(xx - dir * dx, yy - dir * dy, xx, yy, w, h, dx, p, q)) break;
                    cand = q; run = 1;
                } else if (near(q, cand) <= 12) {
                    if (++run > 40) break;
                } else if (near(q, p) <= 12) {
                    if (run >= 3) return cand;
                    break;
                } else if (run >= 3 || ++edge > 2) {
                    break;
                } else {
                    cand = q; run = 1;          // a blended edge pixel; the run starts here
                }
            }
        }
        return -1;
    }

    /** False if the edge between a (colour p) and b (colour q) is straight across the scan: 6 pixels on either side it is the same edge. */
    private boolean slants(int ax, int ay, int bx, int by, int w, int h, int dx, int p, int q) {
        int checked = 0;
        for (int o = -6; o <= 6; o += 12) {
            int ox = dx != 0 ? 0 : o, oy = dx != 0 ? o : 0;
            int x1 = ax + ox, y1 = ay + oy, x2 = bx + ox, y2 = by + oy;
            if (x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0 || x1 >= w || x2 >= w || y1 >= h || y2 >= h) continue;
            checked++;
            if (near(raw565[y1 * w + x1] & 0xFFFF, p) <= 12 && near(raw565[y2 * w + x2] & 0xFFFF, q) <= 12) return false;
        }
        return checked > 0;
    }

    private final Matrix toView = new Matrix(), toPhone = new Matrix();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF menuButton = new RectF();
    private final Button[] down = new Button[10];
    private int touchPointer = -1;
    private float ballX, ballY, ballAccX, ballAccY;
    private String status = "Starting";

    PhoneView(Context c, EmuSession s, int style) {
        super(c);
        session = s;
        frame = style != STYLE_ALONE;
        phone = s.version.phone;
        // the SDK skin is a 320 x 480 phone; the 2011 releases get drawn frames of their own size
        skin = style == STYLE_SKIN && phone <= Versions.PHONE_MAGIC && images != null && images.load("device.png") != null;
        // 1.5 has an on-screen keyboard; the earlier releases need the phone's keyboard.
        keyboardShown = phone <= Versions.PHONE_MAGIC && (skin ? phone != Versions.PHONE_MAGIC : phone == Versions.PHONE_SDK);
        layout = make();
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        setKeepScreenOn(true);
        setFocusable(true);
    }

    void setListener(Listener l) { listener = l; }

    void setStatus(String s) { status = s; postInvalidate(); }

    boolean hasKeyboard() { return phone <= Versions.PHONE_MAGIC && (skin || phone != Versions.PHONE_MAGIC || !frame); }

    private Layout make() {
        if (phone >= Versions.PHONE_TABLET) return frame ? modern(phone, session.version) : modernAlone(phone, session.version);
        return skin ? buildSkin(keyboardShown) : frame ? build(phone, keyboardShown) : fullScreen();
    }

    void toggleKeyboard() {
        keyboardShown = !keyboardShown;
        Layout n = make();
        layout.body = n.body; layout.screen = n.screen; layout.keyboard = n.keyboard;
        layout.keyboardImg = n.keyboardImg; layout.device = n.device;
        layout.buttons.clear(); layout.buttons.addAll(n.buttons);
        layout.bodyBottom = n.bodyBottom; layout.chin = n.chin;
        requestLayout();
        computeMatrix(getWidth(), getHeight());
        invalidate();
    }

    // ---------------------------------------------------------------- layouts

    private static final int RED = 0xFF7A1418, RED_DARK = 0xFF4A0A0D, GREY = 0xFF3A3B40, BLACK = 0xFF141416,
            WHITE = 0xFFF2F2EE, KEY_DARK = 0xFF26272B, KEY_LIGHT = 0xFFDCDCD6, GREEN = 0xFF2E9A3C,
            RED_KEY = 0xFFC0332B, SILVER = 0xFFB9BBC0;

    private static Layout build(int phone, boolean kbd) {
        Layout l = new Layout();
        if (phone == Versions.PHONE_SDK) {
            // The 2007 SDK emulator's phone: a red candy bar, d-pad, call keys and a thumb keyboard.
            l.screen = new RectF(40, 60, 360, 540);
            l.bodyRadius = 46;
            l.bezel = 0xFF101012;
            int y = 562;
            l.buttons.add(new Button(40, y, 132, y + 40, K_HOME, SHAPE_KEY, G_HOME, null, GREY, Color.WHITE));
            l.buttons.add(new Button(40, y + 48, 132, y + 88, K_MENU, SHAPE_KEY, G_MENU, null, GREY, Color.WHITE));
            l.buttons.add(new Button(268, y, 360, y + 40, K_BACK, SHAPE_KEY, G_BACK, null, GREY, Color.WHITE));
            l.buttons.add(new Button(268, y + 48, 360, y + 88, K_POWER, SHAPE_KEY, G_POWER, null, GREY, Color.WHITE));
            l.buttons.add(new Button(40, y + 96, 132, y + 132, K_CALL, SHAPE_KEY, G_CALL, null, GREEN, Color.WHITE));
            l.buttons.add(new Button(268, y + 96, 360, y + 132, K_END, SHAPE_KEY, G_END, null, RED_KEY, Color.WHITE));
            dpad(l, 200, y + 66, 62);
            sideKeys(l, 0, 400, 150);
            float top = y + 150;
            l.keyboardColor = RED_DARK;
            top = keyboard(l, 24, top, 376, KEY_DARK, Color.WHITE);
            l.body = new RectF(0, 0, 400, top + 26);
        } else if (phone == Versions.PHONE_DREAM) {
            // A 2008 slider: black face, chin with Call, Home, Menu, Back, End and a trackball.
            l.screen = new RectF(30, 64, 350, 544);
            l.bodyRadius = 40;
            l.bezel = 0xFF050506;
            l.chinBand = true;
            l.chin = 560;
            int y = 582;
            l.buttons.add(new Button(28, y, 98, y + 44, K_CALL, SHAPE_KEY, G_CALL, null, 0xFF2A2B2E, 0xFF5BD16A));
            l.buttons.add(new Button(104, y, 158, y + 44, K_HOME, SHAPE_KEY, G_HOME, null, 0xFF2A2B2E, Color.WHITE));
            l.buttons.add(new Button(222, y, 276, y + 44, K_BACK, SHAPE_KEY, G_BACK, null, 0xFF2A2B2E, Color.WHITE));
            l.buttons.add(new Button(282, y, 352, y + 44, K_END, SHAPE_KEY, G_END, null, 0xFF2A2B2E, 0xFFFF5A4E));
            l.buttons.add(new Button(140, y + 54, 240, y + 86, K_MENU, SHAPE_KEY, G_MENU, null, 0xFF2A2B2E, Color.WHITE));
            l.buttons.add(new Button(190 - 22, y, 190 + 22, y + 44, K_CENTER, SHAPE_BALL, G_NONE, null, 0xFF1B1C1F, 0));
            sideKeys(l, 0, 380, 170);
            float bottom = y + 106;
            if (kbd) {
                l.keyboardColor = 0xFF1F2023;
                bottom = keyboard(l, 20, bottom + 18, 360, KEY_DARK, Color.WHITE) + 16;
            }
            l.body = new RectF(0, 0, 380, bottom);
        } else {
            // A 2009 touch phone: white, Home, Menu, trackball, Back, Search, then Call and End.
            l.screen = new RectF(25, 70, 345, 550);
            l.bodyRadius = 44;
            l.bezel = 0xFF0C0C0E;
            int y = 572;
            l.buttons.add(new Button(22, y, 84, y + 40, K_HOME, SHAPE_KEY, G_HOME, null, 0xFFE6E6E1, 0xFF333333));
            l.buttons.add(new Button(90, y, 150, y + 40, K_MENU, SHAPE_KEY, G_MENU, null, 0xFFE6E6E1, 0xFF333333));
            l.buttons.add(new Button(220, y, 280, y + 40, K_BACK, SHAPE_KEY, G_BACK, null, 0xFFE6E6E1, 0xFF333333));
            l.buttons.add(new Button(286, y, 348, y + 40, K_SEARCH, SHAPE_KEY, G_SEARCH, null, 0xFFE6E6E1, 0xFF333333));
            l.buttons.add(new Button(185 - 21, y - 1, 185 + 21, y + 41, K_CENTER, SHAPE_BALL, G_NONE, null, 0xFFEDEDED, 0));
            l.buttons.add(new Button(22, y + 50, 150, y + 84, K_CALL, SHAPE_KEY, G_CALL, null, 0xFFE6E6E1, GREEN));
            l.buttons.add(new Button(220, y + 50, 348, y + 84, K_END, SHAPE_KEY, G_END, null, 0xFFE6E6E1, RED_KEY));
            sideKeys(l, 0, 370, 160);
            float bottom = y + 104;
            if (kbd) {
                l.keyboardColor = 0xFFD8D8D2;
                bottom = keyboard(l, 18, bottom + 14, 352, 0xFFF7F7F3, 0xFF222222) + 14;
            }
            l.body = new RectF(0, 0, 370, bottom);
        }
        return l;
    }

    // The HVGA skin of the Android SDK emulator (AOSP development/emulator/skins/HVGA, 2008,
    // Apache 2.0): coordinates come from its layout file.
    private static final Object[][] SKIN_KEYS = {
        {"menu.png", 147, 555, K_MENU}, {"home.png", 48, 590, K_HOME}, {"back.png", 286, 590, K_BACK},
        {"arrow_up.png", 140, 595, K_UP}, {"arrow_down.png", 140, 656, K_DOWN},
        {"arrow_left.png", 111, 598, K_LEFT}, {"arrow_right.png", 222, 598, K_RIGHT},
        {"select.png", 142, 626, K_CENTER}, {"send.png", 48, 646, K_CALL}, {"end.png", 286, 646, K_END},
        {"power.png", -38, 52, K_POWER}, {"volume_up.png", 362, 260, K_VOLUP}, {"volume_down.png", 362, 310, K_VOLDN},
    };
    private static final int[][] SKIN_KEYBOARD = {
        {2, 3, 4, 5, 6, 7, 8, 9, 10, 11},
        {16, 17, 18, 19, 20, 21, 22, 23, 24, 25},
        {30, 31, 32, 33, 34, 35, 36, 37, 38, K_DEL},
        {K_SHIFT, 44, 45, 46, 47, 48, 49, 50, K_DOT, K_ENTER},
        {K_ALT, K_SYM, K_AT, K_SPACE, -1, -1, -1, K_SLASH, K_COMMA, 100},
    };

    private Layout buildSkin(boolean kbd) {
        Layout l = new Layout();
        l.device = images.load("device.png");
        l.screen = new RectF(31, 72, 351, 552);
        l.body = new RectF(0, 0, l.device.getWidth(), l.device.getHeight());
        for (Object[] k : SKIN_KEYS) {
            Bitmap b = images.load((String) k[0]);
            if (b == null) continue;
            int x = (Integer) k[1], y = (Integer) k[2];
            Button bt = new Button(x, y, x + b.getWidth(), y + b.getHeight(), (Integer) k[3], SHAPE_SKIN, G_NONE, null, 0, 0);
            bt.img = b;
            l.buttons.add(bt);
        }
        if (kbd) {
            l.keyboardImg = images.load("keyboard.png");
            Bitmap key = images.load("key.png"), space = images.load("spacebar.png");
            if (l.keyboardImg != null && key != null) {
                float kx = (l.body.width() - l.keyboardImg.getWidth()) / 2, ky = l.body.bottom + 6;
                l.keyboard = new RectF(kx, ky, kx + l.keyboardImg.getWidth(), ky + l.keyboardImg.getHeight());
                for (int r = 0; r < SKIN_KEYBOARD.length; r++) {
                    for (int c = 0; c < 10; c++) {
                        int code = SKIN_KEYBOARD[r][c];
                        if (code < 0) continue;
                        Bitmap img = code == K_SPACE && space != null ? space : key;
                        float x = kx + 37 * c, y = ky + 36 * r;
                        Button bt = new Button(x, y, x + img.getWidth(), y + img.getHeight(), code, SHAPE_SKIN, G_NONE, null, 0, 0);
                        bt.img = img;
                        l.buttons.add(bt);
                    }
                }
                l.body = new RectF(l.body.left, l.body.top, l.body.right, l.keyboard.bottom);
            }
        }
        return l;
    }

    /** Android alone, with a slim row of its keys beneath. */
    private Layout fullScreen() {
        Layout l = new Layout();
        l.screen = new RectF(0, 0, 320, 480);
        l.bezel = Color.BLACK;
        float y = 486, h = 30, w = 320f / 6;
        int[] keys = {K_HOME, K_MENU, K_BACK, K_SEARCH, K_CALL, K_END};
        int[] glyphs = {G_HOME, G_MENU, G_BACK, G_SEARCH, G_CALL, G_END};
        for (int i = 0; i < 6; i++)
            l.buttons.add(new Button(i * w + 2, y, (i + 1) * w - 2, y + h, keys[i], SHAPE_KEY, glyphs[i], null, 0xFF222326, Color.WHITE));
        // Arrow keys and centre: m3 and m5 are driven by the d-pad (m3's app bar only moves with it).
        y += h + 4;
        int[] arrows = {K_LEFT, K_UP, K_CENTER, K_DOWN, K_RIGHT};
        int[] arrowGlyphs = {G_LEFT, G_UP, G_NONE, G_DOWN, G_RIGHT};
        float aw = 320f / 5;
        for (int i = 0; i < 5; i++)
            l.buttons.add(new Button(i * aw + 2, y, (i + 1) * aw - 2, y + h, arrows[i], SHAPE_KEY, arrowGlyphs[i], null,
                    i == 2 ? 0xFF45464C : 0xFF222326, Color.WHITE));
        float bottom = y + h + 4;
        if (keyboardShown) {
            l.keyboardColor = 0xFF111214;
            bottom = keyboard(l, 0, bottom + 4, 320, KEY_DARK, Color.WHITE) + 4;
        }
        l.body = new RectF(0, 0, 320, bottom);
        return l;
    }

    /**
     * The 2011 devices, drawn: a Motorola Xoom style tablet (black glass, landscape, no keys: its
     * buttons are on screen) and a Nexus S style phone (black glass, Back/Home/Menu/Search keys).
     */
    private static Layout modern(int phone, Versions.Version v) {
        Layout l = new Layout();
        l.bezel = 0xFF050506;
        if (phone == Versions.PHONE_TABLET) {
            float m = 64;
            l.screen = new RectF(m + 20, m, m + 20 + v.lcdW, m + v.lcdH);
            l.body = new RectF(0, 0, l.screen.right + m + 20, l.screen.bottom + m);
            l.bodyRadius = 44;
            float t = l.body.top;
            l.buttons.add(new Button(120, t - 6, 176, t + 1, K_POWER, SHAPE_SIDE, G_NONE, null, SILVER, 0));
            l.buttons.add(new Button(196, t - 6, 252, t + 1, K_VOLUP, SHAPE_SIDE, G_NONE, null, SILVER, 0));
            l.buttons.add(new Button(256, t - 6, 312, t + 1, K_VOLDN, SHAPE_SIDE, G_NONE, null, SILVER, 0));
        } else {
            l.screen = new RectF(32, 112, 32 + v.lcdW, 112 + v.lcdH);
            float y = l.screen.bottom + 22, w = v.lcdW / 4f;
            int[] keys = {K_BACK, K_HOME, K_MENU, K_SEARCH};
            int[] glyphs = {G_BACK, G_HOME, G_MENU, G_SEARCH};
            for (int i = 0; i < 4; i++)
                l.buttons.add(new Button(32 + i * w + 10, y, 32 + (i + 1) * w - 10, y + 52, keys[i], SHAPE_KEY, glyphs[i], null, 0, 0xFFB0B4BA));
            l.body = new RectF(0, 0, v.lcdW + 64, y + 52 + 40);
            l.bodyRadius = 58;
            float left = l.body.left, right = l.body.right;
            l.buttons.add(new Button(left - 7, 150, left + 1, 194, K_VOLUP, SHAPE_SIDE, G_NONE, null, SILVER, 0));
            l.buttons.add(new Button(left - 7, 198, left + 1, 242, K_VOLDN, SHAPE_SIDE, G_NONE, null, SILVER, 0));
            l.buttons.add(new Button(right - 1, 150, right + 7, 200, K_POWER, SHAPE_SIDE, G_NONE, null, SILVER, 0));
        }
        return l;
    }

    /** The 2011 devices alone: the screen, plus the Nexus S keys in a slim row. */
    private static Layout modernAlone(int phone, Versions.Version v) {
        Layout l = new Layout();
        l.screen = new RectF(0, 0, v.lcdW, v.lcdH);
        l.bezel = Color.BLACK;
        float bottom = v.lcdH;
        if (phone == Versions.PHONE_NEXUS) {
            float y = v.lcdH + 6, h = 44, w = v.lcdW / 4f;
            int[] keys = {K_BACK, K_HOME, K_MENU, K_SEARCH};
            int[] glyphs = {G_BACK, G_HOME, G_MENU, G_SEARCH};
            for (int i = 0; i < 4; i++)
                l.buttons.add(new Button(i * w + 2, y, (i + 1) * w - 2, y + h, keys[i], SHAPE_KEY, glyphs[i], null, 0xFF222326, Color.WHITE));
            bottom = y + h + 4;
        }
        l.body = new RectF(0, 0, v.lcdW, bottom);
        return l;
    }

    private static void dpad(Layout l, float cx, float cy, float r) {
        float a = r * 0.36f;
        l.buttons.add(new Button(cx - r, cy - r, cx + r, cy + r, 0, SHAPE_DPAD, G_NONE, null, 0xFF2B2C30, 0));
        l.buttons.add(new Button(cx - a, cy - r, cx + a, cy - a, K_UP, SHAPE_KEY, G_UP, null, 0, Color.WHITE));
        l.buttons.add(new Button(cx - a, cy + a, cx + a, cy + r, K_DOWN, SHAPE_KEY, G_DOWN, null, 0, Color.WHITE));
        l.buttons.add(new Button(cx - r, cy - a, cx - a, cy + a, K_LEFT, SHAPE_KEY, G_LEFT, null, 0, Color.WHITE));
        l.buttons.add(new Button(cx + a, cy - a, cx + r, cy + a, K_RIGHT, SHAPE_KEY, G_RIGHT, null, 0, Color.WHITE));
        l.buttons.add(new Button(cx - a + 2, cy - a + 2, cx + a - 2, cy + a - 2, K_CENTER, SHAPE_KEY, G_NONE, null, 0xFF45464C, Color.WHITE));
    }

    private static void sideKeys(Layout l, float left, float right, float top) {
        l.buttons.add(new Button(left - 7, top, left + 1, top + 44, K_VOLUP, SHAPE_SIDE, G_NONE, null, SILVER, 0));
        l.buttons.add(new Button(left - 7, top + 48, left + 1, top + 92, K_VOLDN, SHAPE_SIDE, G_NONE, null, SILVER, 0));
        l.buttons.add(new Button(right - 1, top + 280, right + 7, top + 322, K_CAMERA, SHAPE_SIDE, G_NONE, null, SILVER, 0));
    }

    private static final String[] ROWS = {"QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"};
    private static final int[][] CODES = {
        {16, 17, 18, 19, 20, 21, 22, 23, 24, 25},
        {30, 31, 32, 33, 34, 35, 36, 37, 38},
        {44, 45, 46, 47, 48, 49, 50},
    };

    /** Adds a four-row thumb keyboard; returns its bottom edge. */
    private static float keyboard(Layout l, float x0, float top, float x1, int keyColor, int ink) {
        float gap = 4, kh = 34;
        float kw = (x1 - x0 - gap * 9) / 10;
        float y = top;
        for (int r = 0; r < 3; r++) {
            float x = x0 + (r == 1 ? kw / 2 : 0);
            if (r == 2) {
                l.buttons.add(new Button(x0, y, x0 + kw * 1.5f, y + kh, K_SHIFT, SHAPE_KEY, G_NONE, "⇧", keyColor, ink));
                x = x0 + kw * 1.5f + gap;
            }
            for (int i = 0; i < ROWS[r].length(); i++) {
                l.buttons.add(new Button(x, y, x + kw, y + kh, CODES[r][i], SHAPE_KEY, G_NONE,
                        String.valueOf(ROWS[r].charAt(i)), keyColor, ink));
                x += kw + gap;
            }
            if (r == 1) l.buttons.add(new Button(x, y, x1, y + kh, K_DEL, SHAPE_KEY, G_NONE, "⌫", keyColor, ink));
            if (r == 2) l.buttons.add(new Button(x, y, x1, y + kh, K_ENTER, SHAPE_KEY, G_NONE, "↵", keyColor, ink));
            y += kh + gap;
        }
        float x = x0;
        float[] w = {1.3f, 1.3f, 1f, 4.1f, 1f, 1f};
        int[] codes = {K_ALT, K_SYM, K_AT, K_SPACE, K_COMMA, K_DOT};
        String[] labels = {"alt", "sym", "@", "", ",", "."};
        float unit = (x1 - x0 - gap * 5) / 9.7f;
        for (int i = 0; i < 6; i++) {
            float e = i == 5 ? x1 : x + unit * w[i];
            l.buttons.add(new Button(x, y, e, y + kh, codes[i], SHAPE_KEY, G_NONE, labels[i], keyColor, ink));
            x = e + gap;
        }
        l.keyboard = new RectF(x0 - 10, top - 10, x1 + 10, y + kh + 10);
        return y + kh;
    }

    // ---------------------------------------------------------------- geometry

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        computeMatrix(w, h);
    }

    private void computeMatrix(int w, int h) {
        if (w == 0 || h == 0) return;
        RectF b = new RectF(layout.body);
        for (Button bt : layout.buttons) {
            b.left = Math.min(b.left, bt.r.left); b.right = Math.max(b.right, bt.r.right);
        }
        b.inset(frame ? -14 : 0, frame ? -14 : 0);
        b.top -= 36; // room for the menu button
        float s = Math.min(w / b.width(), h / b.height());
        toView.reset();
        toView.postTranslate(-b.left, -b.top);
        toView.postScale(s, s);
        toView.postTranslate((w - b.width() * s) / 2, (h - b.height() * s) / 2);
        toView.invert(toPhone);
        // The menu button sits in the strip reserved above the phone.
        float[] a = {layout.body.right - 64, layout.body.top - 32}, z = {layout.body.right, layout.body.top - 6};
        toView.mapPoints(a);
        toView.mapPoints(z);
        menuButton.set(a[0], a[1], z[0], z[1]);
    }

    // ---------------------------------------------------------------- screen

    /** Copies a new frame from the emulator, if there is one. Called by the activity's frame loop. */
    boolean pollFrame() {
        ByteBuffer fb = session.screen(info);
        if (fb == null) return false;
        if (info.counter == lastCounter && haveFrame && info.backlight == backlight) return false;
        backlight = info.backlight;
        lastCounter = info.counter;
        if (screen == null || screen.getWidth() != info.width || screen.getHeight() != info.height) {
            screen = Bitmap.createBitmap(info.width, info.height,
                    info.bpp == 16 ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888);
        }
        int bpp = info.bpp / 8, rowBytes = info.width * bpp;
        ByteBuffer src = fb.duplicate();
        if (info.pitch == rowBytes) {
            src.position(64);
            src.limit(64 + rowBytes * info.height);
            screen.copyPixelsFromBuffer(src.slice());
        } else {
            if (row == null || row.length != rowBytes * info.height) row = new byte[rowBytes * info.height];
            for (int y = 0; y < info.height; y++) {
                src.position(64 + y * info.pitch);
                src.get(row, y * rowBytes, rowBytes);
            }
            screen.copyPixelsFromBuffer(ByteBuffer.wrap(row));
        }
        haveFrame = true;
        camDirty = true;
        pollCamera();
        if (phone <= Versions.PHONE_MAGIC) checkTestPattern();   // the period camera is for the early phones
        return true;
    }

    // ---- seeing the stand-in camera on screen (works whatever the guest logs)
    private static boolean[] DARK, LIGHT;
    private long patternChecked;
    private boolean patternShown;
    private int patternMisses;
    private short[] probe;

    /**
     * A few times a second: is the stand-in camera's black-and-white pattern on screen? It is
     * (16,16,16) and (224..230) grey-white in many sharp edges; Android's own screens use pure
     * black and white, so they do not look like it.
     */
    private void checkTestPattern() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - patternChecked < 300 || screen == null || screen.getConfig() != Bitmap.Config.RGB_565) return;
        patternChecked = now;
        if (DARK == null) {
            boolean[] d = new boolean[65536], l = new boolean[65536];
            for (int v = 0; v < 65536; v++) {
                int r = (v >> 11) << 3, g = ((v >> 5) & 63) << 2, b = (v & 31) << 3;
                d[v] = Math.abs(r - 16) <= 14 && Math.abs(g - 16) <= 14 && Math.abs(b - 16) <= 14;
                l[v] = Math.abs(r - 227) <= 11 && Math.abs(g - 229) <= 11 && Math.abs(b - 227) <= 11;
            }
            DARK = d; LIGHT = l;
        }
        int w = screen.getWidth(), h = screen.getHeight(), n = w * h;
        if (probe == null || probe.length != n) probe = new short[n];
        screen.copyPixelsToBuffer(java.nio.ShortBuffer.wrap(probe));
        int dark = 0, light = 0, edges = 0;
        for (int y = 0; y < h; y += 2) {
            int prev = 0;    // 1 dark, 2 light
            for (int x = 0; x < w; x++) {
                int v = probe[y * w + x] & 0xFFFF;
                int k = DARK[v] ? 1 : LIGHT[v] ? 2 : 0;
                if (k == 1) dark++; else if (k == 2) light++;
                if (k != 0 && prev != 0 && k != prev) edges++;
                if (k != 0) prev = k;
            }
        }
        int sampled = n / 2;
        boolean seen = dark > sampled / 8 && light > sampled / 8 && edges > 300;
        if (seen) patternMisses = 0;
        else if (patternShown && ++patternMisses < 4) return;   // about a second before it counts as gone
        if (seen != patternShown) {
            patternShown = seen;
            if (listener != null) listener.onTestPattern(seen);
        }
    }

    int screenWidth() { return haveFrame ? info.width : 320; }
    int screenHeight() { return haveFrame ? info.height : 480; }
    Bitmap screenshot() { return screen == null ? null : screen.copy(Bitmap.Config.ARGB_8888, false); }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(0xFF16171A);
        c.save();
        c.concat(toView);
        if (skin) drawSkin(c);
        else if (frame) drawBody(c);
        drawScreen(c);
        for (Button b : layout.buttons) drawButton(c, b);
        c.restore();
        drawMenuButton(c);
    }

    private void drawSkin(Canvas c) {
        Bitmap d = layout.device;
        c.drawBitmap(d, null, new RectF(0, 0, d.getWidth(), d.getHeight()), bmp);
        if (layout.keyboardImg != null) c.drawBitmap(layout.keyboardImg, null, layout.keyboard, bmp);
    }

    private void drawBody(Canvas c) {
        RectF b = layout.body;
        int top, bottom;
        if (phone == Versions.PHONE_SDK) { top = RED; bottom = RED_DARK; }
        else if (phone == Versions.PHONE_DREAM) { top = 0xFF2C2D31; bottom = BLACK; }
        else if (phone >= Versions.PHONE_TABLET) { top = 0xFF1E1F22; bottom = 0xFF08080A; }
        else { top = WHITE; bottom = 0xFFCFCFC9; }
        // shadow
        p.setShader(null);
        p.setColor(0x66000000);
        c.drawRoundRect(new RectF(b.left + 6, b.top + 10, b.right + 6, b.bottom + 10), layout.bodyRadius, layout.bodyRadius, p);
        p.setShader(new LinearGradient(0, b.top, 0, b.bottom, top, bottom, Shader.TileMode.CLAMP));
        c.drawRoundRect(b, layout.bodyRadius, layout.bodyRadius, p);
        p.setShader(null);
        // rim highlight
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(phone == Versions.PHONE_MAGIC ? 0xFFFFFFFF : 0x40FFFFFF);
        RectF in = new RectF(b);
        in.inset(2, 2);
        c.drawRoundRect(in, layout.bodyRadius - 2, layout.bodyRadius - 2, p);
        p.setStyle(Paint.Style.FILL);

        if (layout.chinBand) {
            // the slider's metal chin, angled toward the user
            Path chin = new Path();
            float y = layout.chin;
            float bottomY = layout.keyboard != null ? layout.keyboard.top - 14 : b.bottom;
            chin.moveTo(b.left, y + 12);
            chin.quadTo(b.centerX(), y - 10, b.right, y + 12);
            chin.lineTo(b.right, bottomY - layout.bodyRadius);
            chin.quadTo(b.right, bottomY, b.right - layout.bodyRadius, bottomY);
            chin.lineTo(b.left + layout.bodyRadius, bottomY);
            chin.quadTo(b.left, bottomY, b.left, bottomY - layout.bodyRadius);
            chin.close();
            p.setShader(new LinearGradient(0, y, 0, bottomY, 0xFF6B5A44, 0xFF3A3027, Shader.TileMode.CLAMP));
            c.drawPath(chin, p);
            p.setShader(null);
        }
        if (layout.keyboard != null) {
            p.setColor(layout.keyboardColor);
            c.drawRoundRect(layout.keyboard, 14, 14, p);
        }
        if (phone == Versions.PHONE_TABLET) {
            // front camera above the screen's middle (held in landscape)
            p.setColor(0xFF1C2230);
            c.drawCircle(b.centerX(), layout.screen.top / 2, 7, p);
            return;
        }
        // earpiece
        RectF ear = new RectF(b.centerX() - 34, layout.screen.top - 30, b.centerX() + 34, layout.screen.top - 22);
        p.setColor(phone == Versions.PHONE_MAGIC ? 0xFFB8B8B2 : 0xFF0A0A0B);
        c.drawRoundRect(ear, 4, 4, p);
    }

    private void drawScreen(Canvas c) {
        RectF s = layout.screen;
        if (frame && !skin) {
            p.setColor(layout.bezel);
            c.drawRoundRect(new RectF(s.left - 8, s.top - 8, s.right + 8, s.bottom + 8), 10, 10, p);
        }
        if (screen != null && backlight > 0) {
            c.drawBitmap(cam != null && camDrawn != -1 && mixed != null ? mixed : screen, null, s, bmp);
            if (backlight < 255) {
                p.setColor(Color.argb(Math.min(200, 255 - backlight), 0, 0, 0));
                c.drawRect(s, p);
            }
        } else {
            p.setColor(Color.BLACK);
            c.drawRect(s, p);
            if (screen == null) {
                p.setColor(0xFFA4C639);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(16);
                c.drawText(status, s.centerX(), s.centerY(), p);
                p.setTextAlign(Paint.Align.LEFT);
            }
        }
    }

    private void drawButton(Canvas c, Button b) {
        RectF r = b.r;
        switch (b.shape) {
            case SHAPE_SKIN:
                // The skin's button images are the highlight shown while a key is held.
                if (b.pressed && b.img != null) c.drawBitmap(b.img, null, r, bmp);
                return;
            case SHAPE_DPAD: {
                p.setShader(new RadialGradient(r.centerX(), r.centerY() - r.height() / 4, r.width() / 1.6f,
                        0xFF55565C, b.color, Shader.TileMode.CLAMP));
                c.drawOval(r, p);
                p.setShader(null);
                return;
            }
            case SHAPE_BALL: {
                p.setColor(0x55000000);
                c.drawOval(new RectF(r.left - 3, r.top - 3, r.right + 3, r.bottom + 3), p);
                int base = b.color;
                p.setShader(new RadialGradient(r.centerX() - r.width() / 5, r.centerY() - r.height() / 5,
                        r.width() / 1.4f, b.pressed ? 0xFFAAAAAA : 0xFFFFFFFF, base, Shader.TileMode.CLAMP));
                c.drawOval(r, p);
                p.setShader(null);
                return;
            }
            case SHAPE_SIDE: {
                p.setColor(b.pressed ? 0xFF888A8E : b.color);
                c.drawRoundRect(r, 3, 3, p);
                return;
            }
        }
        if (b.color != 0) {
            int col = b.pressed ? blend(b.color, 0xFF000000, 0.3f) : b.color;
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom, blend(col, 0xFFFFFFFF, 0.12f), col, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, 8, 8, p);
            p.setShader(null);
        } else if (b.pressed) {
            p.setColor(0x33FFFFFF);
            c.drawRoundRect(r, 8, 8, p);
        }
        p.setColor(b.ink);
        if (b.label != null) {
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(b.label.length() > 1 ? 12 : 17);
            Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText(b.label, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2, p);
            p.setTextAlign(Paint.Align.LEFT);
        }
        if (b.glyph != G_NONE) glyph(c, b.glyph, r.centerX(), r.centerY(), Math.min(r.height(), r.width()) * 0.28f, b.ink);
    }

    private final Path path = new Path();

    private void glyph(Canvas c, int g, float x, float y, float s, int ink) {
        p.setColor(ink);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2, s / 4));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        path.reset();
        switch (g) {
            case G_HOME:
                path.moveTo(x - s, y); path.lineTo(x, y - s); path.lineTo(x + s, y);
                path.moveTo(x - s * 0.7f, y - s * 0.2f); path.lineTo(x - s * 0.7f, y + s); path.lineTo(x + s * 0.7f, y + s);
                path.lineTo(x + s * 0.7f, y - s * 0.2f);
                break;
            case G_MENU:
                for (int i = -1; i <= 1; i++) { path.moveTo(x - s, y + i * s * 0.6f); path.lineTo(x + s, y + i * s * 0.6f); }
                break;
            case G_BACK:
                path.moveTo(x - s * 0.4f, y - s * 0.9f); path.lineTo(x - s, y - s * 0.3f); path.lineTo(x - s * 0.4f, y + s * 0.3f);
                path.moveTo(x - s, y - s * 0.3f); path.lineTo(x + s * 0.4f, y - s * 0.3f);
                path.quadTo(x + s, y - s * 0.3f, x + s, y + s * 0.3f); path.quadTo(x + s, y + s * 0.9f, x + s * 0.3f, y + s * 0.9f);
                break;
            case G_SEARCH:
                c.drawCircle(x - s * 0.2f, y - s * 0.2f, s * 0.6f, p);
                path.moveTo(x + s * 0.25f, y + s * 0.25f); path.lineTo(x + s, y + s);
                break;
            case G_CALL:
            case G_END: {
                p.setStyle(Paint.Style.FILL);
                RectF h = new RectF(x - s * 1.1f, y - s * 0.35f, x + s * 1.1f, y + s * 0.25f);
                c.save();
                if (g == G_END) c.rotate(180, x, y);
                c.drawRoundRect(h, s * 0.3f, s * 0.3f, p);
                c.drawRoundRect(new RectF(x - s * 1.1f, y - s * 0.1f, x - s * 0.5f, y + s * 0.55f), s * 0.15f, s * 0.15f, p);
                c.drawRoundRect(new RectF(x + s * 0.5f, y - s * 0.1f, x + s * 1.1f, y + s * 0.55f), s * 0.15f, s * 0.15f, p);
                c.restore();
                break;
            }
            case G_POWER:
                path.addArc(new RectF(x - s * 0.8f, y - s * 0.65f, x + s * 0.8f, y + s * 0.95f), -60, 300);
                path.moveTo(x, y - s); path.lineTo(x, y + s * 0.1f);
                break;
            case G_UP: tri(x, y, s, 0); break;
            case G_DOWN: tri(x, y, s, 180); break;
            case G_LEFT: tri(x, y, s, 270); break;
            case G_RIGHT: tri(x, y, s, 90); break;
        }
        if (g >= G_UP && g <= G_RIGHT) {
            p.setStyle(Paint.Style.FILL);
        }
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void tri(float x, float y, float s, int deg) {
        double a = Math.toRadians(deg);
        float[][] pts = {{0, -0.7f}, {-0.6f, 0.4f}, {0.6f, 0.4f}};
        for (int i = 0; i < 3; i++) {
            float px = pts[i][0] * s, py = pts[i][1] * s;
            float rx = (float) (px * Math.cos(a) - py * Math.sin(a)) + x, ry = (float) (px * Math.sin(a) + py * Math.cos(a)) + y;
            if (i == 0) path.moveTo(rx, ry); else path.lineTo(rx, ry);
        }
        path.close();
    }

    private void drawMenuButton(Canvas c) {
        RectF r = menuButton;
        p.setColor(0xCC2C2D32);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p);
        p.setColor(0xFFECEEF2);
        float cx = r.centerX(), cy = r.centerY(), d = r.height() / 6;
        for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * d * 1.6f, cy, d / 2.2f, p);
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (Color.red(a) * (1 - t) + Color.red(b) * t);
        int g = (int) (Color.green(a) * (1 - t) + Color.green(b) * t);
        int bl = (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t);
        return Color.argb(Color.alpha(a), r, g, bl);
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int id = e.getPointerId(idx);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                float x = e.getX(idx), y = e.getY(idx);
                if (action == MotionEvent.ACTION_DOWN && menuButton.contains(x, y)) {
                    if (listener != null) listener.onMenu();
                    return true;
                }
                float[] pt = phonePoint(x, y);
                if (layout.screen.contains(pt[0], pt[1]) && touchPointer < 0) {
                    touchPointer = id;
                    sendTouch(pt, true);
                    return true;
                }
                Button b = hit(pt[0], pt[1]);
                if (b != null && id < down.length) {
                    down[id] = b;
                    b.pressed = true;
                    if (b.shape == SHAPE_BALL) {
                        ballX = pt[0]; ballY = pt[1]; ballAccX = 0; ballAccY = 0;
                    } else {
                        session.key(b.key, true);
                        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                    }
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int pid = e.getPointerId(i);
                    float[] pt = phonePoint(e.getX(i), e.getY(i));
                    if (pid == touchPointer) sendTouch(pt, true);
                    else if (pid < down.length && down[pid] != null && down[pid].shape == SHAPE_BALL) rollBall(pt);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (id == touchPointer) {
                    sendTouch(phonePoint(e.getX(idx), e.getY(idx)), false);
                    touchPointer = -1;
                }
                release(id);
                if (action != MotionEvent.ACTION_POINTER_UP) {
                    for (int i = 0; i < down.length; i++) release(i);
                    if (touchPointer >= 0) {
                        sendTouch(phonePoint(e.getX(idx), e.getY(idx)), false);
                        touchPointer = -1;
                    }
                }
                return true;
            }
        }
        return true;
    }

    private void release(int id) {
        if (id < 0 || id >= down.length || down[id] == null) return;
        Button b = down[id];
        down[id] = null;
        b.pressed = false;
        if (b.shape == SHAPE_BALL) {
            // A tap on the ball presses it; a roll does not.
            if (Math.abs(ballAccX) < 6 && Math.abs(ballAccY) < 6) {
                session.key(K_CENTER, true);
                session.key(K_CENTER, false);
            }
        } else {
            session.key(b.key, false);
        }
        invalidate();
    }

    private void rollBall(float[] pt) {
        float dx = pt[0] - ballX, dy = pt[1] - ballY;
        ballAccX += dx; ballAccY += dy;
        ballX = pt[0]; ballY = pt[1];
        int sx = (int) (dx / 4), sy = (int) (dy / 4);
        if (sx != 0 || sy != 0) session.trackball(sx, sy);
    }

    private void sendTouch(float[] pt, boolean pressed) {
        RectF s = layout.screen;
        int x = (int) ((pt[0] - s.left) / s.width() * screenWidth());
        int y = (int) ((pt[1] - s.top) / s.height() * screenHeight());
        x = Math.max(0, Math.min(screenWidth() - 1, x));
        y = Math.max(0, Math.min(screenHeight() - 1, y));
        session.touch(x, y, pressed);
    }

    // The SDK skin's d-pad: one oval, x 111-269, y 595-687, with the select pill in the middle.
    private static final float DPAD_CX = 190, DPAD_CY = 641, DPAD_RX = 79, DPAD_RY = 46;

    /** On the SDK skin, the overlapping arrow images are resolved by where in the oval the touch is. */
    private Button skinDpad(float x, float y) {
        float dx = (x - DPAD_CX) / DPAD_RX, dy = (y - DPAD_CY) / DPAD_RY;
        if (dx * dx + dy * dy > 1.1f) return null;
        int key;
        if (Math.abs(x - DPAD_CX) < 46 && Math.abs(y - DPAD_CY) < 15) key = K_CENTER;
        else if (Math.abs(dx) > Math.abs(dy)) key = dx < 0 ? K_LEFT : K_RIGHT;
        else key = dy < 0 ? K_UP : K_DOWN;
        for (Button b : layout.buttons) if (b.key == key) return b;
        return null;
    }

    private Button hit(float x, float y) {
        if (skin) {
            Button d = skinDpad(x, y);
            if (d != null) return d;
        }
        Button best = null;
        for (Button b : layout.buttons) {
            if (b.key == 0 && b.shape != SHAPE_BALL) continue;
            RectF r = new RectF(b.r);
            if (b.shape == SHAPE_SIDE) r.inset(-10, -2);
            if (r.contains(x, y)) best = b; // later buttons sit on top (d-pad centre)
        }
        return best;
    }

    private float[] phonePoint(float x, float y) {
        float[] pt = {x, y};
        toPhone.mapPoints(pt);
        return pt;
    }

}
