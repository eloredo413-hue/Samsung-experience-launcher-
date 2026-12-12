package com.sehome.navbar;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Setup steps and options for the navigation bar. */
public class MainActivity extends Activity {
    private LinearLayout root;
    private TextView status;
    private NavBarView preview;
    private float dp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * dp);
        root.setPadding(pad, pad, pad, pad);
        sv.addView(root);
        setContentView(sv);

        TextView title = text("Experience Nav Bar", 24, true);
        root.addView(title);
        preview = new NavBarView(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (int) (48 * dp));
        plp.topMargin = (int) (16 * dp);
        plp.bottomMargin = (int) (8 * dp);
        root.addView(preview, plp);

        heading("1. Turn on the bar");
        status = text("", 15, false);
        root.addView(status);
        button("Open Accessibility settings", new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        root.addView(text("Tap Installed services → Experience Nav Bar → On.", 14, false));

        heading("2. Hide the One UI buttons");
        root.addView(text("Settings → Display → Navigation bar → choose Full screen gestures, then turn off "
                + "Gesture hints. The Samsung Experience bar then takes their place. Swiping up from the bottom "
                + "still works as a gesture.", 14, false));
        button("Open Display settings", new Intent(Settings.ACTION_DISPLAY_SETTINGS));

        heading("Options");
        option("Dark bar", "dark", false);
        option("Back on the left (Back · Home · Recents)", "back_left", false);
        option("Slim bar", "slim", false);
        option("Vibrate on tap", "vibrate", true);
        option("Hide while the keyboard is open", "hide_for_keyboard", true);
        root.addView(text("\nLong-press Home for the assistant and Recents for split screen.", 14, false));
    }

    @Override
    protected void onResume() {
        super.onResume();
        status.setText(NavService.instance != null ? "✓ The bar is on." : "The bar is off.");
        preview.apply(NavService.prefs(this));
    }

    private TextView text(String s, float sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, (int) (4 * dp), 0, (int) (4 * dp));
        return t;
    }

    private void heading(String s) {
        TextView t = text(s, 17, true);
        t.setPadding(0, (int) (20 * dp), 0, (int) (4 * dp));
        root.addView(t);
    }

    private void button(String label, final Intent i) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(i);
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        });
        root.addView(btn);
    }

    private void option(String label, final String key, boolean def) {
        final SharedPreferences p = NavService.prefs(this);
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextSize(15);
        cb.setChecked(p.getBoolean(key, def));
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                p.edit().putBoolean(key, on).apply();
                preview.apply(p);
            }
        });
        root.addView(cb);
    }
}
