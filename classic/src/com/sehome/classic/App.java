package com.sehome.classic;

import android.app.Application;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Saves any crash of the app to files/crash.txt; the main menu shows it at the next start. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter w = new StringWriter();
                    e.printStackTrace(new PrintWriter(w));
                    String text = "Early Android " + BuildInfo.version(App.this) + " on Android "
                            + android.os.Build.VERSION.RELEASE + " (" + android.os.Build.MODEL + ")\n"
                            + "Thread: " + t.getName() + "\n\n" + w;
                    FileOutputStream o = new FileOutputStream(crashFile(App.this));
                    o.write(text.getBytes("UTF-8"));
                    o.close();
                } catch (Throwable ignored) {}
                EmuSession s = EmuSession.current;
                if (s != null) s.powerOff();
                if (previous != null) previous.uncaughtException(t, e);
            }
        });
    }

    static File crashFile(android.content.Context c) { return new File(c.getFilesDir(), "crash.txt"); }

    static final class BuildInfo {
        static String version(android.content.Context c) {
            try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
            catch (Exception e) { return "?"; }
        }
    }
}
