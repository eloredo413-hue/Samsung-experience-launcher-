package com.sehome.navbar;

import android.accessibilityservice.AccessibilityService;
import android.content.res.Configuration;
import android.view.accessibility.AccessibilityEvent;

/** The stand-alone Nav Bar app's service; the bar itself is {@link NavController}. */
public class NavService extends AccessibilityService {
    private NavController nav;

    @Override
    protected void onServiceConnected() {
        nav = new NavController(this);
        nav.start();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (nav != null) nav.onAccessibilityEvent(e);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (nav != null) nav.onConfigurationChanged(c);
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        if (nav != null) nav.stop();
        nav = null;
        super.onDestroy();
    }
}
