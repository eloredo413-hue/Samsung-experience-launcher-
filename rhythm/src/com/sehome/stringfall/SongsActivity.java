package com.sehome.stringfall;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** The song list: every MP3 on the phone, with your best grade for each. */
public class SongsActivity extends Activity {
    static final int[] LANE_COLORS = {0xFF14E0C0, 0xFF2F7BFF, 0xFFA64DFF, 0xFFFF3D8B, 0xFFFFA21F};
    private static final int PICK = 1, PERM = 2;

    static final class Song {
        String title, artist, uri;
        long size, duration;
        String key() { return Store.key(uri, size); }
    }

    private final List<Song> songs = new ArrayList<Song>();
    private ListView list;
    private TextView empty, status;
    private final TextView[] diffTabs = new TextView[3];
    private Adapter adapter;
    private float dp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        buildUi();
        Uri open = getIntent() != null ? getIntent().getData() : null;
        if (open != null && b == null) play(songFromUri(open));
        if (needPermission()) requestStorage(); else load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) adapter.notifyDataSetChanged(); // new best grades
    }

    // ---- interface ------------------------------------------------------------
    private int px(float v) { return Math.round(v * dp); }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(radius * dp);
        return g;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setShadowLayer(2 * dp, 0, 1.5f * dp, 0xFF000000);
        return t;
    }

    private Button button(String s, boolean main) {
        Button bt = new Button(this);
        bt.setText(s); bt.setTextColor(Color.WHITE); bt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        bt.setTypeface(Skin.ROCK);
        bt.setShadowLayer(2 * dp, 0, 1.5f * dp, 0xFF000000);
        bt.setBackgroundDrawable(main ? new Skin.Gel(0xFFFFB040, 0xFFC8300C, 10 * dp) : new Skin.Gel(0xFF6A6C74, 0xFF26272C, 10 * dp));
        bt.setPadding(px(14), px(8), px(14), px(8));
        bt.setMinHeight(px(40)); bt.setMinimumHeight(px(40));
        return bt;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundDrawable(new Skin.Stage(dp));
        root.setPadding(px(16), px(18), px(16), 0);

        root.addView(new Skin.Logo(this));
        TextView tag = text("Rock along to your own MP3s. Notes are made from the music itself.", 14, 0xFFF0D8B8, false);
        tag.setPadding(0, px(2), 0, px(12));
        root.addView(tag);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int d = i;
            TextView t = text(Chart.NAMES[i].toUpperCase(Locale.US), 15, Color.WHITE, true);
            t.setTypeface(Skin.ROCK);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, px(10), 0, px(13));
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { Store.set(SongsActivity.this, "diff", d); refreshTabs(); adapter.notifyDataSetChanged(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.setMargins(i == 0 ? 0 : px(4), 0, i == 2 ? 0 : px(4), 0);
            tabs.addView(t, lp);
            diffTabs[i] = t;
        }
        root.addView(tabs);
        refreshTabs();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, px(10), 0, px(6));
        Button open = button("Open MP3…", true);
        open.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pickFile(); } });
        Button settings = button("Settings", false);
        settings.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showSettings(); } });
        Button refresh = button("Refresh", false);
        refresh.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (needPermission()) requestStorage(); else load(); }
        });
        Button[] bs = {open, settings, refresh};
        for (Button bt : bs) {
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.setMargins(0, 0, px(8), 0);
            row.addView(bt, blp);
        }
        root.addView(row);

        status = text("", 12, 0xFFD8C4A8, false);
        status.setPadding(0, px(2), 0, px(4));
        root.addView(status);

        list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) { play(songs.get(pos)); }
        });
        empty = text("", 15, 0xFFF0E0C8, false);
        empty.setPadding(px(4), px(24), px(4), px(24));
        empty.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        root.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(list, llp);
        setContentView(root);
    }

    private void refreshTabs() {
        int d = Store.difficulty(this);
        int[] col = {0xFF22C060, 0xFFFF9A1A, 0xFFE02A2A};
        for (int i = 0; i < 3; i++) {
            diffTabs[i].setBackgroundDrawable(i == d ? new Skin.Gel(Skin.lighter(col[i]), Skin.darker(col[i]), 10 * dp) : new Skin.Gel(0xFF4A4C54, 0xFF1C1D22, 10 * dp));
            diffTabs[i].setTextColor(i == d ? Color.WHITE : 0xFFB0B0B8);
        }
    }

    static String clock(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return songs.size(); }
        public Object getItem(int i) { return songs.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                LinearLayout row = new LinearLayout(SongsActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(px(16), px(13), px(18), px(15));
                LinearLayout col = new LinearLayout(SongsActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                h = new Holder();
                h.title = text("", 17, Color.WHITE, true);
                h.title.setSingleLine(true);
                h.title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.sub = text("", 13, 0xFFD8C4A8, false);
                h.sub.setSingleLine(true);
                h.sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(h.title); col.addView(h.sub);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                h.grade = text("", 24, Color.WHITE, true);
                h.grade.setTypeface(Skin.ROCK);
                h.grade.setGravity(Gravity.CENTER);
                h.grade.setMinWidth(px(44));
                row.addView(h.grade);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                row.setLayoutParams(new ListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                row.setTag(h);
                v = row;
            } else h = (Holder) v.getTag();
            Song s = songs.get(i);
            h.title.setText(s.title);
            String sub = (s.artist != null ? s.artist + "  ·  " : "") + (s.duration > 0 ? clock(s.duration) : "");
            h.sub.setText(sub);
            int[] best = Store.best(SongsActivity.this, s.key(), Store.difficulty(SongsActivity.this));
            if (best != null) { h.grade.setText(Store.GRADES[best[1]]); h.grade.setTextColor(Store.GRADE_COLORS[best[1]]); }
            else { h.grade.setText("–"); h.grade.setTextColor(0x66FFFFFF); }
            if (!(v.getBackground() instanceof Skin.Plate)) v.setBackgroundDrawable(new Skin.Plate(dp));
            return v;
        }
    }
    private static final class Holder { TextView title, sub, grade; }

    // ---- finding songs ----------------------------------------------------------
    private boolean needPermission() {
        return Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED;
    }

    private void requestStorage() {
        if (Build.VERSION.SDK_INT >= 23) requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, PERM);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        load(); // without the permission the list stays empty; Open MP3… still works
    }

    private void load() {
        status.setText("Looking for MP3s…");
        new Thread() {
            public void run() {
                final List<Song> found = find(SongsActivity.this);
                runOnUiThread(new Runnable() {
                    public void run() {
                        songs.clear(); songs.addAll(found);
                        adapter.notifyDataSetChanged();
                        status.setText(found.isEmpty() ? "" : found.size() + (found.size() == 1 ? " song" : " songs") + ". Tap one to play.");
                        empty.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
                        empty.setText(needPermission()
                                ? "Stringfall needs permission to read your music. Tap Refresh to ask again, or use Open MP3… to pick one file."
                                : "No MP3s found yet.\n\nCopy some MP3 files into the Music folder of your phone or SD card, then tap Refresh. "
                                + "In Early Android, use Add music (MP3) while Android 4.0 is off.\n\nYou can also tap Open MP3… to pick a file.");
                    }
                });
            }
        }.start();
    }

    static List<Song> find(Context c) {
        List<Song> out = new ArrayList<Song>();
        HashSet<String> paths = new HashSet<String>();
        String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.MIME_TYPE};
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, null, null, null);
            if (cur != null) while (cur.moveToNext()) {
                String path = cur.getString(4), mime = cur.getString(6);
                boolean mp3 = "audio/mpeg".equals(mime) || "audio/mp3".equals(mime)
                        || (path != null && path.toLowerCase(Locale.US).endsWith(".mp3"));
                if (!mp3) continue;
                Song s = new Song();
                s.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cur.getLong(0)).toString();
                s.title = cur.getString(1);
                s.artist = cur.getString(2);
                if (s.artist != null && s.artist.startsWith("<")) s.artist = null; // <unknown>
                s.duration = cur.getLong(3); s.size = cur.getLong(5);
                if (s.title == null || s.title.length() == 0) s.title = path != null ? new File(path).getName() : "Untitled";
                if (path != null) paths.add(new File(path).getAbsolutePath().toLowerCase(Locale.US));
                out.add(s);
            }
        } catch (Exception ignored) {
        } finally { if (cur != null) cur.close(); }
        // Files the media scanner hasn't picked up yet.
        File root = Environment.getExternalStorageDirectory();
        String[] dirs = {"Music", "Download", "Downloads", ""}; // SD cards are FAT: names ignore case
        for (String d : dirs) scan(new File(root, d), d.length() == 0 ? 0 : 2, paths, out);
        Collections.sort(out, new Comparator<Song>() {
            public int compare(Song a, Song b) { return a.title.compareToIgnoreCase(b.title); }
        });
        return out;
    }

    private static void scan(File dir, int depth, HashSet<String> seen, List<Song> out) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { if (depth > 0 && !f.getName().startsWith(".")) scan(f, depth - 1, seen, out); continue; }
            String n = f.getName();
            if (!n.toLowerCase(Locale.US).endsWith(".mp3") || !seen.add(f.getAbsolutePath().toLowerCase(Locale.US))) continue;
            Song s = new Song();
            s.uri = Uri.fromFile(f).toString(); s.title = n.substring(0, n.length() - 4); s.size = f.length();
            out.add(s);
        }
    }

    private Song songFromUri(Uri u) {
        Song s = new Song();
        s.uri = u.toString();
        s.title = u.getLastPathSegment() != null ? u.getLastPathSegment() : "Song";
        if ("file".equals(u.getScheme())) {
            File f = new File(u.getPath());
            s.size = f.length();
            String n = f.getName();
            s.title = n.toLowerCase(Locale.US).endsWith(".mp3") ? n.substring(0, n.length() - 4) : n;
        } else {
            Cursor c = null;
            try {
                c = getContentResolver().query(u, null, null, null, null);
                if (c != null && c.moveToFirst()) {
                    int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME), si = c.getColumnIndex(OpenableColumns.SIZE);
                    int ti = c.getColumnIndex(MediaStore.Audio.Media.TITLE), ai = c.getColumnIndex(MediaStore.Audio.Media.ARTIST);
                    if (ti >= 0 && c.getString(ti) != null) s.title = c.getString(ti);
                    else if (ni >= 0 && c.getString(ni) != null) {
                        String n = c.getString(ni);
                        s.title = n.toLowerCase(Locale.US).endsWith(".mp3") ? n.substring(0, n.length() - 4) : n;
                    }
                    if (ai >= 0) s.artist = c.getString(ai);
                    if (s.artist != null && s.artist.startsWith("<")) s.artist = null;
                    if (si >= 0) s.size = c.getLong(si);
                }
            } catch (Exception ignored) {
            } finally { if (c != null) c.close(); }
        }
        return s;
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("audio/mpeg");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(Intent.createChooser(i, "Pick an MP3"), PICK); }
        catch (Exception e) {
            i.setType("audio/*");
            try { startActivityForResult(i, PICK); } catch (Exception e2) { status.setText("No app here can pick files. Put MP3s in the Music folder instead."); }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == PICK && res == RESULT_OK && data != null && data.getData() != null) play(songFromUri(data.getData()));
    }

    private void play(Song s) {
        Intent i = new Intent(this, GameActivity.class);
        i.putExtra("uri", s.uri); i.putExtra("title", s.title); i.putExtra("artist", s.artist);
        i.putExtra("key", s.key()); i.putExtra("diff", Store.difficulty(this));
        startActivity(i);
    }

    // ---- settings ------------------------------------------------------------------
    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(20), px(12), px(20), px(4));
        final TextView sl = text("", 15, Color.WHITE, false);
        final SeekBar speed = new SeekBar(this);
        speed.setMax(4); speed.setProgress(Store.speed(this) - 1);
        final TextView dl = text("", 15, Color.WHITE, false);
        final SeekBar delay = new SeekBar(this);
        delay.setMax(60); delay.setProgress(Store.delay(this) / 10 + 30);
        final TextView hint = text("Raise the delay if notes reach the line before you hear them; lower it if you hear them first. Wireless headphones usually need 150–250 ms.", 12, 0xFFB0A8D0, false);
        SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                sl.setText("Note speed: " + new String[]{"slow", "relaxed", "normal", "quick", "fast"}[speed.getProgress()]);
                int ms = (delay.getProgress() - 30) * 10;
                dl.setText("Audio delay: " + (ms > 0 ? "+" : "") + ms + " ms");
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        };
        speed.setOnSeekBarChangeListener(l); delay.setOnSeekBarChangeListener(l);
        l.onProgressChanged(speed, 0, false);
        box.addView(sl); box.addView(speed);
        View gap = new View(this); box.addView(gap, new LinearLayout.LayoutParams(1, px(14)));
        box.addView(dl); box.addView(delay); box.addView(hint);
        new AlertDialog.Builder(this)
                .setTitle("Settings")
                .setView(box)
                .setPositiveButton("Done", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Store.set(SongsActivity.this, "speed", speed.getProgress() + 1);
                        Store.set(SongsActivity.this, "delay", (delay.getProgress() - 30) * 10);
                    }
                })
                .setNeutralButton("Forget analysed songs", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { Store.clearCache(SongsActivity.this); status.setText("Songs will be listened to again next time."); }
                })
                .show();
    }
}
