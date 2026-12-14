package com.sehome.navbar;

import android.accessibilityservice.AccessibilityService;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * Draws the Samsung Experience navigation bar.
 *
 * With One UI set to navigation buttons (recommended), the bar sits exactly on
 * top of One UI's own bar: apps keep their space above it, it disappears with
 * the system bar in full-screen apps, and it moves to the side in landscape.
 * With full screen gestures it sits at the bottom and steps aside for the keyboard.
 */
public final class NavController implements SharedPreferences.OnSharedPreferenceChangeListener {
    static NavController instance;
    private final AccessibilityService svc;
    private float dim;

    /** Lets the combined app answer a button itself (its own Recents screen, for one). */
    public interface Interceptor {
        /** @param button NavBarView.RECENTS, HOME or BACK. Return true if handled. */
        boolean onNavPress(int button);
    }

    public static final int RECENTS = NavBarView.RECENTS, HOME = NavBarView.HOME, BACK = NavBarView.BACK;
    private Interceptor interceptor;

    public void setInterceptor(Interceptor i) {
        interceptor = i;
    }

    public NavController(AccessibilityService svc) {
        this.svc = svc;
    }
    private WindowManager wm;
    private NavBarView bar;
    private WindowManager.LayoutParams lp;
    private boolean fullscreen, imeOpen, onHome, drawerOpen, keyguard;
    private int overlayTint;
    private Bitmap lockWallpaper;
    private boolean lockChecked;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    /**
     * The SE Home app drawer's dim at the bottom of the screen, fitted to a screen
     * recording of the drawer on a Galaxy S9 (the drawer darkens towards the bottom,
     * so the bar needs more than the drawer's average dim to match what's above it).
     */
    private static final int DRAWER_TINT = 0xD908101E;
    private String homePackage;
    private Bitmap wallpaper; // scaled and cropped to the screen, for the home screen look
    private BroadcastReceiver receiver;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("navbar", Context.MODE_PRIVATE);
    }

    /** True when One UI uses full screen gestures instead of buttons. */
    static boolean gestureMode(Context c) {
        try {
            if (Settings.Global.getInt(c.getContentResolver(), "navigation_bar_gesture_while_hidden", 0) == 1) return true;
        } catch (Exception ignored) {
        }
        try {
            return Settings.Secure.getInt(c.getContentResolver(), "navigation_mode", 0) == 2;
        } catch (Exception ignored) {
            return false;
        }
    }

    public void start() {
        instance = this;
        wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
        prefs(svc).registerOnSharedPreferenceChangeListener(this);
        homePackage = findHomePackage();
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_WALLPAPER_CHANGED.equals(i.getAction())) {
                    wallpaper = null;
                    lockWallpaper = null;
                    lockChecked = false;
                    updateHome();
                } else {
                    // Screen on/off, unlocked: the lock screen came or went.
                    homePackage = findHomePackage();
                    updateHome();
                }
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_WALLPAPER_CHANGED);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        svc.registerReceiver(receiver, f);
        addBar();
        // After a restart the home screen is already showing when the service starts,
        // so no "window changed" event says so: look at what's on screen instead.
        for (long ms : new long[]{300, 1200, 3000, 8000, 20000}) handler.postDelayed(startupCheck, ms);
    }

    private int stripRetries;

    private final Runnable startupCheck = new Runnable() {
        @Override public void run() {
            if (bar == null) return;
            String h = findHomePackage();
            if (h != null && !"android".equals(h)) homePackage = h;
            String top = null;
            try {
                android.view.accessibility.AccessibilityNodeInfo root = svc.getRootInActiveWindow();
                if (root != null && root.getPackageName() != null) top = root.getPackageName().toString();
            } catch (Exception ignored) {
            }
            if (top != null && !"com.android.systemui".equals(top)) {
                topPackage = top;
                onHome = top.equals(homePackage);
            }
            updateHome();
        }
    };

    private String findHomePackage() {
        try {
            ResolveInfo ri = svc.getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null ? ri.activityInfo.packageName : null;
        } catch (Exception e) {
            return null;
        }
    }

    private int systemDimen(String name, float fallbackDp) {
        Resources r = Resources.getSystem();
        int id = r.getIdentifier(name, "dimen", "android");
        if (id != 0) {
            int v = r.getDimensionPixelSize(id);
            if (v > 0) return v;
        }
        return Math.round(fallbackDp * svc.getResources().getDisplayMetrics().density);
    }

    private Point screen() {
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return p;
    }

    /** Where One UI's bar is: the same place ours goes. */
    private Rect barRect() {
        Point s = screen();
        int rot = wm.getDefaultDisplay().getRotation();
        boolean landscape = s.x > s.y;
        if (!landscape || gestureMode(svc)) {
            int h = systemDimen("navigation_bar_height", 48);
            return new Rect(0, s.y - h, s.x, s.y);
        }
        int w = systemDimen("navigation_bar_width", 48);
        if (rot == Surface.ROTATION_270) return new Rect(0, 0, w, s.y);
        return new Rect(s.x - w, 0, s.x, s.y);
    }

    private void addBar() {
        removeBar();
        NavBarView v = new NavBarView(svc);
        v.apply(prefs(svc));
        v.setDim(dim);
        v.setListener(new NavBarView.Listener() {
            @Override public void onPress(int b) {
                if (interceptor != null && interceptor.onNavPress(b)) return;
                switch (b) {
                    case NavBarView.RECENTS: svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS); break;
                    case NavBarView.HOME: svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME); break;
                    default: svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); break;
                }
            }

            @Override public void onLongPress(int b) {
                switch (b) {
                    case NavBarView.RECENTS:
                        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN);
                        break;
                    case NavBarView.HOME:
                        try {
                            svc.startActivity(new Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Exception e) {
                            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
                        }
                        break;
                    default:
                        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                        break;
                }
            }
        });
        // Full-screen apps (videos, games) hide the system bars; ours follows.
        v.setOnSystemUiVisibilityChangeListener(new View.OnSystemUiVisibilityChangeListener() {
            @Override public void onSystemUiVisibilityChange(int vis) {
                fullscreen = (vis & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) != 0;
                updateVisibility();
            }
        });
        Rect r = barRect();
        Point s = screen();
        boolean vertical = r.height() > r.width();
        v.setOrientation(vertical, vertical && r.left > 0);
        lp = new WindowManager.LayoutParams(r.width(), r.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = r.left;
        lp.y = r.top;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        lp.setTitle("ExperienceNavBar");
        try {
            wm.addView(v, lp);
            bar = v;
        } catch (Exception e) {
            bar = null;
        }
        updateHome();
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

    private void updateVisibility() {
        if (bar == null) return;
        imeOpen = false;
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            for (AccessibilityWindowInfo w : ws) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    imeOpen = true;
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        boolean gestures = gestureMode(svc);
        // With buttons the keyboard sits above the bar, and Back closes it.
        bar.setImeBack(imeOpen && !gestures);
        boolean hide = fullscreen || (gestures && imeOpen && prefs(svc).getBoolean("hide_for_keyboard", true));
        int want = hide ? View.INVISIBLE : View.VISIBLE;
        if (bar.getVisibility() != want) {
            bar.setVisibility(want);
            // A hidden bar lets touches through to the app.
            if (hide) lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            else lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            try {
                wm.updateViewLayout(bar, lp);
            } catch (Exception ignored) {
            }
        }
    }

    // ---- home screen: wallpaper behind the bar, white buttons

    /**
     * The bar shows the wallpaper (white buttons) wherever the screen above it does:
     * the home screen, the app drawer (dimmed), the lock screen and the combined app's
     * Recents and power menu (dimmed to match them).
     */
    private void updateHome() {
        if (bar == null) return;
        if (!prefs(svc).getBoolean("home_wallpaper", true)) {
            bar.setHome(false, null);
            return;
        }
        keyguard = isKeyguard();
        if (overlayTint != 0) {
            bar.setHome(true, wallpaperStrip(false));
            bar.setTint(overlayTint, true);
        } else if (keyguard) {
            bar.setHome(true, wallpaperStrip(true));
            bar.setTint(0, false);
        } else if (onHome) {
            Bitmap strip = wallpaperStrip(false);
            bar.setHome(true, strip);
            bar.setTint(drawerOpen ? DRAWER_TINT : 0, true);
            // Just after a restart the wallpaper may not be readable yet; try again shortly.
            if (strip == null && stripRetries < 10) {
                stripRetries++;
                handler.removeCallbacks(retryStrip);
                handler.postDelayed(retryStrip, 2000);
            } else if (strip != null) {
                stripRetries = 0;
            }
        } else {
            bar.setHome(false, null);
            bar.setTint(0, false);
        }
    }

    private final Runnable retryStrip = new Runnable() {
        @Override public void run() {
            wallpaper = null;
            updateHome();
        }
    };

    private boolean isKeyguard() {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) svc.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked() && "com.android.systemui".equals(topPackage);
        } catch (Exception e) {
            return false;
        }
    }

    /** Set by the combined app while its Recents or power menu covers the screen (0 = none). */
    public void setOverlayTint(int color) {
        overlayTint = color;
        updateHome();
    }

    // ---- app drawer: SE Home has no accessibility event for it, so look for its search bar

    private final Runnable drawerCheck = new Runnable() {
        @Override public void run() {
            boolean open = false;
            try {
                android.view.accessibility.AccessibilityNodeInfo root = svc.getRootInActiveWindow();
                if (root != null && homePackage != null && homePackage.equals(String.valueOf(root.getPackageName()))) {
                    for (String id : new String[]{"apps_searchbar_container", "apps_page_indicator"}) {
                        List<android.view.accessibility.AccessibilityNodeInfo> ns =
                                root.findAccessibilityNodeInfosByViewId(homePackage + ":id/" + id);
                        if (ns == null) continue;
                        for (android.view.accessibility.AccessibilityNodeInfo n : ns) {
                            Rect b = new Rect();
                            n.getBoundsInScreen(b);
                            if (n.isVisibleToUser() && b.width() > 0 && b.height() > 0 && b.top < screen().y / 2) {
                                open = true;
                            }
                        }
                        if (open) break;
                    }
                }
            } catch (Exception ignored) {
            }
            if (open != drawerOpen) {
                drawerOpen = open;
                updateHome();
            }
        }
    };

    private Bitmap wallpaperStrip(boolean lock) {
        if (lock) {
            Bitmap l = lockStrip();
            if (l != null) return l;
        }
        try {
            Point s = screen();
            if (wallpaper == null || wallpaper.getWidth() != s.x || wallpaper.getHeight() != s.y) {
                Drawable d = WallpaperManager.getInstance(svc).getDrawable();
                if (d == null) return null;
                Bitmap b = Bitmap.createBitmap(s.x, s.y, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                int dw = Math.max(1, d.getIntrinsicWidth()), dh = Math.max(1, d.getIntrinsicHeight());
                // Centre-crop, as the home screen shows it.
                float scale = Math.max(s.x / (float) dw, s.y / (float) dh);
                int w = Math.round(dw * scale), h = Math.round(dh * scale);
                int left = (s.x - w) / 2, top = (s.y - h) / 2;
                d.setBounds(left, top, left + w, top + h);
                d.draw(c);
                wallpaper = b;
            }
            Rect r = barRect();
            return Bitmap.createBitmap(wallpaper, r.left, r.top, r.width(), r.height());
        } catch (Throwable e) {
            // No storage permission (needed to read the wallpaper on Android 10), or no wallpaper.
            return null;
        }
    }

    /** The lock screen's own wallpaper, when it has one (null when it uses the home one). */
    private Bitmap lockStrip() {
        try {
            if (!lockChecked) {
                lockChecked = true;
                android.os.ParcelFileDescriptor pfd =
                        WallpaperManager.getInstance(svc).getWallpaperFile(WallpaperManager.FLAG_LOCK);
                if (pfd != null) {
                    Bitmap src = android.graphics.BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor());
                    pfd.close();
                    if (src != null) {
                        Point s = screen();
                        Bitmap b = Bitmap.createBitmap(s.x, s.y, Bitmap.Config.ARGB_8888);
                        Canvas c = new Canvas(b);
                        float scale = Math.max(s.x / (float) src.getWidth(), s.y / (float) src.getHeight());
                        int w = Math.round(src.getWidth() * scale), h = Math.round(src.getHeight() * scale);
                        int left = (s.x - w) / 2, top = (s.y - h) / 2;
                        c.drawBitmap(src, null, new Rect(left, top, left + w, top + h), null);
                        lockWallpaper = b;
                    }
                }
            }
            if (lockWallpaper == null) return null;
            Rect r = barRect();
            return Bitmap.createBitmap(lockWallpaper, r.left, r.top, r.width(), r.height());
        } catch (Throwable e) {
            return null;
        }
    }

    private boolean isActivity(String pkg, String cls) {
        if (pkg == null || cls == null) return false;
        try {
            ActivityInfo ai = svc.getPackageManager().getActivityInfo(new ComponentName(pkg, cls), 0);
            return ai != null;
        } catch (Exception e) {
            return false;
        }
    }

    private String topPackage;

    public void onAccessibilityEvent(AccessibilityEvent e) {
        String pkg = e.getPackageName() != null ? e.getPackageName().toString() : null;
        int type = e.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            String cls = e.getClassName() != null ? e.getClassName().toString() : null;
            if ("com.android.systemui".equals(pkg)) {
                topPackage = pkg;
                if (isKeyguard() != keyguard) updateHome();
            }
            if (isActivity(pkg, cls)) {
                topPackage = pkg;
                if (homePackage == null || "android".equals(homePackage)) homePackage = findHomePackage();
                boolean home = pkg.equals(homePackage);
                if (home != onHome || keyguard) {
                    onHome = home;
                    if (!home) drawerOpen = false;
                    updateHome();
                }
            }
        }
        // The drawer opening or closing changes the launcher's content; check shortly after.
        if (onHome && pkg != null && pkg.equals(homePackage)
                && (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_VIEW_SCROLLED
                || type == AccessibilityEvent.TYPE_ANNOUNCEMENT)) {
            handler.removeCallbacks(drawerCheck);
            handler.postDelayed(drawerCheck, 90);
        }
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            updateVisibility();
        }
    }

    public void onConfigurationChanged(Configuration c) {
        wallpaper = null;
        addBar();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (bar != null) {
            bar.apply(p);
            updateHome();
            updateVisibility();
        }
    }

    /** The notification panel's dim (0..1): the bar darkens with the rest of the screen. */
    public void setDim(float a) {
        dim = a;
        if (bar != null) bar.setDim(a);
    }

    /** Called from the settings screen after the storage permission is granted. */
    void refresh() {
        wallpaper = null;
        addBar();
    }

    public void stop() {
        handler.removeCallbacksAndMessages(null);
        prefs(svc).unregisterOnSharedPreferenceChangeListener(this);
        try {
            svc.unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        removeBar();
        instance = null;
    }
}
