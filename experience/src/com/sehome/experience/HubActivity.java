package com.sehome.experience;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The combined app's home screen: one place for the panel, nav bar and keyboard settings. */
public class HubActivity extends Activity {
    private static final int ACCENT = 0xFF1AAAF2;
    /** The separate apps this one replaces; running both would show two panels and two bars. */
    private static final String[][] OLD = {
        {"com.sehome.panel", "Experience Panel"},
        {"com.sehome.navbar", "Experience Nav Bar"},
        {"com.sehome.keyboard", "Experience Keyboard"},
    };
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(24), dp(20), dp(24));
        sv.addView(list);
        sv.setFitsSystemWindows(true);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        list.removeAllViews();
        TextView title = new TextView(this);
        title.setText("Samsung Experience");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        list.addView(title);
        TextView intro = new TextView(this);
        intro.setText("The notification panel, navigation buttons and keyboard in one app. "
                + "Turn on \"Samsung Experience\" in Accessibility once and both the panel and the buttons start.");
        intro.setPadding(0, dp(8), 0, dp(16));
        intro.setTextSize(15);
        list.addView(intro);

        for (final String[] old : OLD) {
            if (!installed(old[0])) continue;
            row("Uninstall the old " + old[1],
                    "This app replaces it. Keeping both shows everything twice.",
                    new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + old[0])), true);
        }

        row("Turn on Samsung Experience",
                accessibilityOn() ? "On" : "Accessibility > Installed services > Samsung Experience",
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), !accessibilityOn());
        row("Notification panel", "Notification access, quick settings and swipe area",
                new Intent(this, com.sehome.panel.MainActivity.class), false);
        row("Navigation buttons", "Button order, dark bar, wallpaper on the home screen",
                new Intent(this, com.sehome.navbar.MainActivity.class), false);
        row("Keyboard", "Turn on and choose the Experience Keyboard, sound and vibration",
                new Intent(this, com.sehome.keyboard.SettingsActivity.class), false);
        toggle("Samsung Experience Recents", "The Recents button opens the Samsung Experience app viewer",
                ExperienceService.KEY_RECENTS);
        final boolean pics = ExperienceService.instance != null && ExperienceService.instance.thumbsRunning();
        row("Pictures of apps in Recents" + (pics ? "  ·  On" : "  ·  Off"),
                pics ? "Tap to turn off. After the phone restarts, turn it on again here (Android asks each time)."
                        : "Shows each app on its card, like Samsung Experience. Uses screen capture, "
                        + "so Android shows its screen-sharing icon while it's on.",
                null, false);
        list.getChildAt(list.getChildCount() - 1).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (pics) {
                    ExperienceService.prefs(HubActivity.this).edit().putBoolean(ExperienceService.KEY_THUMBS, false).apply();
                    if (ExperienceService.instance != null) ExperienceService.instance.stopThumbs();
                    build();
                } else {
                    startActivity(new Intent(HubActivity.this, ProjectionActivity.class));
                }
            }
        });
        toggle("Samsung Experience shutdown prompt", "Shown over One UI's power menu; presses its buttons for you",
                ExperienceService.KEY_POWER);
    }

    private void toggle(String name, String sub, final String key) {
        final android.content.SharedPreferences p = ExperienceService.prefs(this);
        final boolean on = p.getBoolean(key, true);
        row(name + (on ? "  ·  On" : "  ·  Off"), sub, null, false);
        View last = list.getChildAt(list.getChildCount() - 1);
        last.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                p.edit().putBoolean(key, !on).apply();
                build();
            }
        });
    }

    private void row(String name, String sub, final Intent target, boolean highlight) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(highlight ? 0xFFE3F4FD : 0xFFF2F2F2);
        r.setBackground(bg);
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextSize(17);
        t.setTextColor(highlight ? ACCENT : 0xFF111111);
        r.addView(t);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextSize(13);
        s.setTextColor(0xFF777777);
        r.addView(s);
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (target == null) return;
                try {
                    startActivity(target);
                } catch (Exception ignored) {
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        list.addView(r, lp);
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private boolean accessibilityOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
