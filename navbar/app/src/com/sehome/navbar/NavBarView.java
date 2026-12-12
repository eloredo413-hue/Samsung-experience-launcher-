package com.sehome.navbar;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * A Samsung Experience style navigation bar: Recents, Home and Back drawn as thin
 * outlines on a plain bar, with a soft circle behind the button you press.
 */
public class NavBarView extends View {
    static final int RECENTS = 0, HOME = 1, BACK = 2;
    private static final float[] POS = {0.225f, 0.5f, 0.775f};

    interface Listener {
        void onPress(int button);
        void onLongPress(int button);
    }

    private final float dp;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int[] order = {RECENTS, HOME, BACK};
    private int bg, fg, pressColor;
    private boolean vibrate = true;
    private boolean darkTheme;
    private Listener listener;
    /** Side bar in landscape; {@code reversed} puts the first button at the bottom. */
    private boolean vertical, reversed;
    /** While the keyboard is open, Back closes it and is drawn as a down arrow. */
    private boolean imeBack;
    /** On the home screen: the wallpaper strip behind the bar, with white buttons. */
    private android.graphics.Bitmap homeStrip;
    private boolean onHome;
    private final android.graphics.Paint bitmapPaint = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);

    private int pressed = -1;
    private float pressAlpha;
    private boolean longFired;
    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            if (pressed < 0) return;
            longFired = true;
            if (vibrate) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            if (listener != null) listener.onLongPress(order[pressed]);
        }
    };

    public NavBarView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.6f * dp);
        stroke.setPathEffect(new android.graphics.CornerPathEffect(2.2f * dp));
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        setTheme(false);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void apply(SharedPreferences p) {
        setTheme(p.getBoolean("dark", false));
        order = p.getBoolean("back_left", false) ? new int[]{BACK, HOME, RECENTS} : new int[]{RECENTS, HOME, BACK};
        vibrate = p.getBoolean("vibrate", true);
        invalidate();
    }

    void setOrientation(boolean vertical, boolean reversed) {
        this.vertical = vertical;
        this.reversed = reversed;
        invalidate();
    }

    void setImeBack(boolean on) {
        if (imeBack != on) {
            imeBack = on;
            invalidate();
        }
    }

    void setHome(boolean home, android.graphics.Bitmap strip) {
        onHome = home;
        homeStrip = strip;
        invalidate();
    }

    private int tint, tintFrom, tintTo;
    private android.animation.ValueAnimator tintAnim;

    /**
     * A colour laid over the wallpaper strip so the bar matches what is above it:
     * the app drawer's dim, Recents, the power menu. Fades like the screen does.
     */
    void setTint(int color, boolean animate) {
        if (color == tintTo && (tintAnim != null || tint == color)) return;
        if (tintAnim != null) tintAnim.cancel();
        tintAnim = null;
        tintTo = color;
        if (!animate || !isAttachedToWindow()) {
            tint = color;
            invalidate();
            return;
        }
        tintFrom = tint;
        final android.animation.ArgbEvaluator ev = new android.animation.ArgbEvaluator();
        tintAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        tintAnim.setDuration(220);
        tintAnim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                tint = (Integer) ev.evaluate((float) a.getAnimatedValue(), tintFrom, tintTo);
                invalidate();
            }
        });
        tintAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                tintAnim = null;
            }
        });
        tintAnim.start();
    }

    private float dim;

    /** Darkens the bar along with the notification panel's dim. */
    void setDim(float a) {
        if (a != dim) {
            dim = a;
            invalidate();
        }
    }

    void setTheme(boolean dark) {
        darkTheme = dark;
        bg = dark ? 0xFF000000 : 0xFFF8F8F8;
        fg = dark ? 0xFFE8E8E8 : 0xFF505050;
        pressColor = dark ? 0x40FFFFFF : 0x22000000;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        int iconColor = fg;
        int press = pressColor;
        if (onHome) {
            // Home screen: the bar shows the wallpaper and the buttons turn white.
            if (homeStrip != null) {
                // Exactly the wallpaper, so the bar disappears into the screen.
                c.drawBitmap(homeStrip, null, new RectF(0, 0, getWidth(), getHeight()), bitmapPaint);
            } else {
                c.drawColor(0xFF000000);
            }
            if ((tint >>> 24) != 0) c.drawColor(tint);
            iconColor = 0xFFFFFFFF;
            press = 0x40FFFFFF;
        } else {
            c.drawColor(bg);
        }
        if (dim > 0f) {
            // Same black as the panel's dim (0x8C at full), and the buttons fade to white.
            c.drawColor(((int) (dim * 0x8C) << 24));
            iconColor = blend(iconColor, 0xFFFFFFFF, dim);
        }
        // Button centres measured from a Galaxy S8 screenshot: 22.5%, 50% and 77.5% along the bar.
        float length = vertical ? getHeight() : getWidth();
        for (int i = 0; i < 3; i++) {
            int pos = reversed ? 2 - i : i;
            float along = length * POS[pos];
            float cx = vertical ? getWidth() / 2f : along;
            float cy = vertical ? along : getHeight() / 2f;
            if (i == pressed && pressAlpha > 0) {
                fill.setColor(press);
                fill.setAlpha((int) (Math.min(1f, pressAlpha) * (press >>> 24)));
                c.drawCircle(cx, cy, Math.min(Math.min(getWidth(), getHeight()) * 0.46f, 22 * dp), fill);
            }
            stroke.setColor(iconColor);
            fill.setColor(iconColor);
            drawIcon(c, order[i], cx, cy);
        }
    }

    /**
     * Icons traced from a Galaxy S8 Samsung Experience screenshot. One unit is one
     * pixel of that 220 px-wide screenshot (about 1.64 dp); coordinates are relative
     * to the icon's centre. Same shapes as navbar/make_icons.py.
     */
    private void drawIcon(Canvas c, int which, float cx, float cy) {
        float k = 1.64f * dp;
        path.reset();
        switch (which) {
            case RECENTS:
                // Two offset lines: the upper one hooks up at its right end, the lower one down at its left end.
                path.moveTo(cx - 4 * k, cy - 1.6f * k);
                path.lineTo(cx + 4 * k, cy - 1.6f * k);
                path.lineTo(cx + 4 * k, cy - 4.6f * k);
                path.moveTo(cx + 4 * k, cy + 1.4f * k);
                path.lineTo(cx - 4 * k, cy + 1.4f * k);
                path.lineTo(cx - 4 * k, cy + 4.6f * k);
                break;
            case HOME: {
                // A square drawn as two L shapes, open at the top-right and bottom-left corners.
                float l = cx - 4.3f * k, r = cx + 4.3f * k, t = cy - 4.4f * k, b = cy + 4.4f * k;
                path.moveTo(r, t);
                path.lineTo(l, t);
                path.lineTo(l, b);
                path.moveTo(r, t + 2.4f * k);
                path.lineTo(r, b);
                path.lineTo(l + 1.8f * k, b);
                break;
            }
            default:
                if (imeBack) {
                    path.moveTo(cx - 4.5f * k, cy - 2.2f * k);
                    path.lineTo(cx, cy + 2.3f * k);
                    path.lineTo(cx + 4.5f * k, cy - 2.2f * k);
                    break;
                }
                // Left arrow; the lower arm stops short of the shaft.
                path.moveTo(cx - 0.4f * k, cy - 4.5f * k);
                path.lineTo(cx - 4.6f * k, cy - 0.3f * k);
                path.lineTo(cx + 4.6f * k, cy - 0.3f * k);
                path.moveTo(cx - 2.9f * k, cy + 1.8f * k);
                path.lineTo(cx - 0.2f * k, cy + 4.5f * k);
                break;
        }
        c.drawPath(path, stroke);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        float f = vertical ? ev.getY() / getHeight() : ev.getX() / getWidth();
        int pos = f < 0.3625f ? 0 : (f < 0.6375f ? 1 : 2);
        int slotIndex = reversed ? 2 - pos : pos;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = slotIndex;
                longFired = false;
                pressAlpha = 1f;
                if (vibrate) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                postDelayed(longPress, 500);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (slotIndex != pressed) cancelPress();
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (pressed >= 0 && !longFired && listener != null) listener.onPress(order[pressed]);
                fadePress();
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancelPress();
                return true;
            default:
                return true;
        }
    }

    private void cancelPress() {
        removeCallbacks(longPress);
        fadePress();
    }

    private void fadePress() {
        final int which = pressed;
        if (which < 0) return;
        post(new Runnable() {
            @Override public void run() {
                if (pressed != which) return;
                pressAlpha -= 0.12f;
                if (pressAlpha <= 0) {
                    pressed = -1;
                    pressAlpha = 0;
                } else {
                    postOnAnimation(this);
                }
                invalidate();
            }
        });
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = (int) (((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
}
