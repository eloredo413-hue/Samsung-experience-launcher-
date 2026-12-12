package com.sehome.experience;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * The Samsung Experience 9 shutdown prompt: Power off, Restart and Emergency mode
 * stacked down the middle as outlined rounded squares. Tap one and it moves to the
 * centre and grows ("Tap again to turn off your phone"); tap it again to confirm.
 */
final class PowerMenuView extends View {
    static final int POWER_OFF = 0, RESTART = 1, EMERGENCY = 2;

    interface Listener {
        void confirm(int action);
        void dismiss();
    }

    private static final int RED = 0xFFE5483E, GREEN = 0xFF9CC63B;
    private static final String[] LABEL = {"Power off", "Restart", "Emergency mode"};
    private static final String[] HINT = {
        "Tap again to turn off your phone",
        "Tap again to restart your phone",
        "Tap again to turn on Emergency mode",
    };
    // Icon centres down the screen, measured from Samsung Experience 9.
    private static final float[] Y = {0.28f, 0.487f, 0.692f};
    private static final float SELECTED_Y = 0.455f;

    private final Listener listener;
    private final float dp;
    private final boolean emergencyOn;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float enter;          // open animation 0..1
    private int selected = -1;
    private float sel;            // selection animation 0..1
    private ValueAnimator selAnim;
    private boolean confirmed, closing;
    private final boolean[] available = {true, true, true};

    private final android.graphics.Bitmap blurred;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);

    PowerMenuView(Context c, Listener l, boolean emergencyOn, android.graphics.Bitmap wallpaper) {
        super(c);
        // A tiny copy stretched back up with filtering: a cheap blur of the wallpaper,
        // which also hides One UI's own menu underneath.
        android.graphics.Bitmap b = null;
        if (wallpaper != null) {
            try {
                android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(wallpaper,
                        Math.max(1, wallpaper.getWidth() / 24), Math.max(1, wallpaper.getHeight() / 24), true);
                b = android.graphics.Bitmap.createScaledBitmap(small,
                        Math.max(1, wallpaper.getWidth() / 4), Math.max(1, wallpaper.getHeight() / 4), true);
            } catch (Throwable ignored) {
            }
        }
        blurred = b;
        listener = l;
        this.emergencyOn = emergencyOn;
        dp = c.getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    /** Hides a button One UI's own menu does not have. */
    void setAvailable(int action, boolean on) {
        available[action] = on;
        invalidate();
    }

    void animateIn() {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(250);
        a.setInterpolator(new DecelerateInterpolator());
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                enter = (float) v.getAnimatedValue();
                invalidate();
            }
        });
        a.start();
        requestFocus();
    }

    void animateOut(final Runnable end) {
        if (closing) return;
        closing = true;
        ValueAnimator a = ValueAnimator.ofFloat(enter, 0f);
        a.setDuration(180);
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

    private void select(int i) {
        if (selAnim != null) selAnim.cancel();
        final boolean on = i >= 0;
        if (on) selected = i;
        selAnim = ValueAnimator.ofFloat(sel, on ? 1f : 0f);
        selAnim.setDuration(260);
        selAnim.setInterpolator(new DecelerateInterpolator(1.5f));
        selAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                sel = (float) v.getAnimatedValue();
                invalidate();
            }
        });
        selAnim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                if (!on && sel == 0f) selected = -1;
            }
        });
        selAnim.start();
    }

    // ------------------------------------------------------------ drawing

    private float iconSize() {
        return Math.min(getWidth() * 0.165f, 70 * dp);
    }

    private float centreY(int i) {
        float y = Y[i] * getHeight();
        if (i == selected) y += (SELECTED_Y * getHeight() - y) * sel;
        return y;
    }

    @Override
    protected void onDraw(Canvas c) {
        // One UI blurs the screen behind its menu; this darkens it like Samsung Experience did.
        if (blurred != null) {
            bmp.setAlpha(Math.round(255 * enter));
            c.drawBitmap(blurred, null, new RectF(0, 0, getWidth(), getHeight()), bmp);
            c.drawColor(Color.argb(Math.round(0xC8 * enter), 0x0B, 0x0E, 0x13));
        } else {
            c.drawColor(Color.argb(Math.round(0xF4 * enter), 0x0B, 0x0E, 0x13));
        }
        for (int i = 0; i < 3; i++) {
            if (!available[i]) continue;
            float a = enter;
            if (selected >= 0 && i != selected) a *= 1f - sel;
            if (a <= 0.01f) continue;
            float scale = i == selected ? 1f + 0.3f * sel : 1f;
            drawButton(c, i, getWidth() / 2f, centreY(i), scale, a);
        }
    }

    private void drawButton(Canvas c, int i, float cx, float cy, float scale, float alpha) {
        int col = i == RESTART ? GREEN : RED;
        int ca = Math.round(255 * alpha);
        float s = iconSize() * scale;
        RectF box = new RectF(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f);
        // A faint fill inside the outline, as on Samsung's icons.
        fill.setColor(Color.argb(Math.round(0x22 * alpha), Color.red(col), Color.green(col), Color.blue(col)));
        c.drawRoundRect(box, s * 0.3f, s * 0.3f, fill);
        stroke.setColor(Color.argb(ca, Color.red(col), Color.green(col), Color.blue(col)));
        stroke.setStrokeWidth(1.6f * dp * scale);
        c.drawRoundRect(box, s * 0.3f, s * 0.3f, stroke);

        float u = s / 70f;
        stroke.setStrokeWidth(2f * dp * scale);
        if (i == POWER_OFF) {
            c.drawArc(new RectF(cx - 15 * u, cy - 14 * u, cx + 15 * u, cy + 16 * u), -55, 290, false, stroke);
            c.drawLine(cx, cy - 18 * u, cx, cy - 1 * u, stroke);
        } else if (i == RESTART) {
            // Circular arrow with the power line at the top.
            c.drawArc(new RectF(cx - 15 * u, cy - 14 * u, cx + 15 * u, cy + 16 * u), -55, 250, false, stroke);
            c.drawLine(cx, cy - 18 * u, cx, cy - 1 * u, stroke);
            double ang = Math.toRadians(-55 + 250);
            float ex = cx + (float) Math.cos(ang) * 15 * u, ey = cy + 1 * u + (float) Math.sin(ang) * 15 * u;
            Path p = new Path();
            p.moveTo(ex - 7 * u, ey - 1 * u);
            p.lineTo(ex, ey);
            p.lineTo(ex + 1 * u, ey + 7 * u);
            c.drawPath(p, stroke);
        } else {
            // Beacon: a dome with "!" on a base.
            Path p = new Path();
            p.moveTo(cx - 11 * u, cy + 11 * u);
            p.lineTo(cx - 11 * u, cy - 4 * u);
            p.arcTo(new RectF(cx - 11 * u, cy - 15 * u, cx + 11 * u, cy + 7 * u), 180, 180, false);
            p.lineTo(cx + 11 * u, cy + 11 * u);
            c.drawPath(p, stroke);
            c.drawLine(cx - 15 * u, cy + 14 * u, cx + 15 * u, cy + 14 * u, stroke);
            c.drawLine(cx, cy - 7 * u, cx, cy + 3 * u, stroke);
            fill.setColor(stroke.getColor());
            c.drawCircle(cx, cy + 7.5f * u, 1.4f * u * 1.2f, fill);
        }

        // Labels
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT);
        float ly = cy + s / 2f + (16 + 3 * scale) * dp;
        text.setTextSize((15 + 2.5f * (scale - 1f) / 0.3f) * dp);
        text.setColor(Color.argb(ca, 255, 255, 255));
        c.drawText(LABEL[i], cx, ly, text);
        if (i == EMERGENCY && !(i == selected && sel > 0.5f)) {
            text.setTextSize(13 * dp);
            text.setColor(Color.argb(Math.round(0xAA * alpha), 255, 255, 255));
            c.drawText(emergencyOn ? "On" : "Off", cx, ly + 17 * dp, text);
        }
        if (i == selected && sel > 0f) {
            text.setTextSize(13 * dp);
            text.setColor(Color.argb(Math.round(0xCC * alpha * sel), 255, 255, 255));
            c.drawText(confirmed ? "Please wait…" : HINT[i], cx, ly + 21 * dp, text);
        }
    }

    // ------------------------------------------------------------ touch

    private int buttonAt(float x, float y) {
        float half = iconSize() * 0.75f;
        for (int i = 0; i < 3; i++) {
            if (!available[i]) continue;
            if (selected >= 0 && i != selected) continue;
            float s = i == selected ? 1f + 0.3f * sel : 1f;
            float cy = centreY(i) + 12 * dp;
            if (Math.abs(x - getWidth() / 2f) < Math.max(half * s, 70 * dp) && Math.abs(y - cy) < half * s + 18 * dp) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (closing || confirmed) return true;
        if (ev.getActionMasked() != MotionEvent.ACTION_UP) return true;
        int i = buttonAt(ev.getX(), ev.getY());
        if (selected >= 0 && sel > 0.5f) {
            if (i == selected) {
                confirmed = true;
                invalidate();
                listener.confirm(selected);
            } else {
                select(-1);
            }
        } else if (i >= 0) {
            select(i);
        } else {
            listener.dismiss();
        }
        return true;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (selected >= 0 && !confirmed) select(-1); else listener.dismiss();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
