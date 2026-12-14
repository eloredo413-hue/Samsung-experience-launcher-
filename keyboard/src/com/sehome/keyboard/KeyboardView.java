package com.sehome.keyboard;

import android.content.Context;
import android.graphics.Bitmap;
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
        /** @return false when there is no page that way (the grid springs back). */
        boolean onEmojiSwipe(int dir);
    }

    static final int TB_EMOJI = 0, TB_SETTINGS = 1, TB_HIDE = 2, TB_NUMBERS = 3, TB_STICKER = 4, TB_GIF = 5, TB_VOICE = 6;
    /** Toolbar order, as on the Samsung Experience 9 keyboard. */
    private static final int[] TOOLBAR = {TB_NUMBERS, TB_EMOJI, TB_STICKER, TB_GIF, TB_VOICE, TB_SETTINGS, TB_HIDE};
    /** Suggestion slots in the toolbar's word mode: TB_SUGGEST + 0..2. */
    static final int TB_SUGGEST = 10;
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
    private boolean emojiMode, dark;
    private float swipeX, swipeY;
    // Emoji pages: the grid follows the finger, then the old page slides out as the new one slides in.
    private boolean pageDragging;
    private float pageDx, snapX;
    private Bitmap pageSnap;
    private android.animation.ValueAnimator pageAnim;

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
        this.dark = dark;
        if (dark) {
            bg = 0xFF1C1C1E; keyColor = 0xFF3A3A3D; fnColor = 0xFF2C2C2F; textColor = 0xFFF2F2F2;
            hintColor = 0xFF9A9A9E; shadowColor = 0x66000000; iconColor = 0xFFBDBDC2;
        } else {
            // Measured from Samsung Experience 9 screen recordings.
            // Flat light keys on a light grey board; function keys look the same as letters.
            // Measured from the Samsung Experience 9 keyboard: white letters, grey function keys.
            bg = 0xFFDCDDE0; keyColor = 0xFFFAFAFA; fnColor = 0xFFE9EAED; textColor = 0xFF1F1F1F;
            hintColor = 0xFFA2A2A2; shadowColor = 0x10000000; iconColor = 0xFF3C3C3C;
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

    private String[] suggestions; // non-null: the toolbar shows words, as SE9 does while typing

    void setSuggestions(String[] words) {
        suggestions = words;
        invalidate();
    }

    boolean showingSuggestions() {
        return suggestions != null;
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
        // Samsung Experience 9: a toolbar (or word suggestions) above five rows of keys.
        toolbarH = 40 * dp;
        int h = Math.round(toolbarH + 5 * 50 * dp + 6 * dp);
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
        if (emojiMode && !dark) {
            fillPaint.setColor(0xFFFFFFFF);
            c.drawRect(0, toolbarH, getWidth(), getHeight(), fillPaint);
        }
        if (toolbarH > 0) drawToolbar(c);
        if (rows == null) return;
        if (emojiMode) drawEmojiDots(c);
        if (emojiMode) {
            drawEmojiGrid(c);
            List<Layouts.Key> bar = rows.get(rows.size() - 1);
            for (Layouts.Key k : bar) if (k.code != Layouts.SPACER) drawKey(c, k);
        } else {
            for (List<Layouts.Key> row : rows) {
                for (Layouts.Key k : row) {
                    if (k.code != Layouts.SPACER) drawKey(c, k);
                }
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
        boolean words = suggestions != null && !emojiMode;
        // The mode button: circling arrows around a "T" (toolbar) or a smiley (words).
        drawTCircle(c, slot / 2f, cy, s, iconColor, words);
        stroke(dark ? 0xFF4A4A4E : 0xFFBFC1C5, 1 * dp);
        c.drawLine(slot - 0.5f * dp, cy - 11 * dp, slot - 0.5f * dp, cy + 11 * dp, strokePaint);
        if (words) {
            float colW = slot * 5 / 3f;
            for (int i = 0; i < 3; i++) {
                String w = i < suggestions.length ? suggestions[i] : null;
                if (w == null || w.isEmpty()) continue;
                float cx = slot + colW * i + colW / 2f;
                textPaint.setTypeface(Typeface.DEFAULT);
                float size = 17;
                textPaint.setTextSize(size * dp);
                while (textPaint.measureText(w) > colW - 8 * dp && size > 11) {
                    size -= 1;
                    textPaint.setTextSize(size * dp);
                }
                label(c, w, cx, cy, size, textColor, false);
            }
            drawChevronDown(c, slot * 6 + slot / 2f, cy, s * 0.8f, iconColor);
        } else {
            for (int i = 1; i < TOOLBAR.length; i++) {
                float cx = slot * i + slot / 2f;
                int b = TOOLBAR[i];
                int col = (b == TB_EMOJI && emojiMode) ? accent : (b == TB_HIDE ? 0xFF9A9A9E : iconColor);
                switch (b) {
                    case TB_EMOJI: drawSmiley(c, cx, cy, s, col); break;
                    case TB_STICKER: drawSticker(c, cx, cy, s, col); break;
                    case TB_GIF: drawGif(c, cx, cy, s, col); break;
                    case TB_VOICE: drawMic(c, cx, cy, s, col); break;
                    case TB_SETTINGS: drawGear(c, cx, cy, s, col); break;
                    default: drawChevronDown(c, cx, cy, s * 0.8f, col); break;
                }
            }
        }
        fillPaint.setColor(dark ? 0xFF2C2C2E : 0xFFCDCFD2);
        c.drawRect(0, toolbarH - 1, getWidth(), toolbarH, fillPaint);
    }

    private int toolbarButtonAt(float x) {
        int i = (int) (x / toolbarSlot());
        if (i < 0 || i >= TOOLBAR.length) return -1;
        if (suggestions != null && !emojiMode && i >= 1 && i <= 5) {
            int col = (int) ((x - toolbarSlot()) / (toolbarSlot() * 5 / 3f));
            return TB_SUGGEST + Math.max(0, Math.min(2, col));
        }
        return TOOLBAR[i];
    }

    private void drawTCircle(Canvas c, float cx, float cy, float s, int color, boolean smiley) {
        float u = s / 24f;
        stroke(color, 1.3f * dp);
        // Two arcs chasing each other, arrow heads at their ends.
        RectF o = new RectF(cx - 10 * u, cy - 10 * u, cx + 10 * u, cy + 10 * u);
        c.drawArc(o, 200, 130, false, strokePaint);
        c.drawArc(o, 20, 130, false, strokePaint);
        Path p = new Path();
        p.moveTo(cx + 5.5f * u, cy - 10.5f * u); p.lineTo(cx + 8.2f * u, cy - 6.2f * u); p.lineTo(cx + 3.3f * u, cy - 5.6f * u);
        p.moveTo(cx - 5.5f * u, cy + 10.5f * u); p.lineTo(cx - 8.2f * u, cy + 6.2f * u); p.lineTo(cx - 3.3f * u, cy + 5.6f * u);
        c.drawPath(p, strokePaint);
        if (smiley) {
            fillPaint.setColor(color);
            c.drawCircle(cx - 2.6f * u, cy - 2 * u, 1.1f * u, fillPaint);
            c.drawCircle(cx + 2.6f * u, cy - 2 * u, 1.1f * u, fillPaint);
            c.drawArc(new RectF(cx - 3.6f * u, cy - 1.5f * u, cx + 3.6f * u, cy + 3.8f * u), 20, 140, false, strokePaint);
        } else {
            c.drawLine(cx - 3.6f * u, cy - 4 * u, cx + 3.6f * u, cy - 4 * u, strokePaint);
            c.drawLine(cx, cy - 4 * u, cx, cy + 5 * u, strokePaint);
        }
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
        // Gaps measured from a Samsung Experience 9 screen recording: about 8 dp
        // between keys and 10 dp between rows.
        float padX = 4f * dp, padY = 4.9f * dp;
        RectF r = new RectF(k.x + padX, k.y + padY, k.x + k.w - padX, k.y + k.h - padY);
        float radius = 4.5f * dp;
        if (emojiMode && drawEmojiPanelKey(c, k, r, isPressed)) return;

        fillPaint.setColor(shadowColor);
        c.drawRoundRect(new RectF(r.left, r.top + 0.8f * dp, r.right, r.bottom + 0.8f * dp), radius, radius, fillPaint);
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
            case Layouts.SETTINGS:
                drawGear(c, cx, cy, 22 * dp, iconColor);
                return;
            case Layouts.EMOJI:
                drawSmiley(c, cx, cy, 21 * dp, iconColor);
                return;
            case Layouts.ENTER:
                if (enterKind == ENTER_SEARCH) drawSearch(c, cx, cy, 20 * dp, fg);
                else if (enterKind == ENTER_TEXT) label(c, enterText, cx, cy, 14, fg, true);
                else drawReturn(c, cx, cy, 24 * dp, iconColor);
                return;
            default:
                break;
        }
        if (k.isSpace()) {
            if (k.w > 3 * 30 * dp) label(c, spaceLabel, cx, cy, 14, 0xFF4A4A4A, false);
            return;
        }
        if (k.code < 0) {
            label(c, k.label, cx, cy, 17, fg, false);
            return;
        }
        String text = k.label;
        if (k.isLetter() && shift > 0) text = text.toUpperCase();
        float size = k.label.length() > 1 ? 17 : 20.5f;
        // Comma and full stop sit low on the key, as on the Samsung keyboard.
        if (k.hint == null && (",".equals(text) || ".".equals(text))) cy += 4 * dp;
        // Letters drop a little to make room for the symbol above them.
        label(c, text, cx, k.hint != null && k.showHint ? cy + 2.5f * dp : cy, size, fg, false);
        if (k.hint != null && k.showHint) {
            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setTextSize(9 * dp);
            textPaint.setColor(hintColor);
            c.drawText(k.hint, cx + 4 * dp, r.top + 10.5f * dp, textPaint);
        }
    }

    // ------------------------------------------------------------ emoji panel

    private float gridBottom() {
        if (rows == null || rows.isEmpty()) return getHeight();
        return rows.get(rows.size() - 1).get(0).y - 12 * dp;
    }

    private void drawEmojiGrid(Canvas c) {
        int save = c.save();
        c.clipRect(0, toolbarH, getWidth(), gridBottom());
        if (pageSnap != null) c.drawBitmap(pageSnap, snapX, toolbarH, null);
        c.translate(pageDx, 0);
        for (int r = 0; r < rows.size() - 1; r++) {
            for (Layouts.Key k : rows.get(r)) if (k.code != Layouts.SPACER) drawKey(c, k);
        }
        c.restoreToCount(save);
    }

    /** The emoji grid as it is now, for sliding it out. */
    private Bitmap snapshotGrid() {
        int w = getWidth(), hh = Math.round(gridBottom() - toolbarH);
        if (w <= 0 || hh <= 0) return null;
        Bitmap b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(dark ? bg : 0xFFFFFFFF);
        c.translate(0, -toolbarH);
        for (int r = 0; r < rows.size() - 1; r++) {
            for (Layouts.Key k : rows.get(r)) if (k.code != Layouts.SPACER) drawKey(c, k);
        }
        return b;
    }

    private void finishPageDrag(float dx) {
        final int dir = Math.abs(dx) > 48 * dp ? (dx < 0 ? 1 : -1) : 0;
        final float from = pageDx;
        if (dir != 0) {
            Bitmap snap = snapshotGrid();
            if (listener.onEmojiSwipe(dir)) {
                // New page is in place; slide old (snapshot) out and new in from where the finger left it.
                pageSnap = snap;
                final float w = getWidth();
                animatePage(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                        float t = (float) a.getAnimatedValue();
                        snapX = from + (-dir * w - from) * t;
                        pageDx = snapX + dir * w;
                        invalidate();
                    }
                });
                return;
            }
        }
        // Not far enough, or no page that way: spring back.
        animatePage(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                pageDx = from * (1f - (float) a.getAnimatedValue());
                invalidate();
            }
        });
    }

    private void animatePage(android.animation.ValueAnimator.AnimatorUpdateListener l) {
        if (pageAnim != null) pageAnim.cancel();
        pageAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        pageAnim.setDuration(240);
        pageAnim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        pageAnim.addUpdateListener(l);
        pageAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                pageSnap = null;
                pageDx = 0;
                pageAnim = null;
                invalidate();
            }
        });
        pageAnim.start();
    }

    private int emojiPage, emojiPageCount = 1;

    void setEmojiPaging(int page, int count) {
        emojiPage = page;
        emojiPageCount = count;
        invalidate();
    }

    /** Emoji sit straight on the panel; the bottom bar holds line icons for the categories. */
    private boolean drawEmojiPanelKey(Canvas c, Layouts.Key k, RectF r, boolean isPressed) {
        float cx = r.centerX(), cy = r.centerY();
        if (k.code == Layouts.CHAR) {
            if (isPressed) {
                fillPaint.setColor(0x14000000);
                c.drawRoundRect(r, 6 * dp, 6 * dp, fillPaint);
            }
            label(c, k.label, cx, cy, 23, textColor, false);
            return true;
        }
        int col = k.selected ? EMOJI_ACCENT : 0xFF6B6B6B;
        float s = 17 * dp;
        if (k.code == Layouts.ABC) {
            drawKeyboardIcon(c, cx, cy, s, 0xFF6B6B6B);
        } else if (k.code == Layouts.DEL) {
            drawBackspace(c, cx, cy, 17 * dp, 0xFF6B6B6B);
        } else if (k.code <= Layouts.EMOJI_CAT && k.code > Layouts.EMOJI_CAT - 9) {
            drawCategory(c, Layouts.EMOJI_CAT - k.code, cx, cy, s, col);
            if (k.selected) {
                fillPaint.setColor(EMOJI_ACCENT);
                c.drawRect(cx - 8 * dp, k.y + k.h - 2.5f * dp, cx + 8 * dp, k.y + k.h - 0.5f * dp, fillPaint);
            }
        } else {
            return false;
        }
        if (isPressed) {
            fillPaint.setColor(0x14000000);
            c.drawCircle(cx, cy, 17 * dp, fillPaint);
        }
        return true;
    }

    private static final int EMOJI_ACCENT = 0xFF1FA6DE;

    private void drawEmojiDots(Canvas c) {
        if (rows == null || rows.size() < 2 || emojiPageCount <= 1) return;
        Layouts.Key barKey = rows.get(rows.size() - 1).get(0);
        float y = barKey.y - 7 * dp;
        float gap = 13 * dp;
        float x0 = getWidth() / 2f - gap * (emojiPageCount - 1) / 2f;
        for (int i = 0; i < emojiPageCount; i++) {
            fillPaint.setColor(i == emojiPage ? EMOJI_ACCENT : 0xFFCFCFCF);
            c.drawCircle(x0 + i * gap, y, 2.4f * dp, fillPaint);
        }
        // Thin line above the category bar.
        fillPaint.setColor(0xFFD6D6D6);
        c.drawRect(0, barKey.y, getWidth(), barKey.y + 1, fillPaint);
    }

    private void drawKeyboardIcon(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 24f;
        stroke(color, 1.3f * dp);
        c.drawRoundRect(new RectF(cx - 11 * u, cy - 7 * u, cx + 11 * u, cy + 7 * u), 2 * u, 2 * u, strokePaint);
        fillPaint.setColor(color);
        for (int row = 0; row < 2; row++) {
            for (int i = 0; i < 6; i++) {
                c.drawRect(cx - 8 * u + i * 3.2f * u, cy - 4 * u + row * 3.2f * u,
                        cx - 6.4f * u + i * 3.2f * u, cy - 2.4f * u + row * 3.2f * u, fillPaint);
            }
        }
        c.drawRect(cx - 5 * u, cy + 3 * u, cx + 5 * u, cy + 4.4f * u, fillPaint);
    }

    /** Line icons for: recent, smileys, nature, food, activity, travel, objects, symbols, flags. */
    private void drawCategory(Canvas c, int cat, float cx, float cy, float s, int color) {
        float u = s / 24f;
        stroke(color, 1.3f * dp);
        fillPaint.setColor(color);
        Path p = new Path();
        switch (cat) {
            case 0: // clock
                c.drawCircle(cx, cy, 9 * u, strokePaint);
                p.moveTo(cx, cy - 5 * u); p.lineTo(cx, cy); p.lineTo(cx + 3.5f * u, cy + 2.5f * u);
                c.drawPath(p, strokePaint);
                break;
            case 1: // smiley
                drawSmiley(c, cx, cy, s, color);
                break;
            case 2: // flower: four petals
                for (int i = 0; i < 4; i++) {
                    c.save();
                    c.rotate(i * 90, cx, cy);
                    c.drawOval(new RectF(cx - 3.6f * u, cy - 9.5f * u, cx + 3.6f * u, cy - 1.2f * u), strokePaint);
                    c.restore();
                }
                break;
            case 3: // cup and burger
                c.drawRoundRect(new RectF(cx - 9 * u, cy - 1 * u, cx - 1 * u, cy + 8 * u), 1.5f * u, 1.5f * u, strokePaint);
                c.drawLine(cx - 6 * u, cy - 1 * u, cx - 4 * u, cy - 8 * u, strokePaint);
                c.drawArc(new RectF(cx + 1 * u, cy - 4 * u, cx + 10 * u, cy + 4 * u), 180, 180, false, strokePaint);
                c.drawLine(cx + 1 * u, cy + 2 * u, cx + 10 * u, cy + 2 * u, strokePaint);
                c.drawRoundRect(new RectF(cx + 1 * u, cy + 4 * u, cx + 10 * u, cy + 7.5f * u), 1.5f * u, 1.5f * u, strokePaint);
                break;
            case 4: // activity: ball and racket
                c.drawCircle(cx - 3 * u, cy + 3 * u, 5.5f * u, strokePaint);
                c.drawOval(new RectF(cx + 1 * u, cy - 9 * u, cx + 9 * u, cy - 1 * u), strokePaint);
                c.drawLine(cx + 2.5f * u, cy - 2.5f * u, cx - 0.5f * u, cy + 0.5f * u, strokePaint);
                break;
            case 5: // travel: house
                p.moveTo(cx - 9 * u, cy - 0.5f * u); p.lineTo(cx, cy - 8.5f * u); p.lineTo(cx + 9 * u, cy - 0.5f * u);
                p.moveTo(cx - 6.5f * u, cy - 2.5f * u); p.lineTo(cx - 6.5f * u, cy + 8 * u); p.lineTo(cx + 6.5f * u, cy + 8 * u);
                p.lineTo(cx + 6.5f * u, cy - 2.5f * u);
                p.moveTo(cx - 2.5f * u, cy + 8 * u); p.lineTo(cx - 2.5f * u, cy + 2.5f * u); p.lineTo(cx + 2.5f * u, cy + 2.5f * u);
                p.lineTo(cx + 2.5f * u, cy + 8 * u);
                c.drawPath(p, strokePaint);
                break;
            case 6: // objects: a book / door
                c.drawRoundRect(new RectF(cx - 7 * u, cy - 9 * u, cx + 7 * u, cy + 9 * u), 1.5f * u, 1.5f * u, strokePaint);
                c.drawRect(cx - 4 * u, cy - 6 * u, cx + 4 * u, cy - 1 * u, strokePaint);
                break;
            case 7: // symbols: recycling triangle
                p.moveTo(cx, cy - 8.5f * u); p.lineTo(cx + 8.5f * u, cy + 6.5f * u); p.lineTo(cx - 8.5f * u, cy + 6.5f * u); p.close();
                c.drawPath(p, strokePaint);
                c.drawLine(cx - 2 * u, cy - 1 * u, cx + 2 * u, cy - 1 * u, strokePaint);
                break;
            default: // flag
                p.moveTo(cx - 7 * u, cy + 9 * u); p.lineTo(cx - 7 * u, cy - 8 * u); p.lineTo(cx + 8 * u, cy - 8 * u);
                p.lineTo(cx + 3 * u, cy - 3 * u); p.lineTo(cx + 8 * u, cy + 2 * u); p.lineTo(cx - 7 * u, cy + 2 * u);
                c.drawPath(p, strokePaint);
                break;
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
            stroke(color, 1.25f * dp);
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
        stroke(color, 1.25f * dp);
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
        stroke(color, 1.25f * dp);
        c.drawCircle(cx, cy, 9 * u, strokePaint);
        fillPaint.setColor(color);
        c.drawCircle(cx - 3.2f * u, cy - 2.5f * u, 1.3f * u, fillPaint);
        c.drawCircle(cx + 3.2f * u, cy - 2.5f * u, 1.3f * u, fillPaint);
        c.drawArc(new RectF(cx - 4.5f * u, cy - 2 * u, cx + 4.5f * u, cy + 5 * u), 20, 140, false, strokePaint);
    }

    private void drawGear(Canvas c, float cx, float cy, float s, int color) {
        float u = s / 24f;
        stroke(color, 1.15f * dp);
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
                if (action == MotionEvent.ACTION_DOWN) {
                    swipeX = x;
                    swipeY = y;
                    pageDragging = false;
                    if (pageAnim != null) pageAnim.end();
                }
                // Fast typing: a second finger commits the first key straight away.
                if (pressed != null) release(true);
                Layouts.Key k = keyAt(x, y);
                if (k != null) press(k, ev.getPointerId(idx));
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (emojiMode && !pageDragging && swipeY < gridBottom()
                        && Math.abs(ev.getX() - swipeX) > 12 * dp
                        && Math.abs(ev.getX() - swipeX) > Math.abs(ev.getY() - swipeY)) {
                    cancelPress(); // a sideways drag over the emoji turns the page
                    pageDragging = true;
                }
                if (pageDragging) {
                    pageDx = ev.getX() - swipeX;
                    invalidate();
                    return true;
                }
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
                if (pageDragging && action == MotionEvent.ACTION_UP) {
                    pageDragging = false;
                    finishPageDrag(ev.getX(idx) - swipeX);
                    return true;
                }
                if (pressed != null && ev.getPointerId(idx) == pressedPointer) release(true);
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                if (pageDragging) {
                    pageDragging = false;
                    finishPageDrag(0);
                }
                toolbarDown = -1;
                release(false);
                return true;
            default:
                return true;
        }
    }
}
