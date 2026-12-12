package com.sehome.panel;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * Puts an invisible strip over the status bar. Swiping down on it opens
 * {@link PanelView}. An accessibility service is the only kind of app that can
 * place a window above the status bar on Android 10 without root.
 */
public class PanelService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    static final String PREFS = "panel";
    static final String KEY_AREA = "area"; // 0 = full width, 1 = left half, 2 = right half
    static final String KEY_DARK = "dark";

    private WindowManager wm;
    private View handle;
    private PanelView panel;
    private Toggles toggles;
    private final Handler h = new Handler(Looper.getMainLooper());
    private BroadcastReceiver rx;

    @Override
    protected void onServiceConnected() {
        CrashLog.install(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        toggles = new Toggles(this);
        prefs().registerOnSharedPreferenceChangeListener(this);
        addHandle();

        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (Intent.ACTION_TIME_TICK.equals(a)) {
                    if (panel != null) panel.updateClock();
                } else if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(a)) {
                    // Sent when Home or Recents is pressed; ignore our own launches.
                    String reason = i.getStringExtra("reason");
                    if (reason != null) closePanel();
                } else {
                    closePanel();
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(rx, f);

        NotifService.onChange = new Runnable() {
            @Override public void run() {
                h.post(new Runnable() {
                    @Override public void run() {
                        if (panel != null) panel.refreshNotifications();
                    }
                });
            }
        };
    }

    SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        closePanel();
        addHandle();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        addHandle();
    }

    @Override
    public void onDestroy() {
        NotifService.onChange = null;
        try { unregisterReceiver(rx); } catch (Exception ignored) { }
        try { prefs().unregisterOnSharedPreferenceChangeListener(this); } catch (Exception ignored) { }
        removeQuietly(handle);
        handle = null;
        if (panel != null) removeQuietly(panel);
        panel = null;
        super.onDestroy();
    }

    int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    int navBarHeight() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private WindowManager.LayoutParams overlayParams(int w, int hgt, int flags) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, hgt,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return lp;
    }

    private void addHandle() {
        if (wm == null) return;
        removeQuietly(handle);
        int area = prefs().getInt(KEY_AREA, 0);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int width = area == 0 ? WindowManager.LayoutParams.MATCH_PARENT : dm.widthPixels / 2;
        WindowManager.LayoutParams lp = overlayParams(width, statusBarHeight(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        lp.gravity = Gravity.TOP | (area == 2 ? Gravity.RIGHT : Gravity.LEFT);
        lp.setTitle("ExperiencePanelHandle");

        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        View v = new View(this);
        v.setOnTouchListener(new View.OnTouchListener() {
            float y0;
            boolean fired;
            android.view.VelocityTracker vt;

            @Override
            public boolean onTouch(View view, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        y0 = ev.getRawY();
                        fired = false;
                        if (vt != null) vt.recycle();
                        vt = android.view.VelocityTracker.obtain();
                        vt.addMovement(ev);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (vt != null) vt.addMovement(ev);
                        if (!fired && ev.getRawY() - y0 > slop * 1.5f) {
                            fired = true;
                            openPanel(true);
                        }
                        // The panel follows the finger for the rest of this swipe.
                        if (fired && panel != null) panel.openDragTo(ev.getRawY() - y0);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        float vy = 0;
                        if (vt != null) {
                            vt.addMovement(ev);
                            vt.computeCurrentVelocity(1000);
                            vy = vt.getYVelocity();
                            vt.recycle();
                            vt = null;
                        }
                        if (fired && panel != null) panel.openRelease(vy);
                        fired = false;
                        return true;
                    default:
                        return true;
                }
            }
        });
        try {
            wm.addView(v, lp);
            handle = v;
        } catch (Exception e) {
            handle = null;
        }
    }

    void openPanel() {
        openPanel(false);
    }

    void openPanel(boolean fromSwipe) {
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km != null && km.isKeyguardLocked()) {
            // Keep notification contents private: use the system panel on the lock screen.
            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
            return;
        }
        if (panel != null) return;
        PanelView p = new PanelView(this, toggles, prefs().getBoolean(KEY_DARK, false));
        WindowManager.LayoutParams lp = overlayParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, 0);
        lp.setTitle("ExperiencePanel");
        try {
            wm.addView(p, lp);
        } catch (Exception e) {
            return;
        }
        panel = p;
        if (fromSwipe) p.beginOpenDrag(); else p.animateIn();
    }

    void closePanel() {
        final PanelView p = panel;
        if (p == null) return;
        panel = null;
        p.animateOut(new Runnable() {
            @Override public void run() {
                removeQuietly(p);
                onPanelDim(0f);
            }
        });
    }

    /** How dark the screen behind the panel is (0..1). The combined app darkens its nav bar to match. */
    protected void onPanelDim(float amount) {
    }

    void launch(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception ignored) {
        }
        closePanel();
    }

    void send(PendingIntent pi) {
        if (pi != null) {
            try {
                pi.send();
            } catch (Exception ignored) {
            }
        }
        closePanel();
    }

    private void removeQuietly(View v) {
        if (v == null || wm == null) return;
        try {
            wm.removeViewImmediate(v);
        } catch (Exception ignored) {
        }
    }
}
