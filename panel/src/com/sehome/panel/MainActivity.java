package com.sehome.panel;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Setup screen: grant the required access and pick where the swipe works. */
public class MainActivity extends Activity {
    private static final int ACCENT = 0xFF3E91FF;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(this);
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
        title.setText("Experience Panel");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        list.addView(title);
        TextView intro = new TextView(this);
        intro.setText("A Samsung Experience style notification panel. Finish the steps below, then swipe down from the top of the screen.");
        intro.setPadding(0, dp(8), 0, dp(16));
        intro.setTextSize(15);
        list.addView(intro);

        final SharedPreferences prefs = getSharedPreferences(PanelService.PREFS, MODE_PRIVATE);
        final String crash = prefs.getString(CrashLog.KEY, null);
        if (crash != null) {
            section("The panel crashed last time");
            TextView c = new TextView(this);
            c.setText(crash);
            c.setTextSize(11);
            c.setTextIsSelectable(true);
            c.setMaxLines(14);
            list.addView(c);
            option("Share crash report", false, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, crash);
                    startActivity(Intent.createChooser(send, "Share crash report"));
                }
            });
            option("Dismiss", false, new View.OnClickListener() {
                @Override public void onClick(View v) { prefs.edit().remove(CrashLog.KEY).apply(); build(); }
            });
        }

        final String pkg = getPackageName();
        step("1. Turn on the panel",
                "Installed services → Experience Panel → On. This lets it sit above the status bar.",
                accessibilityOn(), new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        step("2. Show notifications",
                "Allow notification access so your notifications appear in the panel.",
                listenerOn(), new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
        step("3. Brightness and auto rotate",
                "Allow “Modify system settings” so the slider and Auto rotate toggle work.",
                Settings.System.canWrite(this),
                new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + pkg)));
        step("4. Do not disturb and Mute (optional)",
                "Allow Do not disturb access so those toggles can change it.",
                ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).isNotificationPolicyAccessGranted(),
                new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));

        section("Where the swipe down works");
        final SharedPreferences p = getSharedPreferences(PanelService.PREFS, MODE_PRIVATE);
        int area = p.getInt(PanelService.KEY_AREA, 0);
        String[] areas = {"Whole top edge", "Left half (right half opens One UI's panel)", "Right half (left half opens One UI's panel)"};
        for (int i = 0; i < areas.length; i++) {
            final int value = i;
            option(areas[i], area == i, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    p.edit().putInt(PanelService.KEY_AREA, value).apply();
                    build();
                }
            });
        }

        section("Look");
        final boolean dark = p.getBoolean(PanelService.KEY_DARK, false);
        option("Light", !dark, new View.OnClickListener() {
            @Override public void onClick(View v) { p.edit().putBoolean(PanelService.KEY_DARK, false).apply(); build(); }
        });
        option("Dark", dark, new View.OnClickListener() {
            @Override public void onClick(View v) { p.edit().putBoolean(PanelService.KEY_DARK, true).apply(); build(); }
        });

        TextView note = new TextView(this);
        note.setText("Tips: tap a toggle to switch it, long-press to open its settings. Swipe a notification sideways to clear it. "
                + "Mobile data, Airplane mode, Location and Power saving open their system pages, because Android 10 "
                + "doesn't let apps change them directly. On the lock screen, One UI's own panel opens so notification "
                + "contents stay private.");
        note.setTextSize(13);
        note.setPadding(0, dp(20), 0, 0);
        list.addView(note);
    }

    private void step(String title, String desc, boolean done, final Intent intent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(done ? 0x1A3E91FF : 0x0F000000);
        bg.setCornerRadius(dp(16));
        row.setBackground(bg);
        TextView t = new TextView(this);
        t.setText(title + (done ? " \u2014 done" : ""));
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        if (done) t.setTextColor(ACCENT);
        TextView d = new TextView(this);
        d.setText(done ? desc : desc + "\nTap to open.");
        d.setTextSize(13);
        row.addView(t);
        row.addView(d);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(intent);
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        list.addView(row, lp);
    }

    private void section(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(ACCENT);
        t.setPadding(0, dp(18), 0, dp(6));
        list.addView(t);
    }

    private void option(String label, boolean selected, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText((selected ? "◉  " : "○  ") + label);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(4), dp(10), dp(4), dp(10));
        t.setOnClickListener(l);
        list.addView(t);
    }

    private boolean accessibilityOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    private boolean listenerOn() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName() + "/");
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
