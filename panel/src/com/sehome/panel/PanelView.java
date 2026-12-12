package com.sehome.panel;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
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

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** The pull-down panel: header, quick toggles, brightness and notification cards. */
final class PanelView extends FrameLayout {
    private static final int ACCENT = 0xFF3E91FF;

    private final PanelService svc;
    private final Toggles toggles;
    private final int cardColor, textColor, subColor, offColor;
    private final int slop;

    private final View dim;
    private final LinearLayout content;
    private final LinearLayout qsCard;
    private final LinearLayout collapsedRow;
    private final LinearLayout expandedGrid;
    private final LinearLayout notifList;
    private final Glyph chevron;
    private final TextView time, date;
    private final List<Tile> tiles = new ArrayList<>();
    private boolean expanded;

    private static final class Tile {
        int t;
        Glyph g;
        TextView label;
    }

    PanelView(PanelService svc, Toggles toggles, boolean dark) {
        super(svc);
        this.svc = svc;
        this.toggles = toggles;
        cardColor = dark ? 0xFF1E1E1E : 0xFFFAFAFA;
        textColor = dark ? 0xFFF2F2F2 : 0xFF202020;
        subColor = dark ? 0xFFAAAAAA : 0xFF6E6E6E;
        offColor = dark ? 0xFF8C8C8C : 0xFF7A7A7A;
        slop = ViewConfiguration.get(svc).getScaledTouchSlop();
        setFocusableInTouchMode(true);

        dim = new View(svc);
        dim.setBackgroundColor(0x99000000);
        addView(dim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        content = new LinearLayout(svc);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, svc.navBarHeight());
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ---- Quick settings card ----
        qsCard = new LinearLayout(svc);
        qsCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColor);
        float r = dp(6);
        bg.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        qsCard.setBackground(bg);
        qsCard.setElevation(dp(8));
        qsCard.setPadding(dp(18), svc.statusBarHeight() + dp(6), dp(18), dp(2));
        qsCard.setClickable(true);
        content.addView(qsCard, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout header = new LinearLayout(svc);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        time = text(26, textColor, false);
        date = text(14, subColor, false);
        date.setPadding(dp(10), dp(6), 0, 0);
        header.addView(time);
        header.addView(date);
        View spacer = new View(svc);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        ImageView gear = new ImageView(svc);
        gear.setImageDrawable(new Glyph(Glyph.GEAR, subColor));
        gear.setPadding(dp(8), dp(8), dp(8), dp(8));
        gear.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { PanelView.this.svc.launch(new Intent(Settings.ACTION_SETTINGS)); }
        });
        header.addView(gear, new LinearLayout.LayoutParams(dp(40), dp(40)));
        ImageView more = new ImageView(svc);
        more.setImageDrawable(new Glyph(Glyph.MORE, subColor));
        more.setPadding(dp(8), dp(8), dp(8), dp(8));
        more.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                PanelView.this.svc.launch(new Intent(PanelView.this.svc, MainActivity.class));
            }
        });
        header.addView(more, new LinearLayout.LayoutParams(dp(40), dp(40)));
        qsCard.addView(header);

        collapsedRow = new LinearLayout(svc);
        collapsedRow.setOrientation(LinearLayout.HORIZONTAL);
        collapsedRow.setPadding(0, dp(8), 0, dp(4));
        for (int t : Toggles.FIRST_ROW) {
            collapsedRow.addView(tile(t, false), new LinearLayout.LayoutParams(0, dp(52), 1));
        }
        qsCard.addView(collapsedRow);

        expandedGrid = new LinearLayout(svc);
        expandedGrid.setOrientation(LinearLayout.VERTICAL);
        expandedGrid.setVisibility(GONE);
        for (int row = 0; row < 3; row++) {
            LinearLayout line = new LinearLayout(svc);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setPadding(0, dp(8), 0, dp(4));
            for (int i = 0; i < 5; i++) {
                line.addView(tile(row * 5 + i, true), new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            }
            expandedGrid.addView(line);
        }
        qsCard.addView(expandedGrid);

        qsCard.addView(brightnessRow());

        ImageView expand = new ImageView(svc);
        chevron = new Glyph(Glyph.EXPAND, subColor);
        expand.setImageDrawable(chevron);
        expand.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { setExpanded(!expanded); }
        });
        qsCard.addView(expand, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(26)));

        // ---- Notifications ----
        ScrollView scroll = new ScrollView(svc);
        scroll.setFillViewport(true);
        scroll.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { PanelView.this.svc.closePanel(); }
        });
        notifList = new LinearLayout(svc);
        notifList.setOrientation(LinearLayout.VERTICAL);
        notifList.setPadding(dp(8), dp(8), dp(8), dp(8));
        scroll.addView(notifList, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        content.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        updateClock();
        refreshTiles();
        refreshNotifications();
    }

    // ---------------------------------------------------------------- build helpers

    private int dp(float v) {
        return svc.dp(v);
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(svc);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private View tile(final int t, boolean withLabel) {
        LinearLayout v = new LinearLayout(svc);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setBackground(rippleless());
        Tile tile = new Tile();
        tile.t = t;
        tile.g = new Glyph(toggles.glyph(t), offColor);
        ImageView icon = new ImageView(svc);
        icon.setImageDrawable(tile.g);
        v.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        if (withLabel) {
            tile.label = text(11, textColor, false);
            tile.label.setGravity(Gravity.CENTER);
            tile.label.setMaxLines(2);
            tile.label.setPadding(0, dp(6), 0, 0);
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

    private Drawable rippleless() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.TRANSPARENT);
        return d;
    }

    private View brightnessRow() {
        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, 0);
        ImageView sun = new ImageView(svc);
        sun.setImageDrawable(new Glyph(Glyph.SUN, offColor));
        row.addView(sun, new LinearLayout.LayoutParams(dp(24), dp(24)));
        SeekBar bar = new SeekBar(svc);
        bar.setMax(255);
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(ACCENT));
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
        row.addView(bar, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        final TextView auto = text(13, subColor, true);
        auto.setText("Auto");
        auto.setPadding(dp(12), dp(8), dp(4), dp(8));
        updateAuto(auto);
        auto.setOnClickListener(new OnClickListener() {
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
                updateAuto(auto);
            }
        });
        row.addView(auto);
        return row;
    }

    private boolean isAutoBrightness() {
        return Settings.System.getInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    }

    private void updateAuto(TextView auto) {
        boolean on = isAutoBrightness();
        auto.setTextColor(on ? ACCENT : subColor);
        auto.setCompoundDrawablePadding(dp(4));
    }

    // ---------------------------------------------------------------- state

    void updateClock() {
        Date now = new Date();
        time.setText(android.text.format.DateFormat.getTimeFormat(svc).format(now));
        date.setText(android.text.format.DateFormat.format("EEE, MMMM d", now));
    }

    private void setExpanded(boolean e) {
        expanded = e;
        collapsedRow.setVisibility(e ? GONE : VISIBLE);
        expandedGrid.setVisibility(e ? VISIBLE : GONE);
        chevron.setType(e ? Glyph.COLLAPSE : Glyph.EXPAND);
        refreshTiles();
    }

    void refreshTiles() {
        for (Tile tile : tiles) {
            boolean on = toggles.isOn(tile.t);
            tile.g.setType(toggles.glyph(tile.t));
            tile.g.setColor(on ? ACCENT : offColor);
            if (tile.label != null) tile.label.setText(toggles.stateLabel(tile.t));
        }
    }

    void refreshNotifications() {
        notifList.removeAllViews();
        if (NotifService.instance == null) {
            LinearLayout c = card();
            TextView t = text(15, textColor, true);
            t.setText("Allow notification access");
            TextView s = text(13, subColor, false);
            s.setText("Tap here, then turn on Experience Panel so your notifications show up in this panel.");
            c.addView(t);
            c.addView(s);
            c.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    svc.launch(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                }
            });
            notifList.addView(c);
            return;
        }
        List<StatusBarNotification> list = NotifService.current();
        boolean anyClearable = false;
        for (StatusBarNotification n : list) {
            View v = notificationCard(n);
            if (v != null) notifList.addView(v);
            anyClearable |= n.isClearable();
        }
        if (list.isEmpty()) {
            TextView none = text(14, 0xDDFFFFFF, false);
            none.setText("No notifications");
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, dp(24), 0, dp(24));
            notifList.addView(none);
        }

        LinearLayout bottom = new LinearLayout(svc);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(cardColor);
        barBg.setCornerRadius(dp(8));
        bottom.setBackground(barBg);
        TextView settings = text(13, textColor, true);
        settings.setText("NOTIFICATION SETTINGS");
        settings.setGravity(Gravity.CENTER);
        settings.setPadding(dp(8), dp(14), dp(8), dp(14));
        settings.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                svc.launch(new Intent("android.settings.NOTIFICATION_SETTINGS"));
            }
        });
        bottom.addView(settings, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        if (anyClearable) {
            View divider = new View(svc);
            divider.setBackgroundColor(subColor & 0x40FFFFFF);
            bottom.addView(divider, new LinearLayout.LayoutParams(dp(1), dp(22)));
            TextView clear = text(13, textColor, true);
            clear.setText("CLEAR ALL");
            clear.setGravity(Gravity.CENTER);
            clear.setPadding(dp(8), dp(14), dp(8), dp(14));
            clear.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { NotifService.dismissAll(); }
            });
            bottom.addView(clear, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        }
        notifList.addView(bottom);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(svc);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColor);
        bg.setCornerRadius(dp(8));
        c.setBackground(bg);
        c.setElevation(dp(2));
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        c.setLayoutParams(lp);
        return c;
    }

    private View notificationCard(final StatusBarNotification sbn) {
        final Notification n = sbn.getNotification();
        Bundle ex = n.extras;
        CharSequence title = ex != null ? ex.getCharSequence(Notification.EXTRA_TITLE) : null;
        CharSequence body = ex != null ? ex.getCharSequence(Notification.EXTRA_BIG_TEXT) : null;
        if (TextUtils.isEmpty(body) && ex != null) body = ex.getCharSequence(Notification.EXTRA_TEXT);
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(body)) {
            if (TextUtils.isEmpty(n.tickerText)) return null;
            body = n.tickerText;
        }
        int appColor = n.color != Notification.COLOR_DEFAULT ? (n.color | 0xFF000000) : ACCENT;

        LinearLayout c = card();

        LinearLayout top = new LinearLayout(svc);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Drawable small = load(n.getSmallIcon());
        if (small != null) {
            small.mutate().setTint(appColor);
            ImageView iv = new ImageView(svc);
            iv.setImageDrawable(small);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(16), dp(16));
            lp.rightMargin = dp(6);
            top.addView(iv, lp);
        }
        TextView app = text(12, appColor, false);
        app.setText(appLabel(sbn.getPackageName()));
        top.addView(app);
        TextView when = text(12, subColor, false);
        when.setText("  •  " + android.text.format.DateFormat.getTimeFormat(svc).format(new Date(sbn.getPostTime())));
        top.addView(when);
        c.addView(top);

        LinearLayout mid = new LinearLayout(svc);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setPadding(0, dp(6), 0, 0);
        LinearLayout texts = new LinearLayout(svc);
        texts.setOrientation(LinearLayout.VERTICAL);
        if (!TextUtils.isEmpty(title)) {
            TextView t = text(15, textColor, true);
            t.setText(title);
            t.setMaxLines(1);
            t.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(t);
        }
        if (!TextUtils.isEmpty(body)) {
            TextView b = text(14, subColor, false);
            b.setText(body);
            b.setMaxLines(4);
            b.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(b);
        }
        mid.addView(texts, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Drawable large = load(n.getLargeIcon());
        if (large != null) {
            ImageView iv = new ImageView(svc);
            iv.setImageDrawable(large);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            GradientDrawable round = new GradientDrawable();
            round.setCornerRadius(dp(8));
            iv.setBackground(round);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
            lp.leftMargin = dp(10);
            mid.addView(iv, lp);
        }
        c.addView(mid);

        if (n.actions != null && n.actions.length > 0) {
            LinearLayout acts = new LinearLayout(svc);
            acts.setOrientation(LinearLayout.HORIZONTAL);
            acts.setPadding(0, dp(6), 0, 0);
            int shown = 0;
            for (final Notification.Action a : n.actions) {
                if (shown == 3) break;
                if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) continue;
                if (TextUtils.isEmpty(a.title)) continue;
                TextView btn = text(13, appColor, true);
                btn.setText(a.title.toString().toUpperCase());
                btn.setPadding(0, dp(8), dp(22), dp(4));
                btn.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { svc.send(a.actionIntent); }
                });
                acts.addView(btn);
                shown++;
            }
            if (shown > 0) c.addView(acts);
        }

        c.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                PendingIntent pi = n.contentIntent;
                if ((n.flags & Notification.FLAG_AUTO_CANCEL) != 0) NotifService.dismiss(sbn);
                if (pi != null) svc.send(pi);
            }
        });
        if (sbn.isClearable()) c.setOnTouchListener(new SwipeToDismiss(sbn));
        return c;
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
                    v.setPressed(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                        dragging = true;
                        v.setPressed(false);
                        ViewGroup parent = (ViewGroup) v.getParent();
                        if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                    }
                    if (dragging) {
                        v.setTranslationX(dx);
                        v.setAlpha(1f - Math.min(1f, Math.abs(dx) / Math.max(1, v.getWidth())));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    v.setPressed(false);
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
                    v.setPressed(false);
                    v.animate().translationX(0).alpha(1).setDuration(150);
                    return true;
            }
        }
    }

    // ---------------------------------------------------------------- open / close

    void animateIn() {
        requestFocus();
        dim.setAlpha(0f);
        dim.animate().alpha(1f).setDuration(200);
        content.setTranslationY(-getResources().getDisplayMetrics().heightPixels * 0.5f);
        content.setAlpha(0.4f);
        content.animate().translationY(0).alpha(1f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(1.6f));
    }

    void animateOut(Runnable end) {
        dim.animate().alpha(0f).setDuration(180);
        content.animate().translationY(-Math.max(content.getHeight(), 1) * 0.6f).alpha(0f).setDuration(180)
                .setInterpolator(new AccelerateInterpolator()).withEndAction(end);
    }

    private float downY;
    private boolean downInCard;

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        // Swipe up on the quick settings card closes the panel.
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downY = ev.getY();
                downInCard = ev.getY() < qsCard.getBottom() + content.getTranslationY();
                break;
            case MotionEvent.ACTION_MOVE:
                if (downInCard && downY - ev.getY() > dp(60)) {
                    downInCard = false;
                    MotionEvent cancel = MotionEvent.obtain(ev);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    svc.closePanel();
                    return true;
                }
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) svc.closePanel();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}
