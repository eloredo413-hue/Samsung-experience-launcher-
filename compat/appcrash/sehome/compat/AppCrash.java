package sehome.compat;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Catches crashes in a patched Samsung app and shows the trace so it can be reported. */
public final class AppCrash implements Thread.UncaughtExceptionHandler {
    static final String PROCESS_SUFFIX = ":sehomecrash";
    private final Context ctx;
    private final Thread.UncaughtExceptionHandler previous;

    private AppCrash(Context ctx, Thread.UncaughtExceptionHandler previous) {
        this.ctx = ctx;
        this.previous = previous;
    }

    public static void install(Context c) {
        if (c == null) return;
        try {
            String p = Application.getProcessName();
            if (p != null && p.endsWith(PROCESS_SUFFIX)) return;
        } catch (Throwable ignored) {
        }
        Thread.UncaughtExceptionHandler cur = Thread.getDefaultUncaughtExceptionHandler();
        if (cur instanceof AppCrash) return;
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        Thread.setDefaultUncaughtExceptionHandler(new AppCrash(app, cur));
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            String label = String.valueOf(ctx.getApplicationInfo().loadLabel(ctx.getPackageManager()));
            String version = "?";
            try {
                PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
                version = pi.versionName;
            } catch (Throwable ignored) {
            }
            String text = label + " (" + ctx.getPackageName() + " " + version + ") crashed\n\n"
                    + "Device: " + Build.MODEL + " / " + Build.DISPLAY + " / Android " + Build.VERSION.RELEASE
                    + " (SDK " + Build.VERSION.SDK_INT + ")\nThread: " + t.getName() + "\n\n" + sw;
            Log.e("SEHomeCompat", text);
            try {
                File dir = ctx.getExternalFilesDir(null);
                if (dir != null) {
                    FileOutputStream f = new FileOutputStream(new File(dir, "crash.txt"));
                    f.write(text.getBytes("UTF-8"));
                    f.close();
                }
            } catch (Throwable ignored) {
            }
            Intent i = new Intent(ctx, AppCrashScreen.class);
            i.putExtra("trace", text);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {
            if (previous != null) {
                previous.uncaughtException(t, e);
                return;
            }
        }
        Process.killProcess(Process.myPid());
        System.exit(10);
    }
}
