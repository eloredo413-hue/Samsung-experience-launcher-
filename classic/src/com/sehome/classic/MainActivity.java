package com.sehome.classic;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;
import java.util.Locale;

/** The main menu: versions, their images, display and SD card settings, and the running Android. */
public class MainActivity extends Activity {
    private static final int GROUND = 0xFF16171A, GROUND2 = 0xFF202126, INK = 0xFFECEEF2, DIM = 0xFFA3A7B0,
            DROID = 0xFFA4C639, FOCUS = 0xFFFFA014;
    private static final int PICK_ZIP = 7;

    private LinearLayout list;
    private SharedPreferences prefs;
    private Versions.Version importFor;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("prefs", MODE_PRIVATE);
        getWindow().setStatusBarColor(0xFF121214);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(GROUND);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(14), dp(10), dp(14), dp(24));
        sv.addView(list);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        showCrashReport();
        EmuSession.onExit = new Runnable() {
            @Override public void run() {
                runOnUiThread(new Runnable() { @Override public void run() { stopService(new Intent(MainActivity.this, EmuService.class)); build(); } });
            }
        };
        build();
    }

    /** If the app crashed last time, show why, with a way to share it. */
    private void showCrashReport() {
        final java.io.File f = App.crashFile(this);
        if (!f.isFile()) return;
        String text;
        try {
            byte[] b = new byte[(int) Math.min(f.length(), 20000)];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b);
            in.close();
            text = new String(b, 0, Math.max(0, n), "UTF-8");
        } catch (Exception e) { text = String.valueOf(e); }
        f.delete();
        final String report = text;
        new AlertDialog.Builder(this).setTitle("Early Android crashed last time")
                .setMessage(report)
                .setPositiveButton("Share report", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, report), "Share crash report"));
                    }
                }).setNegativeButton("Close", null).show();
    }

    private void build() {
        list.removeAllViews();
        TextView eyebrow = text("ANDROID 2007 → 2009 · ARMv5TE", 12, DROID, true);
        eyebrow.setLetterSpacing(0.14f);
        list.addView(eyebrow);
        TextView h = text("Early Android", 38, INK, true);
        list.addView(h);
        list.addView(text("The first Android releases, from the m3 beta of November 2007 to 1.5 Cupcake, "
                + "booted from Google's own system images in the SDK emulator, inside a phone of their time.", 15, DIM, false));

        final EmuSession s = EmuSession.current;
        if (s != null && s.running()) {
            bar("Running", "Android " + s.version.name);
            LinearLayout card = card();
            card.addView(text("Android " + s.version.name + " · " + s.version.codename + " is on", 18, INK, true));
            LinearLayout row = new LinearLayout(this);
            row.addView(pill("Return", true, new View.OnClickListener() {
                @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, EmulatorActivity.class)); }
            }));
            row.addView(pill("Terminal", false, new View.OnClickListener() {
                @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, TerminalActivity.class)); }
            }));
            row.addView(pill("Power off", false, new View.OnClickListener() {
                @Override public void onClick(View v) { s.powerOff(); Toast.makeText(MainActivity.this, "Powering off…", Toast.LENGTH_SHORT).show(); }
            }));
            card.addView(row);
            list.addView(card);
        }

        bar("Versions", "Google system images");
        for (final Versions.Version v : Versions.ALL) {
            LinearLayout card = card();
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.BOTTOM);
            top.addView(text(v.name, 28, INK, true));
            TextView code = text("  " + v.codename, 16, DROID, true);
            top.addView(code);
            card.addView(top);
            card.addView(text(v.date + " · " + v.kernel + " · " + v.phoneName()
                    + (v.tested ? "" : " · not tested yet"), 12, DIM, false));
            card.addView(text(v.about, 14, DIM, false));
            boolean ok = ImageStore.installed(this, v);
            String state = ok ? "Ready · " + mb(ImageStore.size(ImageStore.imagesDir(this, v)))
                    + (ImageStore.userData(this, v).isFile() ? " · has been booted" : "")
                    : "Images not installed — tap to get them";
            card.addView(text(state, 13, ok ? DROID : FOCUS, true));
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) { versionMenu(v); }
            });
            list.addView(card);
        }

        bar("Display", "how Android is shown");
        final int style = prefs.getInt("style", PhoneView.STYLE_SKIN);
        LinearLayout disp = card();
        LinearLayout r = new LinearLayout(this);
        String[] names = {"Original SDK phone", "Phone of its era", "Android alone"};
        for (int i = 0; i < 3; i++) {
            final int st = i;
            r.addView(pill(names[i], style == i, new View.OnClickListener() {
                @Override public void onClick(View v) { prefs.edit().putInt("style", st).apply(); build(); }
            }));
        }
        android.widget.HorizontalScrollView rs = new android.widget.HorizontalScrollView(this);
        rs.addView(r);
        disp.addView(rs);
        disp.addView(text(style == PhoneView.STYLE_SKIN
                ? "The red phone of Google's own SDK emulator (its 2008 skin), with its keyboard. Tap the keys like the real emulator."
                : style == PhoneView.STYLE_DRAWN
                ? "m3 and m5 in a 2007-style candy bar, 1.0 and 1.1 in a slider with a trackball, 1.5 in a white touch phone."
                : "Android fills the screen, with a row of its keys beneath.", 13, DIM, false));
        disp.addView(text("The \u2022\u2022\u2022 button above the phone opens the menu: main menu, terminal, keyboard, screenshot, power off.", 13, DIM, false));
        list.addView(disp);

        bar("SD card", "one per version");
        LinearLayout sd = card();
        final int size = prefs.getInt("sd", 256);
        LinearLayout sr = new LinearLayout(this);
        for (final int mb : SdCard.SIZES_MB) {
            sr.addView(pill(mb >= 1024 ? (mb / 1024) + " GB" : mb + " MB", mb == size, new View.OnClickListener() {
                @Override public void onClick(View v) { prefs.edit().putInt("sd", mb).apply(); build(); }
            }));
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.addView(sr);
        sd.addView(hs);
        sd.addView(text("Used for a version's card the first time it boots. Erase a card from the version's menu to make a new one.", 13, DIM, false));
        list.addView(sd);

        bar("About", "images and code");
        LinearLayout ab = card();
        TextView t = text("The emulator is the Android SDK emulator (QEMU with Google's goldfish board), built for ARM "
                + "phones. It runs the original kernels and system images instruction by instruction, so the first "
                + "boot of a version takes a few minutes. The system images belong to Google and are downloaded "
                + "from Google's SDK archive, or imported from a zip you have. Android is a trademark of Google LLC.", 13, DIM, false);
        t.setMovementMethod(LinkMovementMethod.getInstance());
        ab.addView(t);
        list.addView(ab);
    }

    // ---------------------------------------------------------------- version menu

    private void versionMenu(final Versions.Version v) {
        final boolean ok = ImageStore.installed(this, v);
        final java.util.List<String> items = new java.util.ArrayList<String>();
        final java.util.List<Runnable> acts = new java.util.ArrayList<Runnable>();
        if (ok) {
            items.add("Start");
            acts.add(new Runnable() { @Override public void run() { start(v); } });
        }
        if (v.sources.length > 0) {
            items.add(ok ? "Download again" : "Download");
            acts.add(new Runnable() { @Override public void run() { download(v); } });
        }
        if (ok && ImageStore.hasMusicApp(this, v)) {
            items.add("Add music (MP3)…");
            acts.add(new Runnable() { @Override public void run() { pickMusic(v); } });
            items.add("Music on the SD card…");
            acts.add(new Runnable() { @Override public void run() { musicList(v); } });
        } else if (ok) {
            items.add("Music: not in this version");
            acts.add(new Runnable() { @Override public void run() {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("No music player in Android " + v.name)
                        .setMessage("This build has no Music app, so it cannot play songs, even ones on its SD card. "
                                + "Google added the Music app in the 0.9 beta (Aug 2008); 0.9, 1.0, 1.1 and 1.5 all have it.")
                        .setPositiveButton("OK", null).show();
            } });
        }
        if (ok) {
            items.add("Add app (APK)…");
            acts.add(new Runnable() { @Override public void run() { pickApk(v); } });
        }
        items.add("Import a zip with the images…");
        acts.add(new Runnable() { @Override public void run() { pickZip(v); } });
        if (ok) {
            items.add("Factory reset (apps and settings)");
            acts.add(new Runnable() { @Override public void run() {
                if (busy(v)) return;
                ImageStore.factoryReset(MainActivity.this, v);
                toast("Android " + v.name + " will start fresh");
                build();
            } });
            items.add("Erase the SD card");
            acts.add(new Runnable() { @Override public void run() {
                if (busy(v)) return;
                ImageStore.sdCard(MainActivity.this, v).delete();
                toast("A new card is made at the next start");
            } });
            items.add("Delete the images");
            acts.add(new Runnable() { @Override public void run() {
                if (busy(v)) return;
                ImageStore.delete(ImageStore.imagesDir(MainActivity.this, v));
                ImageStore.delete(ImageStore.dataDir(MainActivity.this, v));
                build();
            } });
        }
        new AlertDialog.Builder(this)
                .setTitle("Android " + v.name + " · " + v.codename)
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { acts.get(w).run(); }
                }).show();
    }

    private boolean busy(Versions.Version v) {
        EmuSession s = EmuSession.current;
        if (s != null && s.running() && s.version == v) {
            toast("Power off Android " + v.name + " first");
            return true;
        }
        return false;
    }

    private void start(final Versions.Version v) {
        final EmuSession s = EmuSession.current;
        if (s != null && s.running()) {
            if (s.version == v) { startActivity(new Intent(this, EmulatorActivity.class)); return; }
            new AlertDialog.Builder(this).setMessage("Android " + s.version.name + " is still running. Power it off first?")
                    .setPositiveButton("Power off", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { s.powerOff(); }
                    }).setNegativeButton("Cancel", null).show();
            return;
        }
        try {
            EmuSession.start(this, v, prefs.getInt("sd", 256));
            Intent svc = new Intent(this, EmuService.class);
            // A plain start, not startForegroundService(): the app is on screen, so this is allowed, and
            // Android cannot kill the app if the emulator stops before the service gets going.
            startService(svc);
            startActivity(new Intent(this, EmulatorActivity.class));
        } catch (Exception e) {
            new AlertDialog.Builder(this).setTitle("Could not start").setMessage(String.valueOf(e)).setPositiveButton("OK", null).show();
        }
    }

    // ---------------------------------------------------------------- getting images

    /** Tries each source in turn until one works, and says what went wrong with each that did not. */
    private void download(final Versions.Version v) {
        run(v, "Downloading Android " + v.name, new Job() {
            @Override public String go(final ImageStore.Progress p) throws Exception {
                StringBuilder errors = new StringBuilder();
                for (final Versions.Source src : v.sources) {
                    if (p.cancelled()) throw new java.io.IOException("Cancelled");
                    p.update("Connecting to " + src.label, 0, -1);
                    try {
                        java.util.List<String> urls = new java.util.ArrayList<>();
                        if (src.url.startsWith("wayback:")) {
                            p.update("Looking for a saved copy at the Internet Archive", 0, -1);
                            urls.add(ImageStore.wayback(src.url.substring(8)));
                        } else if (src.url.startsWith("iasearch:")) {
                            p.update("Searching the Internet Archive's uploads", 0, -1);
                            urls.addAll(ImageStore.archiveItems(src.url.substring(9)));
                        } else urls.add(src.url);
                        Exception last = null;
                        for (int n = 0; n < urls.size() && n < 4; n++) {
                            if (p.cancelled()) throw new java.io.IOException("Cancelled");
                            long[] total = {-1};
                            try {
                                InputStream in = ImageStore.open(urls.get(n), total);
                                try {
                                    ImageStore.Progress named = new ImageStore.Progress() {
                                        @Override public void update(String what, long done, long t) { p.update(src.label + "\n" + what, done, t); }
                                        @Override public boolean cancelled() { return p.cancelled(); }
                                    };
                                    return ImageStore.installFromZip(MainActivity.this, v, in, total[0], src.dirs, named);
                                } finally { try { in.close(); } catch (Exception ignored) {} }
                            } catch (Exception e) {
                                if (p.cancelled()) throw e;
                                last = e;
                            }
                        }
                        throw last;
                    } catch (Exception e) {
                        if (p.cancelled()) throw e;
                        errors.append("• ").append(src.label).append(": ").append(e.getMessage() != null ? e.getMessage() : e.toString()).append("\n");
                    }
                }
                throw new java.io.IOException("No source worked.\n\n" + errors);
            }
        });
    }

    private void pickZip(Versions.Version v) {
        importFor = v;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, PICK_ZIP);
    }

    // ---------------------------------------------------------------- music on the SD card

    private static final int PICK_MUSIC = 12, PICK_APK = 13;
    private Versions.Version musicFor, apkFor;

    private boolean cardFree(Versions.Version v) {
        EmuSession s = EmuSession.current;
        if (s != null && s.running() && s.version == v) {
            new AlertDialog.Builder(this).setMessage("Power off Android " + v.name
                    + " first. Its SD card can only be changed while it is off; the songs appear in Music at the next start.")
                    .setPositiveButton("OK", null).show();
            return false;
        }
        return true;
    }

    private void pickMusic(Versions.Version v) {
        if (!cardFree(v)) return;
        musicFor = v;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/mpeg", "audio/mp3", "audio/x-wav", "audio/wav", "audio/midi", "audio/ogg", "audio/*"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, PICK_MUSIC);
    }

    private void addMusic(final Versions.Version v, final java.util.List<Uri> uris) {
        run(v, "Copying music to the SD card", new Job() {
            @Override public String go(ImageStore.Progress p) throws Exception {
                java.io.File card = ImageStore.sdCard(MainActivity.this, v);
                if (!card.isFile()) SdCard.create(card, prefs.getInt("sd", 256));
                StringBuilder done = new StringBuilder();
                FatDisk d = new FatDisk(card);
                try {
                    int music = d.folder("Music");
                    int k = 0;
                    for (Uri u : uris) {
                        if (p.cancelled()) throw new java.io.IOException("Cancelled");
                        String name = "song.mp3";
                        long size = -1;
                        Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null);
                        if (c != null) {
                            if (c.moveToFirst()) {
                                if (!c.isNull(0)) name = c.getString(0);
                                if (!c.isNull(1)) size = c.getLong(1);
                            }
                            c.close();
                        }
                        k++;
                        p.update("Copying " + name + " (" + k + " of " + uris.size() + ")", 0, -1);
                        if (size < 0) throw new java.io.IOException("Android did not say how big " + name + " is.");
                        InputStream in = getContentResolver().openInputStream(u);
                        try { d.add(music, name, in, size); } finally { in.close(); }
                        done.append("• ").append(FatDisk.cleanName(name)).append('\n');
                    }
                } finally { d.close(); }
                return "Copied to the SD card's Music folder:\n\n" + done
                        + "\nOpen Music in Android " + v.name + " after it starts. Sound comes from your phone's speaker.";
            }
        });
    }

    private void pickApk(Versions.Version v) {
        if (!cardFree(v)) return;
        apkFor = v;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/vnd.android.package-archive", "application/octet-stream"});
        startActivityForResult(i, PICK_APK);
    }

    /** Copies an app onto the SD card's Download folder; it is installed from the Terminal. */
    private void addApk(final Versions.Version v, final Uri u) {
        run(v, "Copying the app to the SD card", new Job() {
            @Override public String go(ImageStore.Progress p) throws Exception {
                java.io.File card = ImageStore.sdCard(MainActivity.this, v);
                if (!card.isFile()) SdCard.create(card, prefs.getInt("sd", 256));
                String name = "app.apk";
                long size = -1;
                Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null);
                if (c != null) {
                    if (c.moveToFirst()) {
                        if (!c.isNull(0)) name = c.getString(0);
                        if (!c.isNull(1)) size = c.getLong(1);
                    }
                    c.close();
                }
                if (size < 0) throw new java.io.IOException("Android did not say how big " + name + " is.");
                if (!name.toLowerCase(java.util.Locale.US).endsWith(".apk")) name = name + ".apk";
                name = FatDisk.cleanName(name).replace(' ', '_');
                p.update("Copying " + name, 0, -1);
                FatDisk d = new FatDisk(card);
                try {
                    int dl = d.folder("Download");
                    InputStream in = getContentResolver().openInputStream(u);
                    try { d.add(dl, name, in, size); } finally { in.close(); }
                } finally { d.close(); }
                return "Copied " + name + " to the SD card's Download folder.\n\n"
                        + "To install it: start Android " + v.name + ", wait for the home screen, open Terminal from this app's menu and type:\n\n"
                        + "pm install -r /sdcard/Download/" + name + "\n\n"
                        + "It says Success when done, and the app appears with the others. "
                        + "Old versions only run apps made for them: an app for Android 4.0 needs 4.0.";
            }
        });
    }

    private void musicList(final Versions.Version v) {
        if (!cardFree(v)) return;
        java.io.File card = ImageStore.sdCard(this, v);
        final java.util.List<FatDisk.Entry> songs = new java.util.ArrayList<FatDisk.Entry>();
        long free = 0;
        if (card.isFile()) {
            try {
                FatDisk d = new FatDisk(card);
                try {
                    for (FatDisk.Entry e : d.list(d.folder("Music"))) if (!e.dir) songs.add(e);
                    free = d.freeBytes();
                } finally { d.close(); }
            } catch (Exception e) {
                toast("Could not read the SD card: " + e.getMessage());
                return;
            }
        }
        if (songs.isEmpty()) {
            toast("No music on Android " + v.name + "'s SD card yet");
            return;
        }
        String[] names = new String[songs.size()];
        for (int i = 0; i < names.length; i++) names[i] = songs.get(i).name + "  ·  " + (songs.get(i).size * 10 / 1048576) / 10.0 + " MB";
        final boolean[] pick = new boolean[names.length];
        new AlertDialog.Builder(this)
                .setTitle("Music · " + (free >> 20) + " MB free")
                .setMultiChoiceItems(names, pick, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int w, boolean on) { pick[w] = on; }
                })
                .setPositiveButton("Remove selected", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) {
                        try {
                            FatDisk d = new FatDisk(ImageStore.sdCard(MainActivity.this, v));
                            int n = 0;
                            try {
                                for (FatDisk.Entry e : d.list(d.folder("Music")))
                                    for (int i = 0; i < pick.length; i++)
                                        if (pick[i] && !e.dir && e.name.equals(songs.get(i).name)) { d.remove(e); n++; }
                            } finally { d.close(); }
                            toast(n == 1 ? "Removed 1 song" : "Removed " + n + " songs");
                        } catch (Exception e) {
                            toast("Could not change the SD card: " + e.getMessage());
                        }
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_MUSIC) {
            if (res != RESULT_OK || data == null || musicFor == null) return;
            java.util.List<Uri> uris = new java.util.ArrayList<Uri>();
            if (data.getClipData() != null)
                for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            else if (data.getData() != null) uris.add(data.getData());
            if (!uris.isEmpty()) addMusic(musicFor, uris);
            return;
        }
        if (req == PICK_APK) {
            if (res == RESULT_OK && data != null && data.getData() != null && apkFor != null) addApk(apkFor, data.getData());
            return;
        }
        if (req != PICK_ZIP || res != RESULT_OK || data == null || importFor == null) return;
        final Uri uri = data.getData();
        final Versions.Version v = importFor;
        run(v, "Importing", new Job() {
            @Override public String go(ImageStore.Progress p) throws Exception {
                long size = -1;
                Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null);
                if (c != null) { if (c.moveToFirst() && !c.isNull(0)) size = c.getLong(0); c.close(); }
                InputStream in = getContentResolver().openInputStream(uri);
                try {
                    String[] hints = v.sources.length > 0 ? v.sources[0].dirs : null;
                    return ImageStore.installFromZip(MainActivity.this, v, in, size, hints, p);
                } finally { in.close(); }
            }
        });
    }

    interface Job { String go(ImageStore.Progress p) throws Exception; }

    private void run(final Versions.Version v, String title, final Job job) {
        if (busy(v)) return;
        final ProgressDialog d = new ProgressDialog(this);
        d.setTitle(title);
        d.setMessage("Connecting…");
        d.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        d.setIndeterminate(true);
        d.setProgressNumberFormat("%1d / %2d MB");
        d.setCancelable(false);
        final boolean[] cancel = {false};
        d.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface di, int w) { cancel[0] = true; }
        });
        d.show();
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread() {
            long last;
            @Override public void run() {
                String msg;
                boolean good = false;
                try {
                    String dir = job.go(new ImageStore.Progress() {
                        @Override public void update(final String what, final long done, final long total) {
                            long now = System.currentTimeMillis();
                            if (now - last < 250) return;
                            last = now;
                            runOnUiThread(new Runnable() { @Override public void run() {
                                d.setMessage(what);
                                if (total > 0) {
                                    d.setIndeterminate(false);
                                    d.setMax((int) (total >> 20));
                                    d.setProgress((int) (done >> 20));
                                }
                            } });
                        }
                        @Override public boolean cancelled() { return cancel[0]; }
                    });
                    good = true;
                    msg = dir.startsWith("Copied") ? dir : "Android " + v.name + " is ready.\n\nImages taken from: " + dir;
                } catch (Exception e) {
                    msg = cancel[0] ? "Cancelled." : "That did not work:\n\n" + e.getMessage()
                            + "\n\nYou can also import a zip that holds kernel-qemu, ramdisk.img, system.img and userdata.img.";
                }
                final String m = msg;
                final boolean g = good;
                runOnUiThread(new Runnable() { @Override public void run() {
                    getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    try { d.dismiss(); } catch (Exception ignored) {}
                    build();
                    AlertDialog.Builder ab = new AlertDialog.Builder(MainActivity.this).setMessage(m).setPositiveButton("OK", null);
                    if (g) ab.setNegativeButton("Start", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface di, int w) { MainActivity.this.start(v); }
                    });
                    ab.show();
                } });
            }
        }.start();
    }

    // ---------------------------------------------------------------- look

    private void bar(String title, String note) {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF6A6B72, 0xFF2C2D32});
        g.setCornerRadius(dp(10));
        g.setStroke(1, Color.BLACK);
        b.setBackground(g);
        TextView t = text(title, 19, INK, true);
        t.setShadowLayer(1, 0, 1, Color.BLACK);
        b.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        b.addView(text(note, 11, 0xFFD7D9DE, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(22);
        lp.bottomMargin = dp(10);
        list.addView(b, lp);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(GROUND2);
        g.setCornerRadius(dp(14));
        g.setStroke(1, 0x17FFFFFF);
        c.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        c.setLayoutParams(lp);
        c.setClickable(true);
        return c;
    }

    private TextView pill(String label, boolean on, View.OnClickListener l) {
        TextView t = text(label, 14, on ? 0xFF111111 : INK, true);
        t.setPadding(dp(16), dp(9), dp(16), dp(9));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                on ? new int[]{0xFFC3E163, DROID, 0xFF6F8F16} : new int[]{0xFF55565D, 0xFF2B2C31});
        g.setCornerRadius(dp(30));
        g.setStroke(1, on ? 0xFFD9F08A : 0x33FFFFFF);
        t.setBackground(g);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(8), dp(8), dp(4));
        t.setLayoutParams(lp);
        return t;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private static String mb(long bytes) { return String.format(Locale.US, "%.0f MB", bytes / 1048576.0); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

}
