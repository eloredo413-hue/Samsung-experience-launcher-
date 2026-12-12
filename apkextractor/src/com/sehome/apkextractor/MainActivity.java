package com.sehome.apkextractor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Environment;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/** Lists every installed app, built-in ones included, and copies the chosen APK to /sdcard/APKs. */
public class MainActivity extends Activity {
    static class App {
        String label, pkg, version, path;
        boolean system;
        long size;
    }

    private final List<App> all = new ArrayList<App>();
    private final List<App> shown = new ArrayList<App>();
    private final HashMap<String, Drawable> icons = new HashMap<String, Drawable>();
    private Adapter adapter;
    private TextView status;
    private String filter = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(8);

        EditText search = new EditText(this);
        search.setHint("Search apps (try \"weather\")");
        search.setSingleLine(true);
        root.addView(search, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setPadding(pad * 2, pad / 2, pad * 2, pad / 2);
        status.setTextColor(Color.LTGRAY);
        status.setText("Loading apps…");
        root.addView(status);

        ListView list = new ListView(this);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setFastScrollEnabled(true);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) { }
            public void afterTextChanged(Editable s) {
                filter = s.toString().trim().toLowerCase(Locale.US);
                applyFilter();
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                extract(shown.get(pos));
            }
        });
        new Loader().execute();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void applyFilter() {
        shown.clear();
        for (App a : all) {
            if (filter.length() == 0 || a.label.toLowerCase(Locale.US).contains(filter)
                    || a.pkg.toLowerCase(Locale.US).contains(filter)) shown.add(a);
        }
        adapter.notifyDataSetChanged();
        status.setText(shown.size() + " apps · tap one to save it to /sdcard/APKs · Menu: system files");
    }

    class Loader extends AsyncTask<Void, Void, List<App>> {
        @Override protected List<App> doInBackground(Void... v) {
            PackageManager pm = getPackageManager();
            List<App> out = new ArrayList<App>();
            for (PackageInfo pi : pm.getInstalledPackages(0)) {
                ApplicationInfo ai = pi.applicationInfo;
                if (ai == null || ai.sourceDir == null) continue;
                App a = new App();
                CharSequence l = ai.loadLabel(pm);
                a.label = l == null ? pi.packageName : l.toString();
                a.pkg = pi.packageName;
                a.version = pi.versionName == null ? String.valueOf(pi.versionCode) : pi.versionName;
                a.path = ai.sourceDir;
                a.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                a.size = new File(ai.sourceDir).length();
                out.add(a);
            }
            Collections.sort(out, new Comparator<App>() {
                public int compare(App x, App y) { return x.label.compareToIgnoreCase(y.label); }
            });
            return out;
        }

        @Override protected void onPostExecute(List<App> r) {
            all.clear();
            all.addAll(r);
            applyFilter();
        }
    }

    private void extract(final App a) {
        final ProgressDialog pd = ProgressDialog.show(this, null, "Saving " + a.label + "…", true);
        new AsyncTask<Void, Void, String>() {
            File dest, extra;

            @Override protected String doInBackground(Void... v) {
                if (!Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
                    return "Storage isn't available. Unplug USB storage mode and try again.";
                }
                File dir = new File(Environment.getExternalStorageDirectory(), "APKs");
                dir.mkdirs();
                String name = (a.label + "_" + a.version).replaceAll("[^A-Za-z0-9._-]+", "_");
                dest = new File(dir, name + ".apk");
                try {
                    copy(new File(a.path), dest);
                    // Built-in apps keep their code in a .odex file next to the APK.
                    File odex = new File(a.path.replaceAll("\\.apk$", ".odex"));
                    if (odex.exists()) {
                        extra = new File(dir, name + ".odex");
                        copy(odex, extra);
                    }
                    return null;
                } catch (Exception e) {
                    return "Couldn't save it: " + e.getMessage();
                }
            }

            @Override protected void onPostExecute(String error) {
                try { pd.dismiss(); } catch (Exception ignored) { }
                AlertDialog.Builder d = new AlertDialog.Builder(MainActivity.this);
                if (error != null) {
                    d.setTitle(a.label).setMessage(error).setPositiveButton("OK", null).show();
                    return;
                }
                d.setTitle("Saved")
                        .setMessage(a.label + " (" + a.pkg + ")\n\nSaved to:\n" + dest.getAbsolutePath()
                                + (extra != null ? "\n" + extra.getAbsolutePath()
                                + "\n\nThis is a built-in app: send both files." : ""))
                        .setPositiveButton("Share", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface di, int w) {
                                Intent s = new Intent(Intent.ACTION_SEND);
                                s.setType("application/vnd.android.package-archive");
                                s.putExtra(Intent.EXTRA_STREAM, Uri.fromFile(dest));
                                try {
                                    startActivity(Intent.createChooser(s, "Share APK"));
                                } catch (Exception ignored) { }
                            }
                        })
                        .setNegativeButton("Done", null)
                        .show();
            }
        }.execute();
    }

    static long copy(File from, File to) throws Exception {
        InputStream in = null;
        OutputStream out = null;
        long total = 0;
        try {
            in = new FileInputStream(from);
            out = new FileOutputStream(to);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
            }
            out.flush();
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
            try { if (out != null) out.close(); } catch (Exception ignored) { }
        }
        return total;
    }

    /** Copies /system/framework (needed to read built-in apps' .odex code) to /sdcard/APKs/framework. */
    private void saveFramework() {
        final ProgressDialog pd = ProgressDialog.show(this, null, "Saving system files…", true);
        new AsyncTask<Void, Void, String>() {
            @Override protected String doInBackground(Void... v) {
                if (!Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
                    return "Storage isn't available. Unplug USB storage mode and try again.";
                }
                File dir = new File(Environment.getExternalStorageDirectory(), "APKs/framework");
                dir.mkdirs();
                File[] files = new File("/system/framework").listFiles();
                if (files == null) return "Couldn't read /system/framework.";
                int count = 0;
                long bytes = 0;
                for (File f : files) {
                    String n = f.getName();
                    if (!(n.endsWith(".odex") || n.endsWith(".jar") || n.endsWith(".apk"))) continue;
                    try {
                        bytes += copy(f, new File(dir, n));
                        count++;
                    } catch (Exception ignored) { }
                }
                return "Saved " + count + " files (" + (bytes / (1024 * 1024)) + " MB) to:\n"
                        + dir.getAbsolutePath()
                        + "\n\nZip the framework folder with ZArchiver (split it if it's over your upload limit) and send it.";
            }

            @Override protected void onPostExecute(String msg) {
                try { pd.dismiss(); } catch (Exception ignored) { }
                new AlertDialog.Builder(MainActivity.this).setTitle("System files")
                        .setMessage(msg).setPositiveButton("OK", null).show();
            }
        }.execute();
    }

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu m) {
        m.add(0, 1, 0, "Save system files (framework)");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == 1) {
            saveFramework();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(8), dp(12), dp(8));
                h = new Holder();
                h.icon = new ImageView(MainActivity.this);
                row.addView(h.icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
                LinearLayout text = new LinearLayout(MainActivity.this);
                text.setOrientation(LinearLayout.VERTICAL);
                text.setPadding(dp(12), 0, 0, 0);
                h.title = new TextView(MainActivity.this);
                h.title.setTextSize(17);
                h.title.setTextColor(Color.WHITE);
                h.sub = new TextView(MainActivity.this);
                h.sub.setTextSize(12);
                h.sub.setTextColor(Color.GRAY);
                text.addView(h.title);
                text.addView(h.sub);
                row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
                row.setTag(h);
                v = row;
            } else {
                h = (Holder) v.getTag();
            }
            App a = shown.get(i);
            h.title.setText(a.label);
            h.sub.setText(a.pkg + "\n" + a.version + " · " + (a.size / 1024) + " KB"
                    + (a.system ? " · built-in" : ""));
            Drawable d = icons.get(a.pkg);
            if (d == null) {
                try {
                    d = getPackageManager().getApplicationIcon(a.pkg);
                } catch (Exception e) {
                    d = getResources().getDrawable(android.R.drawable.sym_def_app_icon);
                }
                icons.put(a.pkg, d);
            }
            h.icon.setImageDrawable(d);
            return v;
        }
    }

    static class Holder {
        ImageView icon;
        TextView title, sub;
    }
}
