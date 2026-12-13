package com.sehome.classic;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Android's own root shell, reached through the emulator's shell serial port. */
public class TerminalActivity extends Activity {
    private static final String[][] QUICK = {
        {"version", "getprop ro.build.version.release; getprop ro.build.display.id"},
        {"apps", "ls /system/app /data/app"},
        {"processes", "ps"},
        {"storage", "df"},
        {"kernel", "cat /proc/version"},
        {"log", "logcat -d"},
        {"cpu", "cat /proc/cpuinfo"},
    };

    private TextView out;
    private ScrollView scroll;
    private EditText in;
    private Socket socket;
    private OutputStream os;
    private final StringBuilder text = new StringBuilder();
    private volatile boolean open = true;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final EmuSession s = EmuSession.current;
        if (s == null) { finish(); return; }
        setTitle("Terminal · Android " + s.version.name);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF050605);

        LinearLayout quick = new LinearLayout(this);
        for (final String[] q : QUICK) {
            Button bt = new Button(this);
            bt.setText(q[0]);
            bt.setAllCaps(false);
            bt.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { send(q[1]); }
            });
            quick.addView(bt);
        }
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.addView(quick);
        root.addView(hs);

        scroll = new ScrollView(this);
        out = new TextView(this);
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextColor(0xFFA4C639);
        out.setTextSize(12);
        out.setPadding(16, 8, 16, 8);
        out.setTextIsSelectable(true);
        scroll.addView(out);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView prompt = new TextView(this);
        prompt.setText(" # ");
        prompt.setTextColor(0xFFA4C639);
        prompt.setTypeface(Typeface.MONOSPACE);
        row.addView(prompt);
        in = new EditText(this);
        in.setTypeface(Typeface.MONOSPACE);
        in.setTextColor(Color.WHITE);
        in.setSingleLine(true);
        in.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        in.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                send(in.getText().toString());
                in.setText("");
                return true;
            }
        });
        row.addView(in, new LinearLayout.LayoutParams(0, -2, 1));
        Button ctrlC = new Button(this);
        ctrlC.setText("Ctrl-C");
        ctrlC.setAllCaps(false);
        ctrlC.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { raw(new byte[]{3}); }
        });
        row.addView(ctrlC);
        root.addView(row);
        setContentView(root);

        append("Connecting to the shell of Android " + s.version.name + "…\n");
        s.watch.pause(); // the shell takes one connection; the camera watcher gets it back on close
        watched = s;
        new Thread("shell") {
            @Override public void run() { pump(s.shellPort); }
        }.start();
    }

    private void pump(int port) {
        for (int attempt = 0; attempt < 30 && open; attempt++) {
            try {
                Socket so = new Socket();
                so.connect(new InetSocketAddress("127.0.0.1", port), 2000);
                socket = so;
                os = so.getOutputStream();
                post("Connected. The shell starts once Android's init has run.\n");
                raw("\n".getBytes());
                InputStream is = so.getInputStream();
                byte[] buf = new byte[4096];
                int n;
                while (open && (n = is.read(buf)) > 0) post(clean(new String(buf, 0, n, "UTF-8")));
                post("\n[shell closed]\n");
                return;
            } catch (Exception e) {
                try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
            }
        }
        post("Could not reach the shell. Is Android still running?\n");
    }

    /** Drops terminal escape sequences and carriage returns. */
    private static String clean(String s) {
        return s.replaceAll("\u001B\\[[0-9;?]*[A-Za-z]", "").replace("\r", "");
    }

    private void send(final String cmd) {
        append(cmd + "\n");
        raw((cmd + "\n").getBytes());
    }

    private void raw(final byte[] b) {
        new Thread() {
            @Override public void run() {
                try { if (os != null) { os.write(b); os.flush(); } } catch (Exception ignored) {}
            }
        }.start();
    }

    private void post(final String s) {
        runOnUiThread(new Runnable() { @Override public void run() { append(s); } });
    }

    private void append(String s) {
        text.append(s);
        if (text.length() > 60000) text.delete(0, text.length() - 50000);
        out.setText(text);
        scroll.post(new Runnable() { @Override public void run() { scroll.fullScroll(View.FOCUS_DOWN); } });
    }

    private EmuSession watched;

    @Override
    protected void onDestroy() {
        open = false;
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        if (watched != null) watched.watch.resumeWatch();
        super.onDestroy();
    }
}
