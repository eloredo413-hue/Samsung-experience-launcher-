package com.sehome.navbar;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/** Puts the Samsung Experience style navigation bar at the bottom of the screen. */
public class NavService extends AccessibilityService implements SharedPreferences.OnSharedPreferenceChangeListener {
    static NavService instance;
    private WindowManager wm;
    private NavBarView bar;

    static SharedPreferences prefs(android.content.Context c) {
        return c.getSharedPreferences("navbar", MODE_PRIVATE);
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs(this).registerOnSharedPreferenceChangeListener(this);
        addBar();
    }

    private int heightPx() {
        float dp = getResources().getDisplayMetrics().density;
        return Math.round((prefs(this).getBoolean("slim", false) ? 40 : 48) * dp);
    }

    private void addBar() {
        removeBar();
        NavBarView v = new NavBarView(this);
        v.apply(prefs(this));
        v.setListener(new NavBarView.Listener() {
            @Override public void onPress(int b) {
                switch (b) {
                    case NavBarView.RECENTS: performGlobalAction(GLOBAL_ACTION_RECENTS); break;
                    case NavBarView.HOME: performGlobalAction(GLOBAL_ACTION_HOME); break;
                    default: performGlobalAction(GLOBAL_ACTION_BACK); break;
                }
            }

            @Override public void onLongPress(int b) {
                switch (b) {
                    case NavBarView.RECENTS:
                        performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN);
                        break;
                    case NavBarView.HOME:
                        try {
                            startActivity(new Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Exception e) {
                            performGlobalAction(GLOBAL_ACTION_HOME);
                        }
                        break;
                    default:
                        performGlobalAction(GLOBAL_ACTION_BACK);
                        break;
                }
            }
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, heightPx(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM;
        lp.setTitle("ExperienceNavBar");
        try {
            wm.addView(v, lp);
            bar = v;
        } catch (Exception e) {
            bar = null;
        }
        updateVisibility();
    }

    private void removeBar() {
        if (bar != null) {
            try {
                wm.removeViewImmediate(bar);
            } catch (Exception ignored) {
            }
            bar = null;
        }
    }

    /** The bar steps aside while the keyboard is open so it doesn't cover the bottom row of keys. */
    private void updateVisibility() {
        if (bar == null) return;
        boolean ime = false;
        if (prefs(this).getBoolean("hide_for_keyboard", true)) {
            try {
                List<AccessibilityWindowInfo> ws = getWindows();
                for (AccessibilityWindowInfo w : ws) {
                    if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                        ime = true;
                        break;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        bar.setVisibility(ime ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        updateVisibility();
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if ("slim".equals(key)) {
            addBar();
        } else if (bar != null) {
            bar.apply(p);
            updateVisibility();
        }
    }

    @Override
    public void onDestroy() {
        prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        removeBar();
        instance = null;
        super.onDestroy();
    }
}
