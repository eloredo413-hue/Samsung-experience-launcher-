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
        stroke.setStrokeWidth(1.5f * dp);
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
                c.drawBitmap(homeStrip, null, new RectF(0, 0, getWidth(), getHeight()), bitmapPaint);
                c.drawColor(0x33000000);
            } else {
                c.drawColor(0xFF000000);
            }
            iconColor = 0xFFFFFFFF;
            press = 0x40FFFFFF;
        } else {
            c.drawColor(bg);
        }
        // Samsung Experience spaces the three buttons evenly along the bar.
        float slot = (vertical ? getHeight() : getWidth()) / 3f;
        for (int i = 0; i < 3; i++) {
            int pos = reversed ? 2 - i : i;
            float along = slot * pos + slot / 2f;
            float cx = vertical ? getWidth() / 2f : along;
            float cy = vertical ? along : getHeight() / 2f;
            if (i == pressed && pressAlpha > 0) {
                fill.setColor(press);
                fill.setAlpha((int) (Math.min(1f, pressAlpha) * (press >>> 24)));
                c.drawCircle(cx, cy, Math.min(Math.min(getWidth(), getHeight()) * 0.48f, 24 * dp), fill);
            }
            stroke.setColor(iconColor);
            fill.setColor(iconColor);
            drawIcon(c, order[i], cx, cy);
        }
    }

    /** Icons on a 100-unit box 48dp wide, matching navbar/make_icons.py. */
    private void drawIcon(Canvas c, int which, float cx, float cy) {
        float u = 48 * dp / 100f;
        float ox = cx - 50 * u, oy = cy - 50 * u;
        switch (which) {
            case RECENTS: {
                // Two overlapping rounded squares; the front one hides the back one's corner.
                RectF back = new RectF(ox + 41 * u, oy + 28 * u, ox + 69 * u, oy + 56 * u);
                RectF front = new RectF(ox + 31 * u, oy + 40 * u, ox + 59 * u, oy + 68 * u);
                c.save();
                c.clipRect(front.left - 2.5f * dp, front.top - 2.5f * dp, front.right + 2.5f * dp, front.bottom + 2.5f * dp,
                        android.graphics.Region.Op.DIFFERENCE);
                c.drawRoundRect(back, 4 * u, 4 * u, stroke);
                c.restore();
                c.drawRoundRect(front, 4 * u, 4 * u, stroke);
                break;
            }
            case HOME:
                c.drawRoundRect(new RectF(ox + 29 * u, oy + 37 * u, ox + 71 * u, oy + 63 * u), 9 * u, 9 * u, stroke);
                break;
            default: {
                if (imeBack) {
                    path.reset();
                    path.moveTo(ox + 37 * u, oy + 44 * u);
                    path.lineTo(ox + 50 * u, oy + 57 * u);
                    path.lineTo(ox + 63 * u, oy + 44 * u);
                    c.drawPath(path, stroke);
                    break;
                }
                // U-turn arrow: head on the left, line to the right curving down and back.
                float top = oy + 36 * u, bottom = oy + 64 * u, r = (bottom - top) / 2f, x = ox + 59 * u;
                path.reset();
                path.moveTo(ox + 30 * u, top);
                path.lineTo(x, top);
                path.arcTo(new RectF(x - r, top, x + r, bottom), 270, 180, false);
                path.lineTo(ox + 42 * u, bottom);
                float h = 9 * u, ax = ox + 30 * u;
                path.moveTo(ax + h, top - h);
                path.lineTo(ax, top);
                path.lineTo(ax + h, top + h);
                c.drawPath(path, stroke);
                break;
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        float along = vertical ? ev.getY() / (getHeight() / 3f) : ev.getX() / (getWidth() / 3f);
        int pos = Math.max(0, Math.min(2, (int) along));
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
}
