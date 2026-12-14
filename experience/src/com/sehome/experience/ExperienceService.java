package com.sehome.experience;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import com.sehome.navbar.NavController;
import com.sehome.panel.PanelService;

import java.util.List;

/**
 * The single accessibility service of the combined app: the notification panel
 * (from {@link PanelService}), the navigation bar (which darkens with the panel),
 * the Samsung Experience Recents screen and the Samsung Experience shutdown prompt.
 */
public class ExperienceService extends PanelService {
    static final String PREFS = "experience";
    static final String KEY_RECENTS = "se_recents", KEY_POWER = "se_power_menu", KEY_THUMBS = "se_recents_pictures";
    static ExperienceService instance;
    private Thumbs thumbs;
    /** The app in front (null on the home screen), and when its picture was last taken. */
    private String current;
    private long lastShot;
    private static final String SYSTEMUI = "com.android.systemui";

    /** The same dim Recents and the power menu draw, so the nav bar blends in. */
    private static final int RECENTS_TINT = 0xB4000000, POWER_TINT = 0xC80B0E13;
    private NavController nav;
    private RecentApps recents;
    private WindowManager wm;
    private RecentsView recentsView;
    private PowerMenuView powerView;
    private final Handler h = new Handler(Looper.getMainLooper());

    static SharedPreferences prefs(android.content.Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        recents = new RecentApps(this);
        instance = this;
        thumbs = new Thumbs(this);
        nav = new NavController(this);
        nav.setInterceptor(new NavController.Interceptor() {
            @Override public boolean onNavPress(int b) {
                if (b == NavController.RECENTS) {
                    if (recentsView != null) {
                        closeRecents();
                        return true;
                    }
                    if (prefs(ExperienceService.this).getBoolean(KEY_RECENTS, true)) {
                        showRecents();
                        return true;
                    }
                    return false;
                }
                if (recentsView != null) {
                    closeRecents();
                    return b == NavController.BACK; // Home still goes home
                }
                return false;
            }
        });
        nav.start();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (nav != null) nav.onAccessibilityEvent(e);
        CharSequence p = e.getPackageName();
        String pkg = p != null ? p.toString() : null;
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && recents != null) {
            if (recents.opened(pkg)) {
                if (!pkg.equals(current)) {
                    current = pkg;
                    shotSoon(900);
                }
            } else if (recents.isHome(pkg)) {
                current = null;
            }
        }
        if (current != null && current.equals(pkg) && e.getEventType() == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                && System.currentTimeMillis() - lastShot > 2500) {
            shotSoon(400);
        }
        if (SYSTEMUI.equals(pkg) || e.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            checkPowerMenu();
        }
    }

    // ------------------------------------------------------------ app pictures

    void startThumbs() {
        if (thumbs != null) thumbs.start();
    }

    boolean thumbsRunning() {
        return thumbs != null && thumbs.running();
    }

    void stopThumbs() {
        if (thumbs != null) {
            thumbs.stop();
            thumbs.clear();
        }
    }

    private final Runnable shot = new Runnable() {
        @Override public void run() {
            if (thumbs == null || current == null || recentsView != null || powerView != null) return;
            lastShot = System.currentTimeMillis();
            thumbs.capture(current);
        }
    };

    private void shotSoon(long ms) {
        if (thumbs == null || !thumbs.running()) return;
        h.removeCallbacks(shot);
        h.postDelayed(shot, ms);
    }

    @Override
    public boolean onUnbind(Intent i) {
        if (thumbs != null) thumbs.stop();
        if (instance == this) instance = null;
        return super.onUnbind(i);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (nav != null) nav.onConfigurationChanged(c);
        closeRecents();
    }

    @Override
    protected void onPanelDim(float amount) {
        if (nav != null) nav.setDim(amount);
    }

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        removeQuietly(recentsView);
        recentsView = null;
        removeQuietly(powerView);
        powerView = null;
        if (nav != null) nav.stop();
        nav = null;
        super.onDestroy();
    }

    private WindowManager.LayoutParams fullScreen(String title) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        lp.setTitle(title);
        return lp;
    }

    private int screenW() {
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return p.x;
    }

    private int screenH() {
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return p.y;
    }

    private void removeQuietly(View v) {
        if (v == null || wm == null) return;
        try {
            wm.removeViewImmediate(v);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ Recents

    private void showRecents() {
        if (recentsView != null || wm == null) return;
        // A last picture of the app being left, before Recents covers it.
        h.removeCallbacks(shot);
        if (thumbs != null && current != null) thumbs.capture(current);
        Point s = new Point();
        wm.getDefaultDisplay().getRealSize(s);
        RecentsView v = new RecentsView(this, new RecentsView.Listener() {
            @Override public void open(final String pkg, final boolean split) {
                // Start the app while Recents is still on screen: Android 10 only lets an
                // app open another one while it has a window showing.
                boolean started = launch(pkg);
                h.postDelayed(new Runnable() {
                    @Override public void run() {
                        closeRecents();
                    }
                }, started ? 120 : 0);
                if (!started) {
                    openFromSystemRecents(pkg);
                    return;
                }
                // If the app still isn't in front, ask One UI's own Recents to bring it back.
                h.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (!pkg.equals(current)) openFromSystemRecents(pkg);
                    }
                }, 1100);
                if (split) {
                    h.postDelayed(new Runnable() {
                        @Override public void run() {
                            performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN);
                        }
                    }, 900);
                }
            }

            @Override public void closeApp(String pkg) {
                recents.remove(pkg);
                if (thumbs != null) thumbs.forget(pkg);
                kill(pkg);
            }

            @Override public void closeAll(List<String> pkgs) {
                for (String p : pkgs) kill(p);
                recents.clear();
                if (thumbs != null) thumbs.clear();
                closeRecents();
                performGlobalAction(GLOBAL_ACTION_HOME);
            }

            @Override public void systemRecents() {
                closeRecents();
                performGlobalAction(GLOBAL_ACTION_RECENTS);
            }

            @Override public void dismiss() {
                closeRecents();
            }
        }, RecentsView.wallpaperFor(this, s.x, s.y));
        v.setThumbs(thumbs);
        v.setApps(recents.get());
        try {
            wm.addView(v, fullScreen("ExperienceRecents"));
        } catch (Exception e) {
            performGlobalAction(GLOBAL_ACTION_RECENTS);
            return;
        }
        recentsView = v;
        v.animateIn();
        if (nav != null) nav.setOverlayTint(RECENTS_TINT);
    }

    private boolean launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        // Brings the app's existing task back rather than starting it again.
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Opens One UI's Recents and taps the app's card there; the system can always switch apps. */
    private void openFromSystemRecents(final String pkg) {
        final String label;
        try {
            label = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return;
        }
        performGlobalAction(GLOBAL_ACTION_RECENTS);
        h.postDelayed(new Runnable() {
            int tries = 6;
            @Override public void run() {
                AccessibilityNodeInfo n = findAnywhere(label);
                while (n != null && !n.isClickable()) n = n.getParent();
                if (n != null) {
                    n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                } else if (--tries > 0) {
                    h.postDelayed(this, 250);
                }
            }
        }, 450);
    }

    private AccessibilityNodeInfo findAnywhere(String label) {
        List<AccessibilityWindowInfo> ws;
        try {
            ws = getWindows();
        } catch (Exception e) {
            return null;
        }
        for (AccessibilityWindowInfo w : ws) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null || getPackageName().contentEquals(String.valueOf(root.getPackageName()))) continue;
            List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByText(label);
            if (found == null) continue;
            for (AccessibilityNodeInfo n : found) {
                CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
                if (t != null && t.toString().trim().startsWith(label)) return n;
            }
        }
        return null;
    }

    private void closeRecents() {
        final RecentsView v = recentsView;
        if (v == null) return;
        recentsView = null;
        if (nav != null) nav.setOverlayTint(powerView != null ? POWER_TINT : 0);
        v.animateOut(new Runnable() {
            @Override public void run() {
                removeQuietly(v);
            }
        });
    }

    /** Ends an app that is in the background, as far as Android lets another app. */
    private void kill(String pkg) {
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null) am.killBackgroundProcesses(pkg);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ Shutdown prompt

    private static final String[] POWER_TEXT = {"Power off", "Restart", "Emergency mode"};
    private boolean powerConfirmed;

    /** Finds a button of One UI's power menu by its text. */
    private AccessibilityNodeInfo findSystemUi(String label) {
        List<AccessibilityWindowInfo> ws;
        try {
            ws = getWindows();
        } catch (Exception e) {
            return null;
        }
        for (AccessibilityWindowInfo w : ws) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null || root.getPackageName() == null || !SYSTEMUI.equals(root.getPackageName().toString())) {
                continue;
            }
            List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByText(label);
            if (found == null) continue;
            for (AccessibilityNodeInfo n : found) {
                CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
                if (t != null && t.toString().trim().equalsIgnoreCase(label)) return n;
            }
        }
        return null;
    }

    private void checkPowerMenu() {
        if (wm == null || !prefs(this).getBoolean(KEY_POWER, true)) return;
        boolean open = findSystemUi(POWER_TEXT[0]) != null && findSystemUi(POWER_TEXT[1]) != null;
        if (open && powerView == null) {
            showPowerMenu();
        } else if (!open && powerView != null && !powerConfirmed) {
            // One UI's menu closed by itself (screen off, timeout).
            closePowerMenu(false);
        }
    }

    private void showPowerMenu() {
        powerConfirmed = false;
        PowerMenuView v = new PowerMenuView(this, new PowerMenuView.Listener() {
            @Override public void confirm(int action) {
                powerConfirmed = true;
                if (action == PowerMenuView.EMERGENCY) {
                    // One UI shows its own Emergency mode screen next.
                    pressSystemUi(POWER_TEXT[action], 1);
                    closePowerMenu(false);
                    return;
                }
                pressSystemUi(POWER_TEXT[action], 3);
                // In case nothing happens (the menu text differs), give the screen back.
                h.postDelayed(new Runnable() {
                    @Override public void run() {
                        closePowerMenu(false);
                    }
                }, 6000);
            }

            @Override public void dismiss() {
                closePowerMenu(true);
            }
        }, false, RecentsView.wallpaperFor(this, screenW(), screenH()));
        v.setAvailable(PowerMenuView.EMERGENCY, findSystemUi(POWER_TEXT[2]) != null);
        try {
            wm.addView(v, fullScreen("ExperiencePowerMenu"));
        } catch (Exception e) {
            return;
        }
        powerView = v;
        v.animateIn();
        if (nav != null) nav.setOverlayTint(POWER_TINT);
    }

    /**
     * Presses One UI's own button. One UI asks once more on a second screen with
     * the same button, so it is pressed again while it keeps showing up.
     */
    private void pressSystemUi(final String label, final int tries) {
        AccessibilityNodeInfo n = findSystemUi(label);
        while (n != null && !n.isClickable()) n = n.getParent();
        if (n != null) n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        if (tries > 1) {
            h.postDelayed(new Runnable() {
                @Override public void run() {
                    pressSystemUi(label, tries - 1);
                }
            }, 700);
        }
    }

    private void closePowerMenu(boolean closeSystemMenu) {
        final PowerMenuView v = powerView;
        if (v == null) return;
        powerView = null;
        powerConfirmed = false;
        if (nav != null) nav.setOverlayTint(recentsView != null ? RECENTS_TINT : 0);
        v.animateOut(new Runnable() {
            @Override public void run() {
                removeQuietly(v);
            }
        });
        if (closeSystemMenu) {
            // After our window is gone, so the Back press reaches One UI's menu.
            h.postDelayed(new Runnable() {
                @Override public void run() {
                    performGlobalAction(GLOBAL_ACTION_BACK);
                }
            }, 220);
        }
    }
}
