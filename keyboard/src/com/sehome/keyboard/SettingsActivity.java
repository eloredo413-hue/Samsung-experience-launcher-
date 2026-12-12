package com.sehome.keyboard;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Turn the keyboard on, switch to it, and change its options. */
public class SettingsActivity extends Activity {
    private static final int ACCENT = 0xFF3E91FF;
    private LinearLayout list;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(KeyboardService.PREFS, MODE_PRIVATE);
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(24), dp(20), dp(24));
        sv.addView(list);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) build(); // refresh after the keyboard picker closes
    }

    private void build() {
        list.removeAllViews();
        TextView title = new TextView(this);
        title.setText("Experience Keyboard");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        list.addView(title);
        TextView intro = new TextView(this);
        intro.setText("A Samsung Experience style keyboard. Turn it on and switch to it below.");
        intro.setTextSize(15);
        intro.setPadding(0, dp(8), 0, dp(16));
        list.addView(intro);

        step("1. Turn on Experience Keyboard", "Opens the on-screen keyboard list. Switch Experience Keyboard on.",
                enabled(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new android.content.Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                    }
                });
        step("2. Switch to it", "Choose Experience Keyboard as your default keyboard.", isDefault(),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showInputMethodPicker();
                    }
                });

        section("Try it");
        EditText test = new EditText(this);
        test.setHint("Type here");
        list.addView(test);

        section("Options");
        toggle("Number keys row", "number_row", true);
        toggle("Auto capitalise", "auto_cap", true);
        toggle("Double-tap space for full stop", "double_space", true);
        toggle("Vibrate on key press", "vibrate", true);
        toggle("Sound on key press", "sound", false);
        toggle("Dark keyboard", "dark", false);

        TextView tips = new TextView(this);
        tips.setText("Tips: long-press a key for the symbol shown in its corner. Tap Shift twice for caps lock. "
                + "Hold Delete to delete quickly. Long-press the comma key to open these settings. "
                + "In the top bar: (T) opens the number pad, the smiley, sticker and GIF buttons open emoji, the mic switches to voice typing, and the arrow hides the keyboard.");
        tips.setTextSize(13);
        tips.setPadding(0, dp(20), 0, 0);
        list.addView(tips);
    }

    private boolean enabled() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) return false;
        for (InputMethodInfo i : imm.getEnabledInputMethodList()) {
            if (i.getPackageName().equals(getPackageName())) return true;
        }
        return false;
    }

    private boolean isDefault() {
        String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return id != null && id.startsWith(getPackageName() + "/");
    }

    private void step(String title, String desc, boolean done, View.OnClickListener l) {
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
        row.setOnClickListener(l);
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

    private void toggle(String label, final String key, final boolean def) {
        // A real switch: "☑/☐" characters turn into colour emoji on Samsung phones.
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setText(label);
        sw.setTextSize(15);
        sw.setPadding(dp(4), dp(10), dp(4), dp(10));
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                prefs.edit().putBoolean(key, on).apply();
            }
        });
        list.addView(sw);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
