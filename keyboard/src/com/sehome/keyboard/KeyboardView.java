package com.sehome.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/** Draws the keys and turns touches into key events. */
final class KeyboardView extends View {
    interface Listener {
        void onKey(Layouts.Key k);
        void onLongPress(Layouts.Key k);
        void onDelete();
        void onShift();
        void onToolbar(int button);
    }

    static final int TB_EMOJI = 0, TB_SETTINGS = 1, TB_HIDE = 2, TB_NUMBERS = 3;
    static final int ENTER_RETURN = 0, ENTER_SEARCH = 1, ENTER_TEXT = 2;

    private final Listener listener;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    private List<List<Layouts.Key>> rows;
    private int bg, keyColor, fnColor, textColor, hintColor, shadowColor, iconColor, accent;
    private int shift; // 0 off, 1 once, 2 caps lock
    private int enterKind = ENTER_RETURN;
    private String enterText = "";
    private String spaceLabel = "English (US)";
    private boolean emojiMode;

    private Layouts.Key pressed;
    private int pressedPointer = -1;
    private boolean longFired;
    private String previewOverride;
    private float toolbarH;
    private int toolbarDown = -1;

    KeyboardView(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        dp = c.getResources().getDisplayMetrics().density;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        textPaint.setTextAlign(Paint.Align.CENTER);
        setTheme(false);
    }

    void setTheme(boolean dark) {
        if (dark) {
            bg = 0xFF1C1C1E; keyColor = 0xFF3A3A3D; fnColor = 0xFF2A2A2D; textColor = 0xFFF2F2F2;
            hintColor = 0xFF9A9A9E; shadowColor = 0x66000000; iconColor = 0xFFBDBDC2;
        } else {
            bg = 0xFFE4E6EA; keyColor = 0xFFFFFFFF; fnColor = 0xFFCDD1D7; textColor = 0xFF1F1F1F;
            hintColor = 0xFF8E8E93; shadowColor = 0x29000000; iconColor = 0xFF6B6B70;
        }
        accent = 0xFF3E91FF;
        invalidate();
    }

    void setRows(List<List<Layouts.Key>> rows, boolean emoji) {
        this.rows = rows;
        this.emojiMode = emoji;
        cancelPress();
        requestLayout();
        layoutKeys();
        invalidate();
    }

    void setShift(int s) { shift = s; invalidate(); }
    void setSpaceLabel(String s) { spaceLabel = s; invalidate(); }

    void setEnter(int kind, String text) {
        enterKind = kind;
        enterText = text == null ? "" : text;
        invalidate();
    }

    // ------------------------------------------------------------ layout

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        toolbarH = 40 * dp;
        int h = Math.round(toolbarH + 4 * 54 * dp + 6 * dp);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutKeys();
    }

    private void layoutKeys() {
        if (rows == null || getWidth() == 0) return;
        float top = toolbarH;
        float rowH = (getHeight() - toolbarH - 6 * dp) / rows.size();
        float side = 3 * dp;
        float usable = getWidth() - 2 * side;
        for (int r = 0; r < rows.size(); r++) {
            List<Layouts.Key> row = rows.get(r);
            float total = 0;
            for (Layouts.Key k : row) total += k.weight;
            float unit = usable / total;
            float x = side;
            for (Layouts.Key k : row) {
                k.x = x;
                k.y = top + r * rowH;
                k.w = k.weight * unit;
                k.h = rowH;
                x += k.w;
            }
        }
    }

    // ------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(bg);
        drawToolbar(c);
        if (rows == null) return;
        for (List<Layouts.Key> row : rows) {
            for (Layouts.Key k : row) {
                if (k.code != Layouts.SPACER) drawKey(c, k);
            }
        }
        if (pressed != null && pressed.code == Layouts.CHAR && !pressed.isSpace()) drawPreview(c, pressed);
    }

    private void drawToolbar(Canvas c) {
        float cy = toolbarH / 2f;
        float s = 22 * dp;
        drawSmiley(c, 26 * dp, cy, s, emojiMode ? accent : iconColor);
        drawGear(c, 70 * dp, cy, s, iconColor);
        textPaint.setColor(iconColor);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(14 * dp);
        c.drawText("123", 114 * dp, cy + 5 * dp, textPaint);
        drawChevronDown(c, getWidth() - 26 * dp, cy, s, iconColor);
    }

    private int toolbarButtonAt(float x) {
        if (x < 48 * dp) return TB_EMOJI;
        if (x < 92 * dp) return TB_SETTINGS;
        if (x < 136 * dp) return TB_NUMBERS;
        if (x > getWidth() - 52 * dp) return TB_HIDE;
        return -1;
    }

    private void drawKey(Canvas c, Layouts.Key k) {
        boolean fn = k.code < 0 && k.code != Layouts.ENTER || k.code == Layouts.ENTER;
        boolean isPressed = k == pressed;
        float padX = 2.6f * dp, padY = 4 * dp;
        RectF r = new RectF(k.x + padX, k.y + padY, k.x + k.w - padX, k.y + k.h - padY);
        float radius = 6 * dp;

        fillPaint.setColor(shadowColor);
        c.drawRoundRect(new RectF(r.left, r.top + 1.2f * dp, r.right, r.bottom + 1.2f * dp), radius, radius, fillPaint);
        int color = fn ? fnColor : keyColor;
        if (k.code == Layouts.SHIFT && shift == 2) color = accent;
        if (isPressed) color = blend(color, 0xFF000000, 0.12f);
        fillPaint.setColor(color);
        c.drawRoundRect(r, radius, radius, fillPaint);

        float cx = r.centerX(), cy = r.centerY();
        int fg = (k.code == Layouts.SHIFT && shift == 2) ? 0xFFFFFFFF : textColor;
        switch (k.code) {
            case Layouts.SHIFT:
                drawShift(c, cx, cy, 20 * dp, fg, shift > 0);
                return;
            case Layouts.DEL:
                drawBackspace(c, cx, cy, 22 * dp, fg);
                return;
            case Layouts.ENTER:
                if (enterKind == ENTER_SEARCH) drawSearch(c, cx, cy, 20 * dp, fg);
                else if (enterKind == ENTER_TEXT) label(c, enterText, cx, cy, 14, fg, true);
                else drawReturn(c, cx, cy, 20 * dp, fg);
                return;
            default:
                break;
        }
        if (k.isSpace()) {
            if (k.w > 3 * 30 * dp) label(c, spaceLabel, cx, cy, 12, hintColor, false);
            return;
        }
        if (k.code < 0) {
            label(c, k.label, cx, cy, 15, fg, true);
            return;
        }
        String text = k.label;
        if (k.isLetter() && shift > 0) text = text.toUpperCase();
        float size = emojiMode ? 24 : (k.label.length() > 1 ? 18 : 22);
        label(c, text, cx, cy, size, fg, false);
        if (k.hint != null) {
            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setTextSize(10 * dp);
            textPaint.setColor(hintColor);
            c.drawText(k.hint, r.right - 7 * dp, r.top + 12 * dp, textPaint);
        }
    }

    private void drawPreview(Canvas c, Layouts.Key k) {
        float w = Math.max(k.w * 1.25f, 44 * dp), hh = k.h * 1.15f;
        float cx = k.x + k.w / 2f;
        float left = Math.max(2 * dp, Math.min(cx - w / 2f, getWidth() - w - 2 * dp));
        float bottom = k.y + 4 * dp;
        float top = Math.max(0, bottom - hh);
        RectF r = new RectF(left, top, left + w, bottom);
        fillPaint.setColor(shadowColor);
        c.drawRoundRect(new RectF(r.left, r.top + 2 * dp, r.right, r.bottom + 2 * dp), 10 * dp, 10 * dp, fillPaint);
        fillPaint.setColor(keyColor == 0xFFFFFFFF ? 0xFFFFFFFF : blend(keyColor, 0xFFFFFFFF, 0.08f));
        c.drawRoundRect(r, 10 * dp, 10 * dp, fillPaint);
        String text = previewOverride != null ? previewOverride : k.label;
        if (previewOverride == null && k.isLetter() && shift > 0) text = text.toUpperCase();
        label(c, text, r.centerX(), r.centerY(), 30, previewOverride != null ? accent : textColor, false);
    }

    private void label(Canvas c, String s, float cx, float cy, float sp, int color, boolean bold) {
        textPaint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        textPaint.setTextSize(sp * dp);
        textPaint.setColor(color);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint);
    }

    private void stroke(int color, float width) {
        strokePaint.setColor(color);
        strokePaint.setStrokeWidth(width);
    }

    private void drawShift(Canvas c, float cx, float cy, float s, int color, boolean filled) {
        Path p = new Path();
        float u = s / 20f;
        p.moveTo(cx, cy - 9 * u);
        p.lineTo(cx + 8 * u, cy);
        p.lineTo(cx + 4 * u, cy);
        p.lineTo(cx + 4 * u, cy + 7 * u);
        p.lineTo(cx - 4 * u, cy + 7 * u);
        p.lineTo(cx - 4 * u, cy);
        p.lineTo(cx - 8 * u, cy);
        p.close();
        if (filled) {
            fillPaint.setColor(color);
            c.drawPath(p, fillPaint);
        } else {
            stroke(color, 1.7f * dp);
            c.drawPath(p, strokePaint);
        }
    }

    private void drawBackspace(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 22f;
        Path p = new Path();
        p.moveTo(cx - 10 * u, cy);
        p.lineTo(cx - 4 * u, cy - 7 * u);
        p.lineTo(cx + 10 * u, cy - 7 * u);
        p.lineTo(cx + 10 * u, cy + 7 * u);
        p.lineTo(cx - 4 * u, cy + 7 * u);
        p.close();
        stroke(color, 1.7f * dp);
        c.drawPath(p, strokePaint);
        c.drawLine(cx - 0.5f * u, cy - 3 * u, cx + 5.5f * u, cy + 3 * u, strokePaint);
        c.drawLine(cx + 5.5f * u, cy - 3 * u, cx - 0.5f * u, cy + 3 * u, strokePaint);
    }

    private void drawReturn(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 20f;
        stroke(color, 1.8f * dp);
        Path p = new Path();
        p.moveTo(cx + 7 * u, cy - 7 * u);
        p.lineTo(cx + 7 * u, cy + 2 * u);
        p.lineTo(cx - 7 * u, cy + 2 * u);
        c.drawPath(p, strokePaint);
        Path a = new Path();
        a.moveTo(cx - 3 * u, cy - 2 * u);
        a.lineTo(cx - 7 * u, cy + 2 * u);
        a.lineTo(cx - 3 * u, cy + 6 * u);
        c.drawPath(a, strokePaint);
    }

    private void drawSearch(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 20f;
        stroke(color, 2 * dp);
        c.drawCircle(cx - 1.5f * u, cy - 1.5f * u, 5.5f * u, strokePaint);
        c.drawLine(cx + 2.5f * u, cy + 2.5f * u, cx + 7 * u, cy + 7 * u, strokePaint);
    }

    private void drawSmiley(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 22f;
        stroke(color, 1.7f * dp);
        c.drawCircle(cx, cy, 9 * u, strokePaint);
        fillPaint.setColor(color);
        c.drawCircle(cx - 3.2f * u, cy - 2.5f * u, 1.3f * u, fillPaint);
        c.drawCircle(cx + 3.2f * u, cy - 2.5f * u, 1.3f * u, fillPaint);
        c.drawArc(new RectF(cx - 4.5f * u, cy - 2 * u, cx + 4.5f * u, cy + 5 * u), 20, 140, false, strokePaint);
    }

    private void drawGear(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 22f;
        stroke(color, 1.7f * dp);
        c.drawCircle(cx, cy, 6 * u, strokePaint);
        c.drawCircle(cx, cy, 2.3f * u, strokePaint);
        fillPaint.setColor(color);
        for (int i = 0; i < 8; i++) {
            c.save();
            c.rotate(i * 45f, cx, cy);
            c.drawRoundRect(new RectF(cx - 1.6f * u, cy - 9.6f * u, cx + 1.6f * u, cy - 5.6f * u), u, u, fillPaint);
            c.restore();
        }
    }

    private void drawChevronDown(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 22f;
        stroke(color, 1.9f * dp);
        Path p = new Path();
        p.moveTo(cx - 6 * u, cy - 3 * u);
        p.lineTo(cx, cy + 3 * u);
        p.lineTo(cx + 6 * u, cy - 3 * u);
        c.drawPath(p, strokePaint);
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bgc = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bgc - ag) * t) << 8)
                | (int) (ab + (bb - ab) * t);
    }

    // ------------------------------------------------------------ touch

    private Layouts.Key keyAt(float x, float y) {
        if (rows == null) return null;
        for (List<Layouts.Key> row : rows) {
            if (row.isEmpty() || y < row.get(0).y || y >= row.get(0).y + row.get(0).h) continue;
            Layouts.Key best = null;
            float bestDist = Float.MAX_VALUE;
            for (Layouts.Key k : row) {
                if (k.code == Layouts.SPACER) continue;
                if (k.contains(x, y)) return k;
                float d = Math.abs(x - (k.x + k.w / 2f));
                if (d < bestDist) { bestDist = d; best = k; }
            }
            return best;
        }
        return null;
    }

    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            Layouts.Key k = pressed;
            if (k == null) return;
            if (k.code == Layouts.DEL) {
                listener.onDelete();
                h.postDelayed(this, 55);
                return;
            }
            if (k.hint != null || k.longCode != 0) {
                longFired = true;
                previewOverride = k.hint;
                invalidate();
                listener.onLongPress(k);
            }
        }
    };

    private void press(Layouts.Key k, int pointer) {
        pressed = k;
        pressedPointer = pointer;
        longFired = false;
        previewOverride = null;
        if (k.code == Layouts.DEL) {
            listener.onDelete();
            h.postDelayed(longPress, 400);
        } else if (k.code == Layouts.SHIFT) {
            listener.onShift();
        } else {
            h.postDelayed(longPress, 380);
        }
        invalidate();
    }

    private void release(boolean commit) {
        h.removeCallbacks(longPress);
        Layouts.Key k = pressed;
        pressed = null;
        pressedPointer = -1;
        previewOverride = null;
        if (commit && k != null && !longFired && k.code != Layouts.DEL && k.code != Layouts.SHIFT) {
            listener.onKey(k);
        }
        invalidate();
    }

    private void cancelPress() {
        h.removeCallbacks(longPress);
        pressed = null;
        pressedPointer = -1;
        previewOverride = null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        int idx = ev.getActionIndex();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                float x = ev.getX(idx), y = ev.getY(idx);
                if (y < toolbarH) {
                    if (action == MotionEvent.ACTION_DOWN) toolbarDown = toolbarButtonAt(x);
                    return true;
                }
                // Fast typing: a second finger commits the first key straight away.
                if (pressed != null) release(true);
                Layouts.Key k = keyAt(x, y);
                if (k != null) press(k, ev.getPointerId(idx));
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (pressed != null && pressedPointer >= 0 && pressed.code != Layouts.DEL) {
                    int pi = ev.findPointerIndex(pressedPointer);
                    if (pi >= 0 && !longFired) {
                        Layouts.Key k = keyAt(ev.getX(pi), ev.getY(pi));
                        if (k != null && k != pressed && k.code != Layouts.SHIFT) {
                            h.removeCallbacks(longPress);
                            pressed = k;
                            h.postDelayed(longPress, 380);
                            invalidate();
                        }
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                if (toolbarDown >= 0 && action == MotionEvent.ACTION_UP) {
                    int b = toolbarButtonAt(ev.getX(idx));
                    if (b == toolbarDown && ev.getY(idx) < toolbarH + 10 * dp) listener.onToolbar(b);
                    toolbarDown = -1;
                }
                if (pressed != null && ev.getPointerId(idx) == pressedPointer) release(true);
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                toolbarDown = -1;
                release(false);
                return true;
            default:
                return true;
        }
    }
}
