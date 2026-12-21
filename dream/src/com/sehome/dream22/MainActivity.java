package com.sehome.dream22;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dream '22: type a prompt, get a picture that looks like AI art from 2022.
 * The drawing comes from an online text-to-image model (Pollinations); the 2022 look is
 * applied on the phone by {@link Retro}.
 */
public class MainActivity extends Activity {
    static final int ACCENT = 0xFFB46BFF, ACCENT2 = 0xFFFF6BB5, INK = 0xFFEDE8FF, DIM = 0xFF9C93BF;
    private static final String[] EXAMPLES = {
            "an astronaut riding a horse on the moon, photograph",
            "a teddy bear skateboarding in times square",
            "an armchair in the shape of an avocado",
            "a castle made of clouds at sunset, fantasy art",
            "a corgi wearing a tiny wizard hat",
            "a cyberpunk city street at night in the rain",
            "a bowl of soup that is also a portal to another dimension",
            "a lighthouse on a cliff during a storm, oil painting",
            "a raccoon astronaut, studio portrait",
            "an ancient library inside a giant tree",
    };
    private static final int PERM_SAVE = 1;

    private float dp;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private EditText prompt;
    private final TextView[] styleViews = new TextView[4];
    private int style;
    private Button go, save, share, again;
    private TextView status;
    private ProgressBar spinner;
    private ImageView picture;
    private Bitmap result;
    private String resultPrompt;
    private long seed;
    private volatile boolean busy, cancelled;
    private Thread worker;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("dream22", MODE_PRIVATE);
        style = prefs.getInt("style", Retro.MINI);
        buildUi();
    }

    @Override
    protected void onDestroy() {
        cancelled = true;
        super.onDestroy();
    }

    // ---- interface ---------------------------------------------------------------------
    private int px(float v) { return Math.round(v * dp); }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(r * dp);
        return g;
    }

    private Button button(String s, boolean main) {
        Button bt = new Button(this);
        bt.setText(s); bt.setAllCaps(false);
        bt.setTextSize(TypedValue.COMPLEX_UNIT_SP, main ? 17 : 14);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        bt.setTextColor(main ? Color.WHITE : INK);
        if (main) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF7B4DFF, 0xFFC04DFF, 0xFFFF4D9E});
            g.setCornerRadius(14 * dp);
            bt.setBackground(g);
        } else bt.setBackground(round(0x26FFFFFF, 12));
        bt.setPadding(px(14), px(10), px(14), px(10));
        return bt;
    }

    private LinearLayout.LayoutParams lp(int w, int h, float weight, int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h, weight);
        l.topMargin = px(top);
        return l;
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF140E2A, 0xFF0B0818}));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(px(18), px(22), px(18), px(24));
        sv.addView(root);

        TextView title = text("Dream '22", 32, Color.WHITE, true);
        root.addView(title);
        root.addView(text("Text to image, the way AI art looked in 2022", 14, DIM, false));

        prompt = new EditText(this);
        prompt.setHint("Describe a picture…");
        prompt.setHintTextColor(0xFF6E668F);
        prompt.setTextColor(Color.WHITE);
        prompt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        prompt.setMinLines(2);
        prompt.setGravity(Gravity.TOP);
        prompt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        prompt.setImeOptions(EditorInfo.IME_ACTION_GO);
        prompt.setBackground(round(0x1FFFFFFF, 14));
        prompt.setPadding(px(14), px(12), px(14), px(12));
        prompt.setText(prefs.getString("prompt", ""));
        root.addView(prompt, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 18));

        LinearLayout row = new LinearLayout(this);
        Button surprise = button("Surprise me", false);
        surprise.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { prompt.setText(EXAMPLES[new Random().nextInt(EXAMPLES.length)]); prompt.setSelection(prompt.length()); }
        });
        Button key = button("API key", false);
        key.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { askKey(); } });
        row.addView(surprise, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0));
        LinearLayout.LayoutParams kl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0);
        kl.leftMargin = px(8);
        row.addView(key, kl);
        root.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10));

        TextView sl = text("STYLE", 12, DIM, true);
        sl.setLetterSpacing(0.12f);
        root.addView(sl, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 18));
        for (int r = 0; r < 2; r++) {
            LinearLayout line = new LinearLayout(this);
            for (int c = 0; c < 2; c++) {
                final int k = r * 2 + c;
                TextView t = text("", 14, Color.WHITE, false);
                t.setText(android.text.Html.fromHtml("<b>" + Retro.NAMES[k] + "</b><br><small>" + Retro.ABOUT[k] + "</small>"));
                t.setPadding(px(12), px(10), px(12), px(10));
                t.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { style = k; prefs.edit().putInt("style", k).apply(); refreshStyles(); }
                });
                LinearLayout.LayoutParams l = lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1, 0);
                if (c == 1) l.leftMargin = px(8);
                line.addView(t, l);
                styleViews[k] = t;
            }
            root.addView(line, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8));
        }
        refreshStyles();

        go = button("Generate", true);
        go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (busy) cancel(); else generate(true); } });
        root.addView(go, lp(ViewGroup.LayoutParams.MATCH_PARENT, px(54), 0, 18));
        prompt.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int id, android.view.KeyEvent e) {
                if (id == EditorInfo.IME_ACTION_GO) { generate(true); return true; }
                return false;
            }
        });

        LinearLayout st = new LinearLayout(this);
        st.setGravity(Gravity.CENTER_VERTICAL);
        spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        spinner.setVisibility(View.GONE);
        st.addView(spinner, new LinearLayout.LayoutParams(px(18), px(18)));
        status = text("", 14, DIM, false);
        status.setPadding(px(8), 0, 0, 0);
        st.addView(status);
        root.addView(st, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12));

        picture = new ImageView(this) {
            @Override protected void onMeasure(int ws, int hs) { int w = MeasureSpec.getSize(ws); setMeasuredDimension(w, w); }
        };
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setBackground(round(0x14FFFFFF, 16));
        picture.setClipToOutline(true);
        root.addView(picture, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10));

        LinearLayout acts = new LinearLayout(this);
        save = button("Save", false); share = button("Share", false); again = button("Again", false);
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveResult(false); } });
        share.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveResult(true); } });
        again.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { generate(true); } });
        Button[] bs = {save, share, again};
        for (int i = 0; i < 3; i++) {
            LinearLayout.LayoutParams l = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0);
            if (i > 0) l.leftMargin = px(8);
            acts.addView(bs[i], l);
            bs[i].setEnabled(false); bs[i].setAlpha(0.4f);
        }
        root.addView(acts, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10));

        TextView note = text("Pictures are drawn online by Pollinations (pollinations.ai), which receives your prompt, "
                + "then made to look like 2022 on this phone. Without an API key the free service allows one picture "
                + "every 45 seconds; Dream '22 waits and tries again by itself.", 12, 0xFF746C96, false);
        note.setLineSpacing(0, 1.15f);
        root.addView(note, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 16));
        setContentView(sv);
        showIdle();
    }

    private void refreshStyles() {
        for (int i = 0; i < 4; i++) {
            GradientDrawable g = round(i == style ? 0x33B46BFF : 0x14FFFFFF, 12);
            if (i == style) g.setStroke(px(2), ACCENT);
            styleViews[i].setBackground(g);
            styleViews[i].setTextColor(i == style ? Color.WHITE : 0xFFBDB4DC);
        }
    }

    private void showIdle() {
        spinner.setVisibility(View.GONE);
        go.setText("Generate");
        if (result == null) status.setText("Type a prompt, pick a style, and tap Generate.");
    }

    private void setActions(boolean on) {
        Button[] bs = {save, share, again};
        for (Button b : bs) { b.setEnabled(on); b.setAlpha(on ? 1f : 0.4f); }
    }

    private void say(final String s) {
        ui.post(new Runnable() { public void run() { status.setText(s); } });
    }

    private void askKey() {
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint("Paste your Pollinations API key");
        e.setText(prefs.getString("key", ""));
        LinearLayout box = new LinearLayout(this);
        box.setPadding(px(20), px(8), px(20), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("API key (optional)")
                .setMessage("Without a key you get one free picture every 45 seconds. A key from enter.pollinations.ai lifts that limit. It is kept only on this phone.")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { prefs.edit().putString("key", e.getText().toString().trim()).apply(); }
                })
                .setNeutralButton("Remove", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { prefs.edit().remove("key").apply(); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---- generating ------------------------------------------------------------------------
    private void cancel() {
        cancelled = true;
        if (worker != null) worker.interrupt();
        status.setText("Stopped.");
    }

    private void generate(boolean newSeed) {
        if (busy) return;
        final String text = prompt.getText().toString().trim();
        if (text.length() == 0) { Toast.makeText(this, "Type a prompt first", Toast.LENGTH_SHORT).show(); return; }
        prefs.edit().putString("prompt", text).apply();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(prompt.getWindowToken(), 0);
        if (newSeed || seed == 0) seed = 1 + new Random().nextInt(999999);
        final int st = style;
        final long sd = seed;
        final String key = prefs.getString("key", "");
        busy = true; cancelled = false;
        go.setText("Stop");
        spinner.setVisibility(View.VISIBLE);
        setActions(false);
        status.setText("Dreaming…");
        worker = new Thread("dream") {
            public void run() {
                String err = null;
                Bitmap out = null;
                try {
                    Retro.Img src = fetch(text + Retro.SUFFIX[st], Retro.requestSize(st), sd, key);
                    if (cancelled) return;
                    say("Making it look like 2022…");
                    Retro.Img im = Retro.apply(st, src, sd, JPEG, null);
                    out = Bitmap.createBitmap(im.p, im.w, im.h, Bitmap.Config.ARGB_8888);
                } catch (InterruptedException e) {
                    return;
                } catch (Exception e) {
                    err = e.getMessage() != null ? e.getMessage() : e.toString();
                } catch (OutOfMemoryError e) {
                    err = "Not enough memory for that picture.";
                } finally {
                    final Bitmap fin = out;
                    final String fe = err;
                    ui.post(new Runnable() {
                        public void run() {
                            busy = false;
                            showIdle();
                            if (fin != null) {
                                result = fin; resultPrompt = text;
                                picture.setImageBitmap(fin);
                                setActions(true);
                                status.setText(Retro.NAMES[st] + " · seed " + sd);
                            } else if (fe != null) {
                                status.setText(fe);
                                setActions(result != null);
                            } else {
                                setActions(result != null);
                            }
                        }
                    });
                }
            }
        };
        worker.start();
    }

    private static final Pattern RETRY = Pattern.compile("[Rr]etry after (\\d+)");

    /** Downloads the picture, waiting out the free service's limit when it asks. */
    private Retro.Img fetch(String text, int size, long sd, String key) throws IOException, InterruptedException {
        String url = "https://image.pollinations.ai/prompt/" + URLEncoder.encode(text, "UTF-8").replace("+", "%20")
                + "?width=" + size + "&height=" + (size + size / 8) + "&seed=" + sd + "&nologo=true&private=true";
        for (int attempt = 0; attempt < 12; attempt++) {
            if (cancelled) throw new InterruptedException();
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(180000);
            c.setRequestProperty("User-Agent", "Dream22/1.0 (Android)");
            if (key.length() > 0) c.setRequestProperty("Authorization", "Bearer " + key);
            try {
                say(attempt == 0 ? "Dreaming… (usually 10–40 seconds)" : "Dreaming…");
                int code;
                try { code = c.getResponseCode(); }
                catch (IOException e) { throw new IOException("Couldn't reach the drawing service. Check the internet connection."); }
                if (code == 200) {
                    InputStream in = c.getInputStream();
                    Bitmap b;
                    try { b = BitmapFactory.decodeStream(in); } finally { in.close(); }
                    if (b == null) throw new IOException("The drawing service sent something that isn't a picture.");
                    // Keep the top square: that drops the service's mark in the bottom corner.
                    int n = Math.min(b.getWidth(), b.getHeight());
                    int[] p = new int[n * n];
                    b.getPixels(p, 0, n, (b.getWidth() - n) / 2, 0, n, n);
                    b.recycle();
                    return new Retro.Img(n, n, p);
                }
                String body = read(c.getErrorStream());
                if (code == 402 || code == 429) {
                    Matcher m = RETRY.matcher(body);
                    int wait = m.find() ? Integer.parseInt(m.group(1)) + 1 : 45;
                    for (int s = wait; s > 0; s--) {
                        if (cancelled) throw new InterruptedException();
                        say("The free service allows one picture every 45 seconds. Trying again in " + s + " s…");
                        Thread.sleep(1000);
                    }
                    continue;
                }
                if (code == 401 || code == 403) throw new IOException("The drawing service refused the API key (" + code + "). Check it, or remove it.");
                throw new IOException("The drawing service had a problem (" + code + "). Try again in a moment.");
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("The drawing service is busy. Try again in a minute.");
    }

    private static String read(InputStream in) {
        if (in == null) return "";
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 65536) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (IOException e) {
            return "";
        }
    }

    /** JPEG compression through Android's own encoder. */
    static final Retro.Jpeg JPEG = new Retro.Jpeg() {
        public Retro.Img roundTrip(Retro.Img im, int quality) {
            Bitmap b = Bitmap.createBitmap(im.p, im.w, im.h, Bitmap.Config.ARGB_8888);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, quality, bo);
            b.recycle();
            byte[] data = bo.toByteArray();
            Bitmap d = BitmapFactory.decodeByteArray(data, 0, data.length);
            Retro.Img o = new Retro.Img(im.w, im.h);
            d.getPixels(o.p, 0, im.w, 0, 0, im.w, im.h);
            d.recycle();
            return o;
        }
    };

    // ---- saving and sharing ---------------------------------------------------------------
    private boolean pendingShare;

    private void saveResult(boolean thenShare) {
        if (result == null) return;
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingShare = thenShare;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, PERM_SAVE);
            return;
        }
        Uri u = store();
        if (u == null) return;
        if (thenShare) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("image/jpeg");
            i.putExtra(Intent.EXTRA_STREAM, u);
            if (resultPrompt != null) i.putExtra(Intent.EXTRA_TEXT, resultPrompt);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Share picture"));
        } else {
            Toast.makeText(this, "Saved to Pictures/Dream22", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == PERM_SAVE && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) saveResult(pendingShare);
        else if (code == PERM_SAVE) Toast.makeText(this, "Can't save without storage permission", Toast.LENGTH_SHORT).show();
    }

    private Uri store() {
        String name = "dream22_" + System.currentTimeMillis() + ".jpg";
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        if (resultPrompt != null) v.put(MediaStore.Images.Media.DESCRIPTION, resultPrompt);
        Uri u = null;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Dream22");
                u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (u == null) throw new IOException("no storage");
                OutputStream o = getContentResolver().openOutputStream(u);
                try { result.compress(Bitmap.CompressFormat.JPEG, 92, o); } finally { o.close(); }
            } else {
                // Older Android: write the file ourselves, then tell the gallery about it.
                java.io.File dir = new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "Dream22");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("can't make " + dir);
                java.io.File f = new java.io.File(dir, name);
                OutputStream o = new java.io.FileOutputStream(f);
                try { result.compress(Bitmap.CompressFormat.JPEG, 92, o); } finally { o.close(); }
                v.put(MediaStore.Images.Media.DATA, f.getAbsolutePath());
                u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (u == null) u = Uri.fromFile(f);
            }
            return u;
        } catch (Exception e) {
            if (u != null && Build.VERSION.SDK_INT >= 29) try { getContentResolver().delete(u, null, null); } catch (Exception ignored) {}
            Toast.makeText(this, "Couldn't save: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return null;
        }
    }
}
