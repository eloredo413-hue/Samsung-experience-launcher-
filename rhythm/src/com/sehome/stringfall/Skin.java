package com.sehome.stringfall;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * The look: a glossy, chrome-and-velvet rock stage in the style of console music games
 * from around 2012. Outlined gold lettering, gel buttons, metal plates with rivets.
 */
final class Skin {
    private Skin() {}

    static final int GOLD_TOP = 0xFFFFF6C8, GOLD_BOTTOM = 0xFFFFA41C;
    static final int[] CHROME = {0xFFFFFFFF, 0xFFB4B8C2, 0xFF5A5E66, 0xFFDDE0E6, 0xFF7A7E86};
    static final float[] CHROME_STOPS = {0, 0.3f, 0.5f, 0.72f, 1};
    static final Typeface ROCK = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC);

    static int lighter(int c) {
        return Color.argb(Color.alpha(c), Color.red(c) + (255 - Color.red(c)) * 45 / 100,
                Color.green(c) + (255 - Color.green(c)) * 45 / 100, Color.blue(c) + (255 - Color.blue(c)) * 45 / 100);
    }

    static int darker(int c) {
        return Color.argb(255, Color.red(c) * 50 / 100, Color.green(c) * 50 / 100, Color.blue(c) * 50 / 100);
    }

    static Shader chrome(float top, float bottom) {
        return new LinearGradient(0, top, 0, bottom, CHROME, CHROME_STOPS, Shader.TileMode.CLAMP);
    }

    /** Big lettering: black outline, drop shadow, and a vertical gradient fill. */
    static void rock(Canvas c, Paint fill, Paint line, String s, float x, float y, float size, int top, int bottom, int alpha) {
        fill.setTextSize(size);
        line.setTypeface(fill.getTypeface()); line.setTextAlign(fill.getTextAlign()); line.setTextSize(size);
        line.setStyle(Paint.Style.STROKE); line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeWidth(Math.max(2, size * 0.13f));
        line.setShader(null);
        line.setColor(Color.argb(alpha * 170 / 255, 0, 0, 0));
        c.drawText(s, x + size * 0.03f, y + size * 0.08f, line);
        line.setColor(Color.argb(alpha, 14, 8, 6));
        c.drawText(s, x, y, line);
        fill.setColor(Color.WHITE);
        fill.setShader(new LinearGradient(0, y - size * 0.75f, 0, y, top, bottom, Shader.TileMode.CLAMP));
        fill.setAlpha(alpha);
        c.drawText(s, x, y, fill);
        fill.setShader(null);
    }

    static void rivet(Canvas c, Paint q, float x, float y, float r) {
        q.setStyle(Paint.Style.FILL);
        q.setShader(new RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.3f, 0xFFF4F4F8, 0xFF50545C, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, q);
        q.setShader(null);
    }

    /** A dark metal plate with chrome trim and rivets. */
    static void plate(Canvas c, Paint q, RectF r, float dp, boolean rivets) {
        float rad = 8 * dp;
        q.setStyle(Paint.Style.FILL);
        q.setColor(0x90000000);
        c.drawRoundRect(new RectF(r.left + 2 * dp, r.top + 3 * dp, r.right + 2 * dp, r.bottom + 4 * dp), rad, rad, q);
        q.setShader(new LinearGradient(0, r.top, 0, r.bottom, new int[]{0xF0464342, 0xF0222020, 0xF0141313}, new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, rad, rad, q);
        // Brushed streaks.
        q.setShader(new LinearGradient(r.left, 0, r.left + 9 * dp, 0, new int[]{0x00FFFFFF, 0x0CFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.MIRROR));
        c.drawRoundRect(r, rad, rad, q);
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(2.2f * dp);
        q.setShader(chrome(r.top, r.bottom));
        c.drawRoundRect(r, rad, rad, q);
        q.setShader(null);
        q.setStrokeWidth(1);
        q.setColor(0xFF000000);
        RectF in = new RectF(r); in.inset(1.6f * dp, 1.6f * dp);
        c.drawRoundRect(in, rad - dp, rad - dp, q);
        if (rivets) {
            float k = 7 * dp, rr = 2.4f * dp;
            rivet(c, q, r.left + k, r.top + k, rr); rivet(c, q, r.right - k, r.top + k, rr);
            rivet(c, q, r.left + k, r.bottom - k, rr); rivet(c, q, r.right - k, r.bottom - k, rr);
        }
    }

    /** A glossy gel button face. */
    static void gel(Canvas c, Paint q, RectF r, int top, int bottom, float rad, boolean down) {
        q.setStyle(Paint.Style.FILL);
        q.setColor(0x90000000);
        c.drawRoundRect(new RectF(r.left, r.top + 2, r.right, r.bottom + 3), rad, rad, q);
        q.setShader(new LinearGradient(0, r.top, 0, r.bottom, down ? bottom : top, down ? top : bottom, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, rad, rad, q);
        RectF g = new RectF(r.left + 3, r.top + 2, r.right - 3, r.centerY());
        q.setShader(new LinearGradient(0, g.top, 0, g.bottom, down ? 0x30FFFFFF : 0x78FFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(g, rad * 0.8f, rad * 0.8f, q);
        q.setShader(null);
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(1.5f);
        q.setColor(0xFF000000);
        c.drawRoundRect(r, rad, rad, q);
        q.setColor(0x38FFFFFF);
        q.setStrokeWidth(1);
        RectF in = new RectF(r); in.inset(1.5f, 1.5f);
        c.drawRoundRect(in, rad - 1, rad - 1, q);
    }

    /** Drawable for buttons and tabs; darkens while pressed. */
    static final class Gel extends Drawable {
        private final int top, bottom;
        private final float rad;
        private boolean down;
        private final Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Gel(int top, int bottom, float rad) { this.top = top; this.bottom = bottom; this.rad = rad; }

        private final Bitmap[] cache = new Bitmap[2];

        public void draw(Canvas c) {
            Rect b = getBounds();
            int w = b.width(), h = b.height(), k = down ? 1 : 0;
            if (w <= 0 || h <= 0) return;
            Bitmap bm = cache[k];
            if (bm == null || bm.getWidth() != w || bm.getHeight() != h) {
                bm = cache[k] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                r.set(1, 1, w - 1, h - 4);
                gel(new Canvas(bm), q, r, top, bottom, rad, down);
            }
            c.drawBitmap(bm, b.left, b.top, null);
        }
        public boolean isStateful() { return true; }
        protected boolean onStateChange(int[] st) {
            boolean d = false;
            for (int s : st) if (s == android.R.attr.state_pressed) d = true;
            if (d == down) return false;
            down = d; invalidateSelf(); return true;
        }
        public void setAlpha(int a) {}
        public void setColorFilter(ColorFilter f) {}
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Drawable for song rows: a metal plate that lights up warm when pressed. */
    static final class Plate extends Drawable {
        private final float dp;
        private boolean down;
        private final Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Plate(float dp) { this.dp = dp; }

        private Bitmap cache;

        public void draw(Canvas c) {
            Rect b = getBounds();
            int w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;
            if (cache == null || cache.getWidth() != w || cache.getHeight() != h) {
                cache = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                r.set(2 * dp, 3 * dp, w - 4 * dp, h - 5 * dp);
                plate(new Canvas(cache), q, r, dp, false);
            }
            c.drawBitmap(cache, b.left, b.top, null);
            if (down) {
                r.set(b.left + 2 * dp, b.top + 3 * dp, b.right - 4 * dp, b.bottom - 5 * dp);
                q.setStyle(Paint.Style.FILL);
                q.setColor(0x40FF8A1A);
                c.drawRoundRect(r, 8 * dp, 8 * dp, q);
            }
        }
        public boolean isStateful() { return true; }
        protected boolean onStateChange(int[] st) {
            boolean d = false;
            for (int s : st) if (s == android.R.attr.state_pressed) d = true;
            if (d == down) return false;
            down = d; invalidateSelf(); return true;
        }
        public void setAlpha(int a) {}
        public void setColorFilter(ColorFilter f) {}
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** The menu backdrop: a velvet curtain under coloured stage lights. */
    static final class Stage extends Drawable {
        private final float dp;
        private Bitmap cache;

        Stage(float dp) { this.dp = dp; }

        public void draw(Canvas c) {
            Rect b = getBounds();
            int w = Math.max(1, b.width()), h = Math.max(1, b.height());
            if (cache == null || cache.getWidth() != w || cache.getHeight() != h) {
                cache = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
                paint(new Canvas(cache), w, h);
            }
            c.drawBitmap(cache, b.left, b.top, null);
        }

        private void paint(Canvas c, int w, int h) {
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setDither(true);
            q.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF120506, 0xFF2E0B0C, 0xFF160606, 0xFF050303}, new float[]{0, 0.4f, 0.8f, 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, q);
            q.setShader(new LinearGradient(0, 0, 26 * dp, 0, new int[]{0x78000000, 0x00000000, 0x1CFFB080, 0x00000000, 0x78000000}, null, Shader.TileMode.REPEAT));
            c.drawRect(0, 0, w, h, q);
            int[] lights = {0x60FF9A20, 0x50FF2A40, 0x503A60FF};
            for (int i = 0; i < 3; i++) {
                q.setShader(new RadialGradient(w * (0.15f + 0.35f * i), -h * 0.05f, Math.max(w, h) * 0.6f, lights[i], 0, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, q);
            }
            q.setShader(new LinearGradient(0, h * 0.7f, 0, h, 0x00000000, 0xC0000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, q);
        }

        public void setAlpha(int a) {}
        public void setColorFilter(ColorFilter f) {}
        public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /** The game's name in big outlined gold letters. */
    static final class Logo extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float dp;

        Logo(Context c) {
            super(c);
            dp = c.getResources().getDisplayMetrics().density;
            fill.setTypeface(ROCK);
            fill.setTextAlign(Paint.Align.LEFT);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            setMeasuredDimension(MeasureSpec.getSize(ws), Math.round(58 * dp));
        }

        @Override
        protected void onDraw(Canvas c) {
            float size = Math.min(44 * dp, getWidth() / 6.4f);
            rock(c, fill, line, "STRINGFALL", 4 * dp, size + 6 * dp, size, GOLD_TOP, GOLD_BOTTOM, 255);
            // A flash of light across the top of the letters.
            fill.setTextSize(size);
            float wd = fill.measureText("STRINGFALL");
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setShader(new LinearGradient(4 * dp, 0, 4 * dp + wd, 0, new int[]{0x00FFFFFF, 0x90FFFFFF, 0x00FFFFFF}, new float[]{0.3f, 0.42f, 0.54f}, Shader.TileMode.CLAMP));
            q.setStrokeWidth(1.5f * dp);
            c.drawLine(4 * dp, size * 0.5f + 6 * dp, 4 * dp + wd, size * 0.5f + 6 * dp, q);
        }
    }
}
