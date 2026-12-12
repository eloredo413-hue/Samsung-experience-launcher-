package com.sehome.panel;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The pull-down panel, laid out like the Samsung Experience 9 quick panel:
 * one white sheet with the header, six bare toggle icons (a 4-column grid with
 * pages when expanded), the brightness bar, notification rows separated by
 * dividers and a NOTIFICATION SETTINGS / CLEAR bar. Colours were measured
 * from Samsung Experience 9 screen recordings.
 */
final class PanelView extends FrameLayout {
    private static final int ON = 0xFF1AAAF2;       // active toggle icon
    private static final int OFF = 0xFFB3B3B3;      // inactive toggle icon
    private static final int SHEET = 0xFFFAFAFA;
    private static final int DIVIDER = 0xFFE4E4E4;
    private static final int TEXT = 0xFF141414;
    private static final int TEXT2 = 0xFF3E3E3E;
    private static final int TEXT3 = 0xFF777777;
    private static final int ICON = 0xFF585858;
    private static final int BAR = 0xFFF1F1F1;
    private static final int PER_PAGE = 12;

    private final PanelService svc;
    private final Toggles toggles;
    private final boolean dark;
    private final int sheetColor, textColor, text2, text3, dividerColor, iconColor, barColor;
    private final int slop;

    private final View dim;
    private final LinearLayout sheet;
    private final TextView time, sep, date;
    private final ImageView moreBtn;
    private final LinearLayout collapsedRow;
    private final PagedGrid grid;
    private final LinearLayout dots;
    private final View brightness;
    private final LinearLayout autoRow;
    private final ScrollView scroll;
    private final LinearLayout notifList;
    private final LinearLayout bottomBar;
    private View barDivider;
    private final List<Tile> tiles = new ArrayList<>();
    private boolean expanded;
    /** 0 = collapsed (one row of icons), 1 = expanded (grid + brightness). */
    private float progress;
    private ValueAnimator progressAnim;
    private QsBox qs;
    private LinearLayout expandedCol;
    private int page;

    private static final class Tile {
        int t;
        Glyph g;
        TextView label;
    }

    PanelView(PanelService svc, Toggles toggles, boolean dark) {
        super(svc);
        this.svc = svc;
        this.toggles = toggles;
        this.dark = dark;
        sheetColor = dark ? 0xFF1B1B1B : SHEET;
        textColor = dark ? 0xFFF0F0F0 : TEXT;
        text2 = dark ? 0xFFCFCFCF : TEXT2;
        text3 = dark ? 0xFF9A9A9A : TEXT3;
        dividerColor = dark ? 0xFF333333 : DIVIDER;
        iconColor = dark ? 0xFFBDBDBD : ICON;
        barColor = dark ? 0xFF232323 : BAR;
        slop = ViewConfiguration.get(svc).getScaledTouchSlop();
        setFocusableInTouchMode(true);

        dim = new View(svc);
        dim.setBackgroundColor(0x8C000000);
        dim.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { PanelView.this.svc.closePanel(); }
        });
        addView(dim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        sheet = new LinearLayout(svc);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundColor(sheetColor);
        sheet.setElevation(dp(6));
        sheet.setClickable(true);
        sheet.setPadding(0, 0, 0, 0);
        LayoutParams slp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = svc.navBarHeight();
        addView(sheet, slp);

        // ---- header: "12:28 am | Fri, 17 November"  [gear] [more]
        LinearLayout header = new LinearLayout(svc);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(24), dp(2), dp(8), 0);
        time = text(15, textColor, false);
        sep = text(15, dividerColor == DIVIDER ? 0xFFC4C4C4 : 0xFF555555, false);
        sep.setText("  |  ");
        date = text(15, text2, false);
        header.addView(time);
        header.addView(sep);
        header.addView(date);
        header.addView(new View(svc), new LinearLayout.LayoutParams(0, 1, 1));
        ImageView gear = iconButton(Glyph.GEAR);
        gear.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { PanelView.this.svc.launch(new Intent(Settings.ACTION_SETTINGS)); }
        });
        header.addView(gear, new LinearLayout.LayoutParams(dp(44), dp(44)));
        moreBtn = iconButton(Glyph.MORE);
        moreBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                PanelView.this.svc.launch(new Intent(PanelView.this.svc, MainActivity.class));
            }
        });
        header.addView(moreBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        sheet.addView(header);

        // ---- collapsed: six bare icons
        collapsedRow = new LinearLayout(svc);
        collapsedRow.setOrientation(LinearLayout.HORIZONTAL);
        collapsedRow.setPadding(dp(14), 0, dp(14), 0);
        for (int t : Toggles.FIRST_ROW) {
            collapsedRow.addView(tile(t, false), new LinearLayout.LayoutParams(0, dp(40), 1));
        }
        qs = new QsBox();
        qs.addView(collapsedRow);
        expandedCol = new LinearLayout(svc);
        expandedCol.setOrientation(LinearLayout.VERTICAL);
        qs.addView(expandedCol);
        sheet.addView(qs, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // ---- expanded: 4 x 3 grid with pages
        grid = new PagedGrid();
        buildPages();
        expandedCol.addView(grid);
        dots = new LinearLayout(svc);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        expandedCol.addView(dots, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(24)));

        brightness = brightnessRow();
        expandedCol.addView(brightness);
        autoRow = autoBrightnessRow();
        expandedCol.addView(autoRow);

        sheet.addView(handle());

        // ---- notifications
        scroll = new ScrollView(svc);
        scroll.setVerticalScrollBarEnabled(false);
        notifList = new LinearLayout(svc);
        notifList.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(notifList, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        View barDivider = new View(svc);
        barDivider.setBackgroundColor(dividerColor);
        sheet.addView(barDivider, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));
        bottomBar = new LinearLayout(svc);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        bottomBar.setBackgroundColor(sheetColor);
        bottomBar.setPadding(dp(8), 0, dp(8), 0);
        TextView ns = barButton("NOTIFICATION SETTINGS");
        ns.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                PanelView.this.svc.launch(new Intent("android.settings.NOTIFICATION_SETTINGS"));
            }
        });
        bottomBar.addView(ns);
        TextView clear = barButton("CLEAR");
        clear.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { clearAll(); }
        });
        bottomBar.addView(clear);
        sheet.addView(bottomBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42)));
        this.barDivider = barDivider;

        initReveal();
        settle(false);
        updateClock();
        refreshNotifications();
    }

    // ---------------------------------------------------------------- building blocks

    private int dp(float v) {
        return svc.dp(v);
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(svc);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    private ImageView iconButton(int glyph) {
        ImageView v = new ImageView(svc);
        v.setImageDrawable(new Glyph(glyph, iconColor));
        v.setPadding(dp(11), dp(11), dp(11), dp(11));
        return v;
    }

    private TextView barButton(String s) {
        TextView t = text(12.5f, textColor, true);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        return t;
    }

    /** The short double line ("═") under the toggles; tap to expand/collapse. */
    private View handle() {
        View h = new View(svc) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override protected void onDraw(Canvas c) {
                p.setColor(dark ? 0xFF8A8A8A : 0xFF707070);
                p.setStrokeWidth(dp(1.3f));
                float cx = getWidth() / 2f, cy = getHeight() / 2f, w = dp(8);
                c.drawLine(cx - w, cy - dp(1.8f), cx + w, cy - dp(1.8f), p);
                c.drawLine(cx - w, cy + dp(1.8f), cx + w, cy + dp(1.8f), p);
            }
        };
        h.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { setExpanded(!expanded); }
        });
        h.setLayoutParams(new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(18)));
        return h;
    }

    private View tile(final int t, boolean big) {
        LinearLayout v = new LinearLayout(svc);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL | (big ? Gravity.TOP : Gravity.CENTER_VERTICAL));
        Tile tile = new Tile();
        tile.t = t;
        tile.g = new Glyph(toggles.glyph(t), OFF);
        ImageView icon = new ImageView(svc);
        icon.setImageDrawable(tile.g);
        v.addView(icon, new LinearLayout.LayoutParams(dp(big ? 27 : 25), dp(big ? 27 : 25)));
        if (big) {
            v.setPadding(dp(4), dp(6), dp(4), 0);
            View line = new View(svc);
            line.setBackgroundColor(dividerColor);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1));
            lp.topMargin = dp(14);
            v.addView(line, lp);
            tile.label = text(13, textColor, false);
            tile.label.setGravity(Gravity.CENTER);
            tile.label.setMaxLines(2);
            tile.label.setLineSpacing(dp(1), 1f);
            tile.label.setPadding(0, dp(10), 0, 0);
            v.addView(tile.label, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }
        v.setContentDescription(Toggles.label(t));
        v.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                Intent i = toggles.toggle(t);
                if (i != null) {
                    svc.launch(i);
                    return;
                }
                refreshTiles();
                postDelayed(new Runnable() {
                    @Override public void run() { refreshTiles(); }
                }, 800);
            }
        });
        v.setOnLongClickListener(new OnLongClickListener() {
            @Override public boolean onLongClick(View view) {
                svc.launch(toggles.settingsIntent(t));
                return true;
            }
        });
        tiles.add(tile);
        return v;
    }

    /**
     * The 4-column toggle grid. Pages sit side by side and follow the finger
     * when swiped sideways, then glide to the nearest page (or the next one on a flick).
     */
    private final class PagedGrid extends ViewGroup {
        private float x0, y0, scrollStart;
        private VelocityTracker vt;
        private ValueAnimator snap;

        PagedGrid() {
            super(svc);
        }

        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            int ws = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
            int hs = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            int height = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                c.measure(ws, hs);
                height = Math.max(height, c.getMeasuredHeight());
            }
            setMeasuredDimension(width, height);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int w = r - l;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                c.layout(i * w, 0, (i + 1) * w, c.getMeasuredHeight());
            }
            if (snap == null && vt == null) scrollTo(page * w, 0);
        }

        private void track(MotionEvent ev) {
            if (vt == null) vt = VelocityTracker.obtain();
            vt.addMovement(ev);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = ev.getX();
                    y0 = ev.getY();
                    if (vt != null) vt.recycle();
                    vt = null;
                    track(ev);
                    if (snap != null) {
                        // Catch the pages while they are still gliding.
                        snap.cancel();
                        snap = null;
                        scrollStart = getScrollX();
                        return true;
                    }
                    scrollStart = getScrollX();
                    return false;
                case MotionEvent.ACTION_MOVE:
                    track(ev);
                    float dx = ev.getX() - x0;
                    if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(ev.getY() - y0)) {
                        x0 = ev.getX();
                        scrollStart = getScrollX();
                        getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            track(ev);
            int w = Math.max(1, getWidth());
            int max = (pageCount() - 1) * w;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    float x = scrollStart - (ev.getX() - x0);
                    // Rubber-band past the first and last page.
                    if (x < 0) x = x / 3f;
                    else if (x > max) x = max + (x - max) / 3f;
                    scrollTo(Math.round(x), 0);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float vx = 0;
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000);
                        vx = vt.getXVelocity();
                        vt.recycle();
                        vt = null;
                    }
                    int target = Math.round(getScrollX() / (float) w);
                    if (Math.abs(vx) > dp(350)) {
                        int from = (int) Math.floor(getScrollX() / (float) w);
                        target = vx < 0 ? from + 1 : from;
                    }
                    snapTo(Math.max(0, Math.min(pageCount() - 1, target)));
                    return true;
                }
                default:
                    return true;
            }
        }

        void snapTo(final int p) {
            if (snap != null) snap.cancel();
            int w = Math.max(1, getWidth());
            final int to = p * w;
            if (p != page) setPage(p);
            final ValueAnimator a = ValueAnimator.ofInt(getScrollX(), to);
            a.setDuration(Math.max(140, Math.min(320, Math.abs(to - getScrollX()) / 3)));
            a.setInterpolator(new DecelerateInterpolator(1.8f));
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator v) { scrollTo((Integer) v.getAnimatedValue(), 0); }
            });
            a.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator x) { if (snap == a) snap = null; }
            });
            snap = a;
            a.start();
        }
    }

    private int pageCount() {
        return (Toggles.GRID.length + PER_PAGE - 1) / PER_PAGE;
    }

    /** Builds every page of the grid once; the pages sit side by side in {@link PagedGrid}. */
    private void buildPages() {
        for (int pg = 0; pg < pageCount(); pg++) {
            LinearLayout pageView = new LinearLayout(svc);
            pageView.setOrientation(LinearLayout.VERTICAL);
            pageView.setPadding(dp(14), 0, dp(14), 0);
            int start = pg * PER_PAGE;
            for (int row = 0; row < 3; row++) {
                LinearLayout line = new LinearLayout(svc);
                line.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < 4; c++) {
                    int i = start + row * 4 + c;
                    View v = i < Toggles.GRID.length ? tile(Toggles.GRID[i], true) : new View(svc);
                    line.addView(v, new LinearLayout.LayoutParams(0, dp(116), 1));
                }
                pageView.addView(line);
            }
            grid.addView(pageView);
        }
    }

    private void showPage(int p) {
        setPage(p);
        if (grid.getWidth() > 0) grid.scrollTo(p * grid.getWidth(), 0);
        refreshTiles();
    }

    /** Updates the page dots. */
    private void setPage(int p) {
        page = p;
        dots.removeAllViews();
        for (int i = 0; i < pageCount(); i++) {
            final boolean current = i == p;
            View d = new View(svc) {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

                @Override protected void onDraw(Canvas c) {
                    paint.setColor(current ? 0xFF828282 : 0xFFB8B8B8);
                    paint.setStyle(current ? Paint.Style.STROKE : Paint.Style.FILL);
                    paint.setStrokeWidth(dp(1.2f));
                    c.drawCircle(getWidth() / 2f, getHeight() / 2f, dp(current ? 3.6f : 3.2f), paint);
                }
            };
            dots.addView(d, new LinearLayout.LayoutParams(dp(22), dp(24)));
        }
        refreshTiles();
    }

    private View brightnessRow() {
        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(30), dp(4), dp(20), dp(4));
        ImageView sun = new ImageView(svc);
        sun.setImageDrawable(new Glyph(Glyph.SUN, dark ? 0xFFDDDDDD : 0xFF202020));
        row.addView(sun, new LinearLayout.LayoutParams(dp(20), dp(20)));

        final SeekBar bar = new SeekBar(svc);
        bar.setMax(255);
        bar.setProgressDrawable(new SliderTrack());
        bar.setThumb(new SliderThumb());
        bar.setSplitTrack(false);
        bar.setPadding(dp(16), 0, dp(16), 0);
        try {
            bar.setProgress(Settings.System.getInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128));
        } catch (Exception ignored) {
        }
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
                if (!fromUser || !Settings.System.canWrite(svc)) return;
                try {
                    Settings.System.putInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                    Settings.System.putInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS,
                            Math.max(1, value));
                } catch (Exception ignored) {
                }
            }

            @Override public void onStartTrackingTouch(SeekBar s) {
                if (!Settings.System.canWrite(svc)) svc.launch(toggles.writeSettingsIntent());
            }

            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        row.addView(bar, new LinearLayout.LayoutParams(0, dp(36), 1));

        ImageView chevron = new ImageView(svc);
        final Glyph g = new Glyph(Glyph.EXPAND, dark ? 0xFFDDDDDD : 0xFF202020);
        chevron.setImageDrawable(g);
        chevron.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                boolean show = autoRow.getVisibility() != VISIBLE;
                autoRow.setVisibility(show ? VISIBLE : GONE);
                g.setType(show ? Glyph.COLLAPSE : Glyph.EXPAND);
            }
        });
        row.addView(chevron, new LinearLayout.LayoutParams(dp(24), dp(24)));
        return row;
    }

    /** Track: blue up to the thumb, grey after, and a pink "outdoor" tail at the end. */
    private final class SliderTrack extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            float cy = b.exactCenterY(), h = dp(2);
            float frac = getLevel() / 10000f;
            float x = b.left + b.width() * frac;
            float tail = b.right - b.width() * 0.07f;
            p.setStrokeWidth(h);
            p.setColor(dark ? 0xFF5A5A5A : 0xFFC2C8C8);
            c.drawLine(Math.max(x, b.left), cy, tail, cy, p);
            p.setColor(0xFFEBC0B6);
            c.drawLine(Math.max(x, tail), cy, b.right, cy, p);
            p.setColor(0xFF2FA9EC);
            c.drawLine(b.left, cy, x, cy, p);
        }

        @Override protected boolean onLevelChange(int level) { invalidateSelf(); return true; }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private final class SliderThumb extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            p.setColor(0x33000000);
            c.drawCircle(b.exactCenterX(), b.exactCenterY() + dp(0.8f), dp(8), p);
            p.setColor(0xFF1EAEF4);
            c.drawCircle(b.exactCenterX(), b.exactCenterY(), dp(8), p);
        }

        @Override public int getIntrinsicWidth() { return dp(18); }
        @Override public int getIntrinsicHeight() { return dp(18); }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private LinearLayout autoBrightnessRow() {
        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(30), dp(6), dp(24), dp(10));
        TextView label = text(15, textColor, false);
        label.setText("Auto");
        row.addView(label, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        final TextView state = text(14, ON, true);
        row.addView(state);
        updateAuto(state);
        row.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (!Settings.System.canWrite(svc)) {
                    svc.launch(toggles.writeSettingsIntent());
                    return;
                }
                try {
                    Settings.System.putInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                            isAutoBrightness() ? Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                                    : Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
                } catch (Exception ignored) {
                }
                updateAuto(state);
            }
        });
        row.setVisibility(GONE);
        return row;
    }

    private boolean isAutoBrightness() {
        return Settings.System.getInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    }

    private void updateAuto(TextView state) {
        boolean on = isAutoBrightness();
        state.setText(on ? "ON" : "OFF");
        state.setTextColor(on ? ON : text3);
    }

    // ---------------------------------------------------------------- state

    void updateClock() {
        Date now = new Date();
        String t = android.text.format.DateFormat.getTimeFormat(svc).format(now);
        time.setText(t.replace("AM", "am").replace("PM", "pm"));
        date.setText(android.text.format.DateFormat.format("EEE, d MMMM", now));
    }

    private void setExpanded(boolean e) {
        animateProgress(e);
    }

    /** Gets the grid ready before it starts sliding into view. */
    private void prepareExpand() {
        if (expanded || progressAnim != null) return;
        showPage(page);
        dots.setVisibility(pageCount() > 1 ? VISIBLE : GONE);
    }

    /**
     * Morphs between the two states: the single row fades out while the grid,
     * page dots and brightness bar fade and slide in, and the sheet grows with them.
     */
    private void applyProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        float rowAlpha = Math.max(0f, 1f - progress * 2.5f);
        collapsedRow.setAlpha(rowAlpha);
        collapsedRow.setVisibility(rowAlpha <= 0f ? INVISIBLE : VISIBLE);
        float colAlpha = Math.max(0f, (progress - 0.15f) / 0.85f);
        expandedCol.setAlpha(colAlpha);
        expandedCol.setVisibility(progress <= 0f ? INVISIBLE : VISIBLE);
        expandedCol.setTranslationY(-dp(28) * (1f - progress));
        moreBtn.setAlpha(progress);
        moreBtn.setVisibility(progress <= 0f ? GONE : VISIBLE);
        moreBtn.getLayoutParams().width = Math.round(dp(44) * progress);
        qs.requestLayout();
    }

    /** Ends at a resting state. */
    private void settle(boolean e) {
        expanded = e;
        if (e) {
            showPage(page);
            dots.setVisibility(pageCount() > 1 ? VISIBLE : GONE);
        } else {
            autoRow.setVisibility(GONE);
            refreshTiles();
        }
        applyProgress(e ? 1f : 0f);
    }

    private void animateProgress(final boolean e) {
        if (progressAnim != null) progressAnim.cancel();
        if (e) prepareExpand();
        float target = e ? 1f : 0f;
        if (progress == target) {
            settle(e);
            return;
        }
        final ValueAnimator a = ValueAnimator.ofFloat(progress, target);
        a.setDuration((long) (120 + 200 * Math.abs(target - progress)));
        a.setInterpolator(new DecelerateInterpolator(1.5f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) { applyProgress((Float) v.getAnimatedValue()); }
        });
        a.addListener(new AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(Animator x) { cancelled = true; }
            @Override public void onAnimationEnd(Animator x) {
                if (progressAnim == a) progressAnim = null;
                if (!cancelled) settle(e);
            }
        });
        progressAnim = a;
        a.start();
    }

    /** How far a finger travels to go from collapsed to expanded. */
    private float expandDistance() {
        return Math.max(dp(160), qs.expandedExtra());
    }

    /** Holds the single row and the expanded column on top of each other; its height follows {@link #progress}. */
    private final class QsBox extends ViewGroup {
        QsBox() {
            super(svc);
            setClipChildren(true);
        }

        int expandedExtra() {
            return getChildAt(1).getMeasuredHeight() - getChildAt(0).getMeasuredHeight();
        }

        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            int ws = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
            int hs = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            View row = getChildAt(0), col = getChildAt(1);
            row.measure(ws, hs);
            col.measure(ws, hs);
            int hc = row.getMeasuredHeight(), he = col.getMeasuredHeight();
            setMeasuredDimension(width, Math.round(hc + (he - hc) * progress));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            View row = getChildAt(0), col = getChildAt(1);
            row.layout(0, 0, r - l, row.getMeasuredHeight());
            col.layout(0, 0, r - l, col.getMeasuredHeight());
        }

        @Override protected void dispatchDraw(Canvas c) {
            c.save();
            c.clipRect(0, 0, getWidth(), getHeight());
            super.dispatchDraw(c);
            c.restore();
        }
    }

    void refreshTiles() {
        for (Tile tile : tiles) {
            boolean on = toggles.isOn(tile.t);
            tile.g.setType(toggles.glyph(tile.t));
            tile.g.setColor(on ? ON : OFF);
            if (tile.label != null) tile.label.setText(toggles.stateLabel(tile.t));
        }
    }

    @Override
    protected void onMeasure(int w, int h) {
        // Keep the sheet within the screen; the notification list scrolls inside it.
        int max = MeasureSpec.getSize(h) - svc.navBarHeight();
        scroll.getLayoutParams().height = LayoutParams.WRAP_CONTENT;
        sheet.measure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        if (sheet.getMeasuredHeight() > max) {
            int fixed = sheet.getMeasuredHeight() - scroll.getMeasuredHeight();
            scroll.getLayoutParams().height = Math.max(dp(80), max - fixed);
        }
        super.onMeasure(w, h);
    }

    void refreshNotifications() {
        notifList.removeAllViews();
        if (NotifService.instance == null) {
            LinearLayout c = row();
            TextView t = text(16, textColor, false);
            t.setText("Allow notification access");
            TextView s = text(14, text2, false);
            s.setText("Tap here, then turn on Experience Panel to see notifications.");
            s.setPadding(0, dp(4), 0, 0);
            c.addView(t);
            c.addView(s);
            c.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    svc.launch(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                }
            });
            notifList.addView(c);
            bottomBar.setVisibility(GONE);
            barDivider.setVisibility(GONE);
            return;
        }
        List<StatusBarNotification> list = NotifService.current();
        for (StatusBarNotification n : list) {
            View v = notificationRow(n);
            if (v != null) notifList.addView(v);
        }
        bottomBar.setVisibility(list.isEmpty() ? GONE : VISIBLE);
        barDivider.setVisibility(list.isEmpty() ? GONE : VISIBLE);
        if (list.isEmpty()) {
            TextView none = text(15, text3, false);
            none.setText("No notifications");
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, dp(20), 0, dp(22));
            notifList.addView(none);
        }
    }

    private LinearLayout row() {
        LinearLayout c = new LinearLayout(svc);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundColor(sheetColor);
        c.setPadding(dp(24), dp(9), dp(24), dp(9));
        return c;
    }

    private View notificationRow(final StatusBarNotification sbn) {
        final Notification n = sbn.getNotification();
        Bundle ex = n.extras;
        CharSequence title = ex != null ? ex.getCharSequence(Notification.EXTRA_TITLE) : null;
        CharSequence body = ex != null ? ex.getCharSequence(Notification.EXTRA_TEXT) : null;
        if (TextUtils.isEmpty(body) && ex != null) body = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(body)) {
            if (TextUtils.isEmpty(n.tickerText)) return null;
            body = n.tickerText;
        }
        int appColor = n.color != Notification.COLOR_DEFAULT ? (n.color | 0xFF000000) : 0xFF3F7D8E;
        if (dark) appColor = lighten(appColor);

        LinearLayout wrap = new LinearLayout(svc);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(sheetColor);
        View divider = new View(svc);
        divider.setBackgroundColor(dividerColor);
        wrap.addView(divider, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout c = row();
        LinearLayout top = new LinearLayout(svc);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Drawable small = load(n.getSmallIcon());
        if (small != null) {
            small.mutate().setTint(appColor);
            ImageView iv = new ImageView(svc);
            iv.setImageDrawable(small);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(14), dp(14));
            lp.rightMargin = dp(8);
            top.addView(iv, lp);
        }
        TextView app = text(12, appColor, false);
        app.setText(appLabel(sbn.getPackageName()));
        top.addView(app);
        TextView when = text(12, text3, false);
        when.setText("  " + when(sbn.getPostTime()));
        top.addView(when);
        ImageView chev = new ImageView(svc);
        chev.setImageDrawable(new Glyph(Glyph.EXPAND, appColor));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(14), dp(14));
        clp.leftMargin = dp(6);
        top.addView(chev, clp);
        c.addView(top);

        LinearLayout mid = new LinearLayout(svc);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setPadding(0, dp(5), 0, 0);
        LinearLayout texts = new LinearLayout(svc);
        texts.setOrientation(LinearLayout.VERTICAL);
        if (!TextUtils.isEmpty(title)) {
            TextView t = text(15, textColor, false);
            t.setText(title);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(t);
        }
        if (!TextUtils.isEmpty(body)) {
            TextView b = text(13.5f, text2, false);
            b.setText(body);
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setPadding(0, dp(3), 0, 0);
            texts.addView(b);
        }
        mid.addView(texts, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Drawable large = load(n.getLargeIcon());
        if (large != null) {
            ImageView iv = new ImageView(svc);
            iv.setImageDrawable(large);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(36));
            lp.leftMargin = dp(10);
            mid.addView(iv, lp);
        }
        c.addView(mid);

        if (n.actions != null && n.actions.length > 0) {
            LinearLayout acts = new LinearLayout(svc);
            acts.setOrientation(LinearLayout.HORIZONTAL);
            acts.setPadding(0, dp(4), 0, 0);
            int shown = 0;
            for (final Notification.Action a : n.actions) {
                if (shown == 3) break;
                if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) continue;
                if (TextUtils.isEmpty(a.title)) continue;
                TextView btn = text(14, appColor, true);
                btn.setText(a.title.toString().toUpperCase(Locale.getDefault()));
                btn.setPadding(0, dp(10), dp(26), dp(2));
                btn.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { svc.send(a.actionIntent); }
                });
                acts.addView(btn);
                shown++;
            }
            if (shown > 0) c.addView(acts);
        }
        wrap.addView(c);

        wrap.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                PendingIntent pi = n.contentIntent;
                if ((n.flags & Notification.FLAG_AUTO_CANCEL) != 0) NotifService.dismiss(sbn);
                if (pi != null) svc.send(pi);
            }
        });
        wrap.setTag(sbn);
        if (sbn.isClearable()) wrap.setOnTouchListener(new SwipeToDismiss(sbn));
        return wrap;
    }

    private String when(long t) {
        if (DateUtils.isToday(t)) {
            return android.text.format.DateFormat.getTimeFormat(svc).format(new Date(t))
                    .replace("AM", "am").replace("PM", "pm");
        }
        return new SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(new Date(t));
    }

    private static int lighten(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        return 0xFF000000 | ((r + 255) / 2 << 16) | ((g + 255) / 2 << 8) | (b + 255) / 2;
    }

    private Drawable load(Icon icon) {
        if (icon == null) return null;
        try {
            return icon.loadDrawable(svc);
        } catch (Exception e) {
            return null;
        }
    }

    private CharSequence appLabel(String pkg) {
        PackageManager pm = svc.getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
        } catch (Exception e) {
            return pkg;
        }
    }

    /** Horizontal swipe removes a notification; a tap still opens it. */
    private final class SwipeToDismiss implements OnTouchListener {
        private final StatusBarNotification sbn;
        private float x0, y0;
        private boolean dragging;

        SwipeToDismiss(StatusBarNotification sbn) {
            this.sbn = sbn;
        }

        @Override
        public boolean onTouch(final View v, MotionEvent ev) {
            float dx = ev.getRawX() - x0, dy = ev.getRawY() - y0;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = ev.getRawX();
                    y0 = ev.getRawY();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                        dragging = true;
                        ViewGroup parent = (ViewGroup) v.getParent();
                        if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                    }
                    if (dragging) {
                        v.setTranslationX(dx);
                        v.setAlpha(1f - Math.min(1f, Math.abs(dx) / Math.max(1, v.getWidth())));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging) {
                        if (Math.abs(dx) > v.getWidth() / 3f) {
                            v.animate().translationX(Math.signum(dx) * v.getWidth()).alpha(0).setDuration(150)
                                    .withEndAction(new Runnable() {
                                        @Override public void run() { NotifService.dismiss(sbn); }
                                    });
                        } else {
                            v.animate().translationX(0).alpha(1).setDuration(150);
                        }
                    } else if (Math.abs(dx) < slop && Math.abs(dy) < slop) {
                        v.performClick();
                    }
                    return true;
                default:
                    v.animate().translationX(0).alpha(1).setDuration(150);
                    return true;
            }
        }
    }

    // ---------------------------------------------------------------- open / close

    // The panel is revealed from the top, like the Samsung Experience quick panel:
    // the header stays put and the bottom edge moves, with the rest clipped away.
    // slide = 0 shows everything; slide = -height hides it all.
    private float slide;
    private ValueAnimator slideAnim;
    private final Rect clip = new Rect();
    private Runnable afterLayout;

    private void initReveal() {
        sheet.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRect(0, 0, v.getWidth(), Math.max(0, Math.round(v.getHeight() + slide)));
            }
        });
        sheet.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                applySlide();
                if (afterLayout != null && b - t > 0) {
                    Runnable a = afterLayout;
                    afterLayout = null;
                    a.run();
                }
            }
        });
    }

    private void setSlide(float t) {
        slide = Math.min(0f, t);
        applySlide();
    }

    private void applySlide() {
        int h = sheet.getHeight();
        if (slide >= 0f) {
            sheet.setClipBounds(null);
        } else {
            clip.set(0, 0, sheet.getWidth(), Math.max(0, Math.round(h + slide)));
            sheet.setClipBounds(clip);
        }
        sheet.invalidateOutline();
        float fh = Math.max(1, h);
        float d = h == 0 ? 0f : Math.max(0f, Math.min(1f, 1f + slide / fh));
        dim.setAlpha(d);
        svc.onPanelDim(d);
    }

    private void animateSlide(float to, long ms, android.animation.TimeInterpolator interp, final Runnable end) {
        if (slideAnim != null) slideAnim.cancel();
        final ValueAnimator a = ValueAnimator.ofFloat(slide, to);
        a.setDuration(ms);
        a.setInterpolator(interp);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) { setSlide((Float) v.getAnimatedValue()); }
        });
        a.addListener(new AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(Animator x) { cancelled = true; }
            @Override public void onAnimationEnd(Animator x) {
                if (slideAnim == a) slideAnim = null;
                if (!cancelled && end != null) end.run();
            }
        });
        slideAnim = a;
        a.start();
    }

    void animateIn() {
        requestFocus();
        setSlide(-100000);
        Runnable go = new Runnable() {
            @Override public void run() {
                setSlide(-sheet.getHeight());
                animateSlide(0, 260, new DecelerateInterpolator(1.6f), null);
            }
        };
        if (sheet.getHeight() > 0) go.run(); else afterLayout = go;
    }

    void animateOut(Runnable end) {
        afterLayout = null;
        animateSlide(-Math.max(sheet.getHeight(), 1), 200, new AccelerateInterpolator(), end);
    }

    /** "Clear": the notifications sweep off to the side one after another, then the panel closes. */
    private boolean clearing;

    private void clearAll() {
        if (clearing) return;
        clearing = true;
        List<View> rows = new ArrayList<>();
        for (int i = 0; i < notifList.getChildCount(); i++) {
            View v = notifList.getChildAt(i);
            Object tag = v.getTag();
            if (tag instanceof StatusBarNotification && ((StatusBarNotification) tag).isClearable()) rows.add(v);
        }
        // Only rows that are on screen are animated; start from the bottom one.
        int top = scroll.getScrollY(), bottom = top + scroll.getHeight();
        long delay = 0;
        for (int i = rows.size() - 1; i >= 0; i--) {
            View v = rows.get(i);
            if (v.getBottom() < top || v.getTop() > bottom) continue;
            v.animate().translationX(v.getWidth()).alpha(0f).setStartDelay(delay).setDuration(200)
                    .setInterpolator(new AccelerateInterpolator(1.2f));
            delay += 45;
        }
        postDelayed(new Runnable() {
            @Override public void run() {
                NotifService.dismissAll();
                clearing = false;
                boolean onlyOngoing = false;
                for (StatusBarNotification n : NotifService.current()) {
                    if (!n.isClearable()) onlyOngoing = true;
                }
                if (!onlyOngoing) svc.closePanel(); else refreshNotifications();
            }
        }, delay + 220);
    }

    // ---------------------------------------------------------------- dragging

    private static final int T_NONE = 0, T_IGNORE = 1, T_PROGRESS = 2, T_SLIDE = 3;
    private int touchMode;
    private float downX, downY, startProgress;
    private VelocityTracker velocity;
    private boolean openDrag;
    private final Rect tmp = new Rect();

    private boolean inside(View v, float x, float y) {
        if (v.getVisibility() != VISIBLE || v.getWidth() == 0) return false;
        tmp.set(0, 0, v.getWidth(), v.getHeight());
        offsetDescendantRectToMyCoords(v, tmp);
        return tmp.contains((int) x, (int) (y));
    }

    private float sheetBottom() {
        return sheet.getBottom() + slide;
    }

    /**
     * The whole sheet can be dragged, not just its top: pull down anywhere (on the
     * notification list once it is scrolled to the top) to expand, push up anywhere
     * (once the list is at its end) to collapse, then to close. The panel follows the finger.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (openDrag) return true;
        if (velocity == null) velocity = VelocityTracker.obtain();
        velocity.addMovement(ev);
        float x = ev.getX(), y = ev.getY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                touchMode = (y > sheetBottom() || inside(brightness, x, y)) ? T_IGNORE : T_NONE;
                if (touchMode == T_NONE && progressAnim != null) {
                    // Catch the panel mid-animation.
                    progressAnim.cancel();
                    progressAnim = null;
                    touchMode = T_PROGRESS;
                    startProgress = progress;
                    return true;
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                float dx = x - downX, dy = y - downY;
                if (touchMode == T_NONE && Math.abs(dx) > slop && Math.abs(dx) >= Math.abs(dy)) {
                    touchMode = T_IGNORE;  // sideways: page swipe or notification dismiss
                }
                if (touchMode == T_NONE && Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx) * 1.2f) {
                    boolean inList = inside(scroll, x, y);
                    if (dy > 0 && progress < 1f && (!inList || !scroll.canScrollVertically(-1))) {
                        touchMode = T_PROGRESS;
                    } else if (dy < 0 && (!inList || !scroll.canScrollVertically(1))) {
                        touchMode = progress > 0f ? T_PROGRESS : T_SLIDE;
                    }
                    if (touchMode != T_NONE) {
                        if (touchMode == T_PROGRESS) {
                            prepareExpand();
                            startProgress = progress;
                        }
                        downY = y;
                        cancel(ev);
                        return true;
                    }
                }
                if (touchMode == T_PROGRESS) {
                    applyProgress(startProgress + (y - downY) / expandDistance());
                    return true;
                }
                if (touchMode == T_SLIDE) {
                    setSlide(Math.min(0f, y - downY));
                    return true;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int mode = touchMode;
                touchMode = T_NONE;
                velocity.computeCurrentVelocity(1000);
                float vy = velocity.getYVelocity();
                velocity.recycle();
                velocity = null;
                if (mode == T_PROGRESS) {
                    boolean open = Math.abs(vy) > dp(400) ? vy > 0 : progress > 0.5f;
                    animateProgress(open);
                    return true;
                }
                if (mode == T_SLIDE) {
                    if (vy < -dp(400) || -slide > sheet.getHeight() / 3f) {
                        svc.closePanel();
                    } else {
                        animateSlide(0, 180, new DecelerateInterpolator(), null);
                    }
                    return true;
                }
                break;
            }
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void cancel(MotionEvent ev) {
        MotionEvent c = MotionEvent.obtain(ev);
        c.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(c);
        c.recycle();
    }

    // ---- opening straight from the status bar swipe: the sheet follows the finger

    void beginOpenDrag() {
        openDrag = true;
        requestFocus();
        setSlide(-100000);
    }

    private float lastOpenDy;

    /** {@code dy} is how far the finger has moved down since the swipe began. */
    void openDragTo(float dy) {
        if (!openDrag) return;
        lastOpenDy = dy;
        if (sheet.getHeight() == 0) {
            // Not laid out yet: show it as soon as it is, at the finger.
            afterLayout = new Runnable() {
                @Override public void run() { openDragTo(lastOpenDy); }
            };
            return;
        }
        float h = sheet.getHeight();
        // The bottom edge of the panel stays under the finger.
        float collapsedH = h - (qs.getHeight() - qs.getChildAt(0).getMeasuredHeight());
        if (dy <= collapsedH) {
            if (progress > 0) applyProgress(0);
            setSlide(dy - collapsedH);
        } else {
            setSlide(0);
            float p = (dy - collapsedH) / expandDistance();
            if (p > 0) prepareExpand();
            applyProgress(p);
        }
    }

    void openRelease(float vy) {
        if (!openDrag) return;
        openDrag = false;
        if (sheet.getHeight() == 0) {
            // Released before the first layout: finish opening once it can be drawn.
            afterLayout = new Runnable() {
                @Override public void run() {
                    setSlide(-sheet.getHeight());
                    animateSlide(0, 220, new DecelerateInterpolator(1.6f), null);
                }
            };
            return;
        }
        if (slide < 0) {
            if (vy < -dp(300)) {
                svc.closePanel();
                return;
            }
            animateSlide(0, 200, new DecelerateInterpolator(1.6f), null);
            if (vy > dp(1200)) animateProgress(true);
            return;
        }
        boolean open = Math.abs(vy) > dp(400) ? vy > 0 : progress > 0.4f;
        animateProgress(open);
    }

    void expandNow() {
        prepareExpand();
        settle(true);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                if (expanded) setExpanded(false); else svc.closePanel();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}
