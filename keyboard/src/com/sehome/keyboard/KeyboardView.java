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

    static final int TB_EMOJI = 0, TB_SETTINGS = 1, TB_HIDE = 2, TB_NUMBERS = 3, TB_STICKER = 4, TB_GIF = 5, TB_VOICE = 6;
    /** Toolbar order, as on the Samsung Experience 9 keyboard. */
    private static final int[] TOOLBAR = {TB_NUMBERS, TB_EMOJI, TB_STICKER, TB_GIF, TB_VOICE, TB_SETTINGS, TB_HIDE};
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
            // Measured from Samsung Experience 9 screen recordings.
            bg = 0xFFDCDFE2; keyColor = 0xFFFFFFFF; fnColor = 0xFFEBECEE; textColor = 0xFF111111;
            hintColor = 0xFF8E8E93; shadowColor = 0x1F000000; iconColor = 0xFF4A4A4A;
        }
        accent = 0xFF3A9AD9;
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
        toolbarH = 46 * dp;
        int rowsN = rows == null ? 5 : Math.max(4, rows.size());
        int h = Math.round(toolbarH + Math.max(4 * 54, rowsN * 50) * dp + 4 * dp);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutKeys();
    }

    private void layoutKeys() {
        if (rows == null || getWidth() == 0) return;
        float top = toolbarH;
        // Samsung's number row is a little shorter than the letter rows.
        boolean digitRow = rows.size() == 5 && !rows.get(0).isEmpty() && "1".equals(rows.get(0).get(0).label);
        float firstW = digitRow ? 0.84f : 1f;
        float rowH = (getHeight() - toolbarH - 4 * dp) / (rows.size() - 1 + firstW);
        float side = 3 * dp;
        float y = top;
        float usable = getWidth() - 2 * side;
        for (int r = 0; r < rows.size(); r++) {
            List<Layouts.Key> row = rows.get(r);
            float total = 0;
            for (Layouts.Key k : row) total += k.weight;
            float unit = usable / total;
            float x = side;
            for (Layouts.Key k : row) {
                k.x = x;
                k.y = y;
                k.w = k.weight * unit;
                k.h = r == 0 ? rowH * firstW : rowH;
                x += k.w;
            }
            y += r == 0 ? rowH * firstW : rowH;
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

    private float toolbarSlot() {
        return getWidth() / (float) TOOLBAR.length;
    }

    private void drawToolbar(Canvas c) {
        float cy = toolbarH / 2f;
        float s = 24 * dp;
        float slot = toolbarSlot();
        for (int i = 0; i < TOOLBAR.length; i++) {
            float cx = slot * i + slot / 2f;
            int b = TOOLBAR[i];
            int col = (b == TB_EMOJI && emojiMode) ? accent : (b == TB_HIDE ? 0xFF8A8A8E : iconColor);
            switch (b) {
                case TB_NUMBERS: drawTCircle(c, cx, cy, s, col); break;
                case TB_EMOJI: drawSmiley(c, cx, cy, s, col); break;
                case TB_STICKER: drawSticker(c, cx, cy, s, col); break;
                case TB_GIF: drawGif(c, cx, cy, s, col); break;
                case TB_VOICE: drawMic(c, cx, cy, s, col); break;
                case TB_SETTINGS: drawGear(c, cx, cy, s, col); break;
                default: drawChevronDown(c, cx, cy, s * 0.8f, col); break;
            }
            if (b == TB_NUMBERS) {
                stroke(0xFFB9BCC0, 1 * dp);
                c.drawLine(slot - 0.5f * dp, cy - 11 * dp, slot - 0.5f * dp, cy + 11 * dp, strokePaint);
            }
        }
    }

    private int toolbarButtonAt(float x) {
        int i = (int) (x / toolbarSlot());
        return i >= 0 && i < TOOLBAR.length ? TOOLBAR[i] : -1;
    }

    private void drawTCircle(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 24f;
        stroke(color, 1.4f * dp);
        c.drawArc(new RectF(cx - 9 * u, cy - 9 * u, cx + 9 * u, cy + 9 * u), 300, 290, false, strokePaint);
        Path p = new Path();
        p.moveTo(cx + 2 * u, cy - 9.8f * u); p.lineTo(cx + 5 * u, cy - 7.6f * u); p.lineTo(cx + 2.4f * u, cy - 5.3f * u);
        c.drawPath(p, strokePaint);
        c.drawLine(cx - 3.6f * u, cy - 4 * u, cx + 3.6f * u, cy - 4 * u, strokePaint);
        c.drawLine(cx, cy - 4 * u, cx, cy + 5 * u, strokePaint);
    }

    private void drawSticker(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 24f;
        stroke(color, 1.4f * dp);
        Path p = new Path();
        p.moveTo(cx - 8 * u, cy - 8 * u); p.lineTo(cx + 8 * u, cy - 8 * u); p.lineTo(cx + 8 * u, cy + 2 * u);
        p.lineTo(cx + 2 * u, cy + 8 * u); p.lineTo(cx - 8 * u, cy + 8 * u); p.close();
        c.drawPath(p, strokePaint);
        Path f = new Path();
        f.moveTo(cx + 8 * u, cy + 2 * u); f.lineTo(cx + 2 * u, cy + 2 * u); f.lineTo(cx + 2 * u, cy + 8 * u);
        c.drawPath(f, strokePaint);
        fillPaint.setColor(color);
        c.drawCircle(cx - 3.3f * u, cy - 3 * u, 1.1f * u, fillPaint);
        c.drawCircle(cx + 2.3f * u, cy - 3 * u, 1.1f * u, fillPaint);
        c.drawArc(new RectF(cx - 4.5f * u, cy - 3 * u, cx + 2.5f * u, cy + 2.5f * u), 30, 120, false, strokePaint);
    }

    private void drawGif(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 24f;
        stroke(color, 1.4f * dp);
        c.drawRoundRect(new RectF(cx - 9 * u, cy - 7 * u, cx + 9 * u, cy + 6 * u), 2 * u, 2 * u, strokePaint);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(7.5f * u);
        textPaint.setColor(color);
        c.drawText("GIF", cx, cy + 1.6f * u, textPaint);
        Path p = new Path();
        p.moveTo(cx + 4 * u, cy + 4 * u); p.lineTo(cx + 9 * u, cy + 7.5f * u); p.lineTo(cx + 4 * u, cy + 10 * u); p.close();
        fillPaint.setColor(color);
        c.drawPath(p, fillPaint);
    }

    private void drawMic(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 24f;
        fillPaint.setColor(color);
        c.drawRoundRect(new RectF(cx - 3.2f * u, cy - 10 * u, cx + 3.2f * u, cy + 3 * u), 3.2f * u, 3.2f * u, fillPaint);
        stroke(color, 1.4f * dp);
        c.drawArc(new RectF(cx - 6.5f * u, cy - 5 * u, cx + 6.5f * u, cy + 6.5f * u), 0, 180, false, strokePaint);
        c.drawLine(cx, cy + 6.5f * u, cx, cy + 10 * u, strokePaint);
    }

    private void drawKey(Canvas c, Layouts.Key k) {
        boolean fn = k.code < 0;
        boolean isPressed = k == pressed;
        float padX = 2.4f * dp, padY = 3.6f * dp;
        RectF r = new RectF(k.x + padX, k.y + padY, k.x + k.w - padX, k.y + k.h - padY);
        float radius = 5.5f * dp;

        fillPaint.setColor(shadowColor);
        c.drawRoundRect(new RectF(r.left, r.top + 1.2f * dp, r.right, r.bottom + 1.2f * dp), radius, radius, fillPaint);
        int color = fn ? fnColor : keyColor;
        if (isPressed) color = blend(color, 0xFF000000, 0.12f);
        fillPaint.setColor(color);
        c.drawRoundRect(r, radius, radius, fillPaint);

        float cx = r.centerX(), cy = r.centerY();
        int fg = textColor;
        switch (k.code) {
            case Layouts.SHIFT:
                drawShift(c, cx, cy, 22 * dp, shift > 0 ? accent : iconColor, shift == 2);
                return;
            case Layouts.DEL:
                drawBackspace(c, cx, cy, 21 * dp, iconColor);
                return;
            case Layouts.EMOJI_PREV:
            case Layouts.EMOJI_NEXT: {
                // Line chevrons: the "◀ ▶" characters show up as colour emoji on Samsung phones.
                float u = dp;
                float dir = k.code == Layouts.EMOJI_PREV ? -1 : 1;
                stroke(iconColor, 1.6f * dp);
                Path p = new Path();
                p.moveTo(cx - dir * 3.5f * u, cy - 7 * u);
                p.lineTo(cx + dir * 3.5f * u, cy);
                p.lineTo(cx - dir * 3.5f * u, cy + 7 * u);
                c.drawPath(p, strokePaint);
                return;
            }
            case Layouts.ENTER:
                if (enterKind == ENTER_SEARCH) drawSearch(c, cx, cy, 20 * dp, fg);
                else if (enterKind == ENTER_TEXT) label(c, enterText, cx, cy, 14, fg, true);
                else drawReturn(c, cx, cy, 24 * dp, iconColor);
                return;
            default:
                break;
        }
        if (k.isSpace()) {
            if (k.w > 3 * 30 * dp) label(c, spaceLabel, cx, cy, 13, iconColor, false);
            return;
        }
        if (k.code < 0) {
            label(c, k.label, cx, cy, 17, fg, false);
            return;
        }
        String text = k.label;
        if (k.isLetter() && shift > 0) text = text.toUpperCase();
        float size = emojiMode ? 24 : (k.label.length() > 1 ? 18 : 21);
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
        float u = s / 24f;
        stroke(color, 1.5f * dp);
        Path p = new Path();
        p.moveTo(cx + 8 * u, cy - 6 * u);
        p.lineTo(cx + 8 * u, cy + 2 * u);
        p.lineTo(cx - 8 * u, cy + 2 * u);
        c.drawPath(p, strokePaint);
        Path h = new Path();
        h.moveTo(cx - 3.5f * u, cy - 2.5f * u);
        h.lineTo(cx - 8 * u, cy + 2 * u);
        h.lineTo(cx - 3.5f * u, cy + 6.5f * u);
        c.drawPath(h, strokePaint);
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
        float u = s / 24f;
        stroke(color, 1.4f * dp);
        Path p = new Path();
        int teeth = 8;
        for (int i = 0; i < teeth * 4; i++) {
            double a = Math.PI * 2 * i / (teeth * 4) - Math.PI / 2;
            float r = (i % 4 == 1 || i % 4 == 2) ? 10f * u : 7.6f * u;
            float x = cx + (float) Math.cos(a) * r, yy = cy + (float) Math.sin(a) * r;
            if (i == 0) p.moveTo(x, yy); else p.lineTo(x, yy);
        }
        p.close();
        c.drawPath(p, strokePaint);
        c.drawCircle(cx, cy, 3.2f * u, strokePaint);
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
