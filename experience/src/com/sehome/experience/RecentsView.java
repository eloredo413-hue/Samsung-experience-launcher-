package com.sehome.experience;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * The Samsung Experience 9 Recents screen: a vertical stack of app cards over
 * the dimmed wallpaper, older apps folded up at the top, CLOSE ALL at the bottom.
 * Swipe a card sideways or tap its X to close it.
 *
 * Android 10 does not let other apps take screenshots of tasks, so each card
 * shows the app's icon where Samsung showed a picture of the app.
 */
final class RecentsView extends View {
    interface Listener {
        void open(String pkg, boolean split);
        void closeApp(String pkg);
        void closeAll(List<String> pkgs);
        void systemRecents();
        void dismiss();
    }

    private static final class Card {
        String pkg, label;
        Drawable icon;
        int color;
        float dx;          // sideways swipe
        float alpha = 1f;
    }

    // Where a card's top sits (fraction of the height) by its distance from the focused card,
    // measured from the Samsung Experience 9 Recents screen.
    private static final float[] P = {-3f, -2f, -1f, 0f, 1f, 2f};
    private static final float[] G = {0.100f, 0.128f, 0.1875f, 0.25f, 0.70f, 1.15f};

    private final Listener listener;
    private final float dp;
    private final List<Card> cards = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private Bitmap wallpaper;
    private float scroll;          // index of the focused card (newest = size - 1)
    private float enter = 0f;      // 0..1 open animation
    private ValueAnimator scrollAnim, enterAnim;
    private boolean closing;

    // touch
    private final int slop;
    private float downX, downY, lastY;
    private int mode; // 0 none, 1 scroll, 2 swipe card, 3 tap candidate
    private Card touched;
    private VelocityTracker vt;

    RecentsView(Context c, Listener l, Bitmap wallpaper) {
        super(c);
        listener = l;
        this.wallpaper = wallpaper;
        dp = c.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    private Thumbs thumbs;

    void setThumbs(Thumbs t) {
        thumbs = t;
    }

    void setApps(List<String> pkgs) {
        cards.clear();
        PackageManager pm = getContext().getPackageManager();
        for (String p : pkgs) {
            Card k = new Card();
            k.pkg = p;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                k.label = String.valueOf(pm.getApplicationLabel(ai));
                k.icon = pm.getApplicationIcon(ai);
            } catch (Exception e) {
                k.label = p;
            }
            k.color = accentOf(k.icon);
            cards.add(k);
        }
        scroll = Math.max(0, cards.size() - 1);
        invalidate();
    }

    /** The app's own colour for its name, as Samsung did (blue Settings, orange My Files...). */
    private static int accentOf(Drawable d) {
        int fallback = 0xFF3E91FF;
        if (d == null) return fallback;
        try {
            Bitmap b = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, 24, 24);
            d.draw(c);
            float[] hsv = new float[3];
            float best = 0f;
            int bestColor = fallback;
            int[] hueCount = new int[12];
            int[] hueColor = new int[12];
            for (int y = 0; y < 24; y++) {
                for (int x = 0; x < 24; x++) {
                    int px = b.getPixel(x, y);
                    if (Color.alpha(px) < 200) continue;
                    Color.colorToHSV(px, hsv);
                    if (hsv[1] < 0.35f || hsv[2] < 0.45f) continue;
                    int bin = (int) (hsv[0] / 30f) % 12;
                    hueCount[bin]++;
                    hueColor[bin] = px;
                }
            }
            for (int i = 0; i < 12; i++) {
                if (hueCount[i] > best) {
                    best = hueCount[i];
                    bestColor = hueColor[i];
                }
            }
            if (best == 0) return fallback;
            Color.colorToHSV(bestColor, hsv);
            hsv[1] = Math.max(hsv[1], 0.6f);
            hsv[2] = Math.min(hsv[2], 0.88f);
            return Color.HSVToColor(hsv);
        } catch (Throwable t) {
            return fallback;
        }
    }

    // ------------------------------------------------------------ open / close

    void animateIn() {
        enterAnim = ValueAnimator.ofFloat(0f, 1f);
        enterAnim.setDuration(320);
        enterAnim.setInterpolator(new DecelerateInterpolator(2f));
        enterAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                enter = (float) a.getAnimatedValue();
                invalidate();
            }
        });
        enterAnim.start();
        requestFocus();
    }

    void animateOut(final Runnable end) {
        if (closing) return;
        closing = true;
        if (enterAnim != null) enterAnim.cancel();
        ValueAnimator a = ValueAnimator.ofFloat(enter, 0f);
        a.setDuration(200);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                enter = (float) v.getAnimatedValue();
                invalidate();
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                if (end != null) end.run();
            }
        });
        a.start();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) listener.dismiss();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------------ geometry

    private static float curve(float p) {
        if (p <= P[0]) return G[0];
        for (int i = 1; i < P.length; i++) {
            if (p <= P[i]) {
                float t = (p - P[i - 1]) / (P[i] - P[i - 1]);
                return G[i - 1] + (G[i] - G[i - 1]) * t;
            }
        }
        return G[G.length - 1] + (p - P[P.length - 1]) * 0.45f;
    }

    private float cardW() { return getWidth() * 0.82f; }
    private float cardH() { return getHeight() * 0.66f; }
    private float headerH() { return 44 * dp; }

    private float cardTop(int i) {
        float top = curve(i - scroll) * getHeight();
        return top + (1f - enter) * getHeight() * 0.35f;
    }

    private void cardRect(int i, RectF out) {
        float w = cardW();
        float left = (getWidth() - w) / 2f + cards.get(i).dx;
        float top = cardTop(i);
        out.set(left, top, left + w, top + cardH());
    }

    private RectF closeAllRect() {
        float w = getWidth() * 0.42f, h = 38 * dp;
        float cy = getHeight() - 30 * dp;
        return new RectF((getWidth() - w) / 2f, cy - h / 2f, (getWidth() + w) / 2f, cy + h / 2f);
    }

    private float menuX() { return getWidth() - 22 * dp; }
    private float menuY() { return 34 * dp; }

    // ------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        int a = Math.round(255 * enter);
        // Dimmed wallpaper behind the cards.
        if (wallpaper != null) {
            bmp.setAlpha(a);
            c.drawBitmap(wallpaper, null, new RectF(0, 0, getWidth(), getHeight()), bmp);
            c.drawColor(Color.argb(Math.round(0xB4 * enter), 0, 0, 0));
        } else {
            c.drawColor(Color.argb(Math.round(0xF0 * enter), 0x12, 0x16, 0x1C));
        }

        // The menu dots, top right.
        fill.setColor(Color.argb(Math.round(0xE6 * enter), 255, 255, 255));
        for (int i = -1; i <= 1; i++) c.drawCircle(menuX(), menuY() + i * 6 * dp, 2 * dp, fill);

        if (cards.isEmpty()) {
            text.setTypeface(Typeface.DEFAULT);
            text.setTextSize(17 * dp);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(Color.argb(Math.round(0xCC * enter), 255, 255, 255));
            c.drawText("No recent apps", getWidth() / 2f, getHeight() / 2f, text);
            return;
        }

        // The grey edge of the folded stack at the very top.
        if (scroll > 2.5f) {
            float w = cardW() * 0.96f;
            float top = getHeight() * 0.088f + (1f - enter) * getHeight() * 0.35f;
            r.set((getWidth() - w) / 2f, top, (getWidth() + w) / 2f, top + 20 * dp);
            fill.setColor(Color.argb(Math.round(0x99 * enter), 0x9A, 0x9C, 0xA0));
            c.drawRoundRect(r, 5 * dp, 5 * dp, fill);
        }

        for (int i = 0; i < cards.size(); i++) {
            float p = i - scroll;
            if (p < -3.6f || curve(p) > 1.02f) continue;
            float fade = p < -3f ? Math.max(0f, 1f - (-3f - p) / 0.6f) : 1f;
            drawCard(c, i, fade * enter);
        }

        // CLOSE ALL
        RectF b = closeAllRect();
        fill.setColor(Color.argb(Math.round(0xCC * enter), 0x1E, 0x22, 0x2A));
        c.drawRoundRect(b, b.height() / 2f, b.height() / 2f, fill);
        stroke.setStrokeWidth(1 * dp);
        stroke.setColor(Color.argb(Math.round(0x40 * enter), 255, 255, 255));
        c.drawRoundRect(b, b.height() / 2f, b.height() / 2f, stroke);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(14 * dp);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(Color.argb(Math.round(255 * enter), 255, 255, 255));
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText("CLOSE ALL", b.centerX(), b.centerY() - (fm.ascent + fm.descent) / 2f, text);
    }

    private void drawCard(Canvas c, int i, float alpha) {
        Card k = cards.get(i);
        alpha *= k.alpha;
        if (alpha <= 0f) return;
        cardRect(i, r);
        int sl = c.saveLayerAlpha(r.left - 8 * dp, r.top - 8 * dp, r.right + 8 * dp, r.bottom + 8 * dp,
                Math.round(255 * alpha));
        float rad = 6 * dp;
        // Soft shadow above the card, where it overlaps the one behind.
        fill.setColor(0x33000000);
        c.drawRoundRect(new RectF(r.left, r.top - 1.5f * dp, r.right, r.bottom), rad, rad, fill);
        fill.setColor(0xFFFFFFFF);
        c.drawRoundRect(r, rad, rad, fill);
        // Header
        float hh = headerH();
        fill.setColor(0xFFF8F8F8);
        Path hp = new Path();
        hp.addRoundRect(new RectF(r.left, r.top, r.right, r.top + hh),
                new float[]{rad, rad, rad, rad, 0, 0, 0, 0}, Path.Direction.CW);
        c.drawPath(hp, fill);
        fill.setColor(0xFFE4E4E4);
        c.drawRect(r.left, r.top + hh - 1, r.right, r.top + hh, fill);

        float cy = r.top + hh / 2f;
        float is = 20 * dp;
        if (k.icon != null) {
            int l = Math.round(r.left + 14 * dp);
            k.icon.setBounds(l, Math.round(cy - is / 2f), Math.round(l + is), Math.round(cy + is / 2f));
            k.icon.draw(c);
        }
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(15.5f * dp);
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(k.color);
        Paint.FontMetrics fm = text.getFontMetrics();
        float maxW = r.width() - 14 * dp - is - 10 * dp - 96 * dp;
        String label = k.label;
        if (text.measureText(label) > maxW) {
            while (label.length() > 1 && text.measureText(label + "…") > maxW) label = label.substring(0, label.length() - 1);
            label = label + "…";
        }
        c.drawText(label, r.left + 14 * dp + is + 10 * dp, cy - (fm.ascent + fm.descent) / 2f, text);

        // Split screen (two stacked windows) and close (X), grey line icons.
        int grey = 0xFF5E5E5E;
        stroke.setColor(grey);
        stroke.setStrokeWidth(1.3f * dp);
        float sx = r.right - 66 * dp;
        c.drawRoundRect(new RectF(sx - 7 * dp, cy - 7 * dp, sx + 7 * dp, cy - 1 * dp), 1.5f * dp, 1.5f * dp, stroke);
        c.drawRoundRect(new RectF(sx - 7 * dp, cy + 1 * dp, sx + 7 * dp, cy + 7 * dp), 1.5f * dp, 1.5f * dp, stroke);
        float xx = r.right - 24 * dp, s = 6.5f * dp;
        stroke.setStrokeWidth(1.5f * dp);
        c.drawLine(xx - s, cy - s, xx + s, cy + s, stroke);
        c.drawLine(xx + s, cy - s, xx - s, cy + s, stroke);

        // Body: a picture of the app when there is one (screen capture on), else its icon.
        float bodyTop = r.top + hh;
        float bodyH = Math.min(r.bottom, getHeight()) - bodyTop;
        Bitmap pic = thumbs != null ? thumbs.get(k.pkg) : null;
        if (pic != null && bodyH > 0) {
            // The app below its status bar, scaled to the card's width, as Samsung showed it.
            float scale = r.width() / pic.getWidth();
            int statusPx = Math.round(24 * dp * pic.getWidth() / (float) getWidth());
            int srcH = Math.min(pic.getHeight() - statusPx, Math.round((r.bottom - bodyTop) / scale));
            if (srcH > 0) {
                int save = c.save();
                Path clip = new Path();
                clip.addRoundRect(new RectF(r.left, bodyTop, r.right, r.bottom),
                        new float[]{0, 0, 0, 0, rad, rad, rad, rad}, Path.Direction.CW);
                c.clipPath(clip);
                c.drawBitmap(pic, new android.graphics.Rect(0, statusPx, pic.getWidth(), statusPx + srcH),
                        new RectF(r.left, bodyTop, r.right, bodyTop + srcH * scale), bmp);
                c.restoreToCount(save);
            }
        } else if (k.icon != null && bodyH > 80 * dp) {
            float big = 56 * dp;
            float by = bodyTop + Math.min(bodyH, cardH() - hh) * 0.38f;
            int l = Math.round(r.centerX() - big / 2f);
            k.icon.setBounds(l, Math.round(by - big / 2f), Math.round(l + big), Math.round(by + big / 2f));
            k.icon.setAlpha(110);
            k.icon.draw(c);
            k.icon.setAlpha(255);
        }
        c.restoreToCount(sl);
    }

    // ------------------------------------------------------------ touch

    private int cardAt(float x, float y) {
        for (int i = cards.size() - 1; i >= 0; i--) {
            if (curve(i - scroll) > 1.02f) continue;
            cardRect(i, r);
            if (r.contains(x, y)) return i;
        }
        return -1;
    }

    private float unit() {
        return getHeight() * (G[4] - G[3]);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (closing) return true;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (scrollAnim != null) scrollAnim.cancel();
                downX = ev.getX();
                downY = lastY = ev.getY();
                mode = 3;
                int i = cardAt(downX, downY);
                touched = i >= 0 ? cards.get(i) : null;
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain();
                vt.addMovement(ev);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                vt.addMovement(ev);
                float dx = ev.getX() - downX, dy = ev.getY() - downY;
                if (mode == 3) {
                    if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) mode = 1;
                    else if (Math.abs(dx) > slop && touched != null) mode = 2;
                }
                if (mode == 1) {
                    float d = (ev.getY() - lastY) / unit();
                    float next = scroll - d;
                    // Rubber band past either end.
                    if (next < 0f || next > cards.size() - 1) next = scroll - d * 0.35f;
                    scroll = next;
                    invalidate();
                } else if (mode == 2) {
                    touched.dx = dx;
                    touched.alpha = 1f - Math.min(1f, Math.abs(dx) / (getWidth() * 0.8f));
                    invalidate();
                }
                lastY = ev.getY();
                return true;
            }
            case MotionEvent.ACTION_UP: {
                vt.addMovement(ev);
                vt.computeCurrentVelocity(1000);
                float vx = vt.getXVelocity(), vy = vt.getYVelocity();
                if (mode == 1) {
                    float target = Math.round(scroll - vy / unit() * 0.25f);
                    settle(target);
                } else if (mode == 2) {
                    if (Math.abs(touched.dx) > getWidth() * 0.32f || Math.abs(vx) > 1800 * dp / 3f) {
                        dismissCard(touched, touched.dx + vx * 0.05f >= 0 ? 1 : -1);
                    } else {
                        springBack(touched);
                    }
                } else if (mode == 3) {
                    tap(ev.getX(), ev.getY());
                }
                mode = 0;
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                if (mode == 1) settle(Math.round(scroll));
                if (mode == 2 && touched != null) springBack(touched);
                mode = 0;
                return true;
            default:
                return true;
        }
    }

    private void tap(float x, float y) {
        if (Math.hypot(x - menuX(), y - menuY()) < 24 * dp) {
            listener.systemRecents();
            return;
        }
        if (closeAllRect().contains(x, y)) {
            closeAll();
            return;
        }
        int i = cardAt(x, y);
        if (i < 0) {
            listener.dismiss();
            return;
        }
        Card k = cards.get(i);
        cardRect(i, r);
        if (y < r.top + headerH()) {
            if (x > r.right - 46 * dp) {
                dismissCard(k, 1);
                return;
            }
            if (x > r.right - 90 * dp) {
                listener.open(k.pkg, true);
                return;
            }
        }
        listener.open(k.pkg, false);
    }

    private void settle(float target) {
        target = Math.max(0, Math.min(Math.max(0, cards.size() - 1), target));
        animateScroll(target, 260);
    }

    private void animateScroll(float target, long ms) {
        if (scrollAnim != null) scrollAnim.cancel();
        scrollAnim = ValueAnimator.ofFloat(scroll, target);
        scrollAnim.setDuration(ms);
        scrollAnim.setInterpolator(new DecelerateInterpolator(1.6f));
        scrollAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                scroll = (float) a.getAnimatedValue();
                invalidate();
            }
        });
        scrollAnim.start();
    }

    private void springBack(final Card k) {
        ValueAnimator a = ValueAnimator.ofFloat(k.dx, 0f);
        a.setDuration(200);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                k.dx = (float) v.getAnimatedValue();
                k.alpha = 1f - Math.min(1f, Math.abs(k.dx) / (getWidth() * 0.8f));
                invalidate();
            }
        });
        a.start();
    }

    private void dismissCard(final Card k, int dir) {
        ValueAnimator a = ValueAnimator.ofFloat(k.dx, dir * getWidth() * 1.1f);
        a.setDuration(180);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                k.dx = (float) v.getAnimatedValue();
                k.alpha = 1f - Math.min(1f, Math.abs(k.dx) / (getWidth() * 0.8f));
                invalidate();
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                int i = cards.indexOf(k);
                if (i < 0) return;
                cards.remove(i);
                listener.closeApp(k.pkg);
                // The cards above slide down into the gap.
                if (i < scroll - 0.5f) scroll -= 1f; // keep the rest where they were
                settle(Math.round(Math.min(scroll, cards.size() - 1)));
                if (cards.isEmpty()) invalidate();
            }
        });
        a.start();
    }

    private void closeAll() {
        final List<String> pkgs = new ArrayList<>();
        for (Card k : cards) pkgs.add(k.pkg);
        if (pkgs.isEmpty()) {
            listener.dismiss();
            return;
        }
        // Cards fly off sideways, newest first, then back to the home screen.
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(300);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                float t = (float) v.getAnimatedValue();
                int n = cards.size();
                for (int i = 0; i < n; i++) {
                    float delay = (n - 1 - i) * 0.08f;
                    float tt = Math.max(0f, Math.min(1f, (t - delay) / Math.max(0.2f, 1f - delay)));
                    cards.get(i).dx = tt * getWidth();
                    cards.get(i).alpha = 1f - tt;
                }
                invalidate();
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                cards.clear();
                listener.closeAll(pkgs);
            }
        });
        a.start();
    }

    static Bitmap wallpaperFor(Context c, int w, int h) {
        try {
            Drawable d = android.app.WallpaperManager.getInstance(c).getDrawable();
            if (d == null || w <= 0 || h <= 0) return null;
            Bitmap b = Bitmap.createBitmap(w / 2, h / 2, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            int dw = Math.max(1, d.getIntrinsicWidth()), dh = Math.max(1, d.getIntrinsicHeight());
            float scale = Math.max(b.getWidth() / (float) dw, b.getHeight() / (float) dh);
            int sw = Math.round(dw * scale), sh = Math.round(dh * scale);
            int left = (b.getWidth() - sw) / 2, top = (b.getHeight() - sh) / 2;
            d.setBounds(left, top, left + sw, top + sh);
            d.draw(cv);
            return b;
        } catch (Throwable t) {
            return null; // no storage permission, or no wallpaper
        }
    }
}
