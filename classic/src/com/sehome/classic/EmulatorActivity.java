package com.sehome.classic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Shows the running Android in its phone. Leaving keeps it running; Power off stops it. */
public class EmulatorActivity extends Activity implements Choreographer.FrameCallback, PhoneView.Listener,
        ShellWatch.Listener {
    private static final int ASK_CAMERA = 7;
    private CameraFeed feed;
    private boolean askedCamera;
    private PhoneView view;
    private EmuSession session;
    private boolean resumed, exitShown;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        session = EmuSession.current;
        if (session == null) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        int style = getSharedPreferences("prefs", MODE_PRIVATE).getInt("style", PhoneView.STYLE_SKIN);
        // Honeycomb is a landscape tablet
        if (session.version.phone == Versions.PHONE_TABLET)
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        if (PhoneView.images == null) {
            final android.content.res.AssetManager am = getAssets();
            final java.util.HashMap<String, Bitmap> cache = new java.util.HashMap<String, Bitmap>();
            PhoneView.images = new PhoneView.Images() {
                @Override public Bitmap load(String name) {
                    if (cache.containsKey(name)) return cache.get(name);
                    Bitmap b = null;
                    try {
                        java.io.InputStream in = am.open("skin/" + name);
                        try { b = android.graphics.BitmapFactory.decodeStream(in); } finally { in.close(); }
                    } catch (Exception ignored) {}
                    cache.put(name, b);
                    return b;
                }
            };
        }
        view = new PhoneView(this, session, style);
        view.setListener(this);
        setContentView(view);
        setTitle(session.version.name);
        EmuSession.onExit = new Runnable() {
            @Override public void run() {
                runOnUiThread(new Runnable() { @Override public void run() { onEmulatorExit(); } });
            }
        };
        if (!session.running()) onEmulatorExit();
        ShellWatch.listener = this;
    }

    // ---------------------------------------------------------------- camera

    /** The old Camera app started or stopped its preview (or came back from a photo). */
    @Override public void onPreview(final boolean on) {
        runOnUiThread(new Runnable() { @Override public void run() {
            logPreview = on;
            if (on) cameraOn(); else if (!patternPreview) cameraOff();
        } });
    }

    /** The stand-in camera's pattern is on screen: the camera is in use even if the log said nothing. */
    @Override public void onTestPattern(boolean visible) {
        patternPreview = visible;
        if (visible) cameraOn(); else if (!logPreview) cameraOff();
    }

    // what says the old Camera app is previewing: its log (ShellWatch) and its pattern on screen
    private boolean logPreview, patternPreview;

    private boolean wantCamera() {
        return patternPreview || (session != null && session.watch.previewOn());
    }

    @Override public void onShutter() {
        final CameraFeed f = feed;
        if (f == null) return;
        final String look = CameraFeed.lookFor(session.version).name;
        f.takePicture(session.version.id, new CameraFeed.Done() {
            @Override public void saved(String name, Exception e) {
                final String m = e == null ? "Photo saved to Pictures/Early Android (" + look + ")"
                        : "Could not save the photo: " + e.getMessage();
                runOnUiThread(new Runnable() { @Override public void run() {
                    Toast.makeText(EmulatorActivity.this, m, Toast.LENGTH_LONG).show();
                } });
            }
        });
    }

    private void cameraOn() {
        if (!resumed || session.version.modern()) return;   // the period camera is for the early phones
        if (feed != null) { feed.freeze(false); return; }
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (!askedCamera) {
                askedCamera = true;
                requestPermissions(new String[]{android.Manifest.permission.CAMERA}, ASK_CAMERA);
            }
            return;
        }
        final CameraFeed f = new CameraFeed(this, CameraFeed.lookFor(session.version), new CameraFeed.Sink() {
            @Override public void frame(int[] argb, int w, int h) { view.setCamera(argb, w, h); }
        });
        try {
            f.start();
            feed = f;
        } catch (Exception e) {
            f.stop();
            Toast.makeText(this, "Could not open the camera: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void cameraOff() {
        if (feed != null) { feed.stop(); feed = null; }
        view.setCamera(null, 0, 0);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req == ASK_CAMERA && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
                && wantCamera()) cameraOn();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        Choreographer.getInstance().postFrameCallback(this);
        if (wantCamera()) cameraOn();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        cameraOff(); // never hold the phone's camera in the background
        Choreographer.getInstance().removeFrameCallback(this);
    }

    @Override
    public void doFrame(long t) {
        if (!resumed || session == null) return;
        if (view.pollFrame()) view.invalidate();
        else if (session.running()) {
            long s = (System.currentTimeMillis() - session.started) / 1000;
            view.setStatus("Starting " + session.version.name + " … " + s + " s");
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void onEmulatorExit() {
        if (exitShown || isFinishing()) return;
        exitShown = true;
        stopService(new Intent(this, EmuService.class));
        long ran = (System.currentTimeMillis() - session.started) / 1000;
        if (ran > 30) {
            Toast.makeText(this, session.version.name + " is off", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("The emulator stopped")
                .setMessage("Exit code " + session.exitCode() + ". Last output:\n\n" + session.logTail(1500))
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { finish(); }
                })
                .setCancelable(false)
                .show();
    }

    @Override
    public void onMenu() {
        final boolean kb = view.hasKeyboard();
        String[] items = kb
                ? new String[]{"Main menu (keep running)", "Terminal", "Show / hide keyboard", "Save screenshot", "Power off"}
                : new String[]{"Main menu (keep running)", "Terminal", "Save screenshot", "Power off"};
        new AlertDialog.Builder(this).setTitle(session.version.name + " · " + session.version.codename)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (!kb && w >= 2) w++;
                        switch (w) {
                            case 0: startActivity(new Intent(EmulatorActivity.this, MainActivity.class)
                                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); break;
                            case 1: startActivity(new Intent(EmulatorActivity.this, TerminalActivity.class)); break;
                            case 2: view.toggleKeyboard(); break;
                            case 3: saveScreenshot(); break;
                            case 4: session.powerOff(); break;
                        }
                    }
                }).show();
    }

    private void saveScreenshot() {
        Bitmap b = view.screenshot();
        if (b == null) return;
        String name = "Android-" + session.version.id + "-" + System.currentTimeMillis() + ".png";
        try {
            OutputStream o;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Early Android");
                Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                o = getContentResolver().openOutputStream(u);
            } else {
                File d = new File(getExternalFilesDir(null), "Screenshots");
                d.mkdirs();
                o = new FileOutputStream(new File(d, name));
            }
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
            o.close();
            Toast.makeText(this, "Saved to Pictures/Early Android", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not save: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // A hardware or Bluetooth keyboard types into Android; Back goes to Android too.
    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        int k = Keys.toLinux(code);
        if (k == 0) return super.onKeyDown(code, e);
        if (e.getRepeatCount() == 0 || k == PhoneView.K_DEL) session.key(k, true);
        return true;
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        int k = Keys.toLinux(code);
        if (k == 0) return super.onKeyUp(code, e);
        session.key(k, false);
        return true;
    }
}
