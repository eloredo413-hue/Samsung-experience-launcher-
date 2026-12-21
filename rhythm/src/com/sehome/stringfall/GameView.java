package com.sehome.stringfall;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;

/**
 * The stage: strings run from the horizon to the pads; notes slide down them in time
 * with the song. Everything is drawn on a SurfaceView by one thread.
 */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    // Timing windows (seconds).
    static final float PERFECT = 0.045f, GOOD = 0.09f, MISS = 0.14f;
    static final float LEAD = 3f; // count-in before the song starts

    static final int LOAD = 0, LEADIN = 1, PLAY = 2, WAIT = 3, PAUSE = 4, DONE = 5, ERROR = 6;

    private final Activity act;
    private final String uri, title, artist, key;
    private final int diff;
    private final float view, delay;
    private final float dp;

    private volatile int state = LOAD;
    private String error = "";
    private Thread thread, analysis;
    private volatile boolean running;
    private MediaPlayer mp;
    private volatile boolean prepared, songEnded;
    private float duration = 0;
    private Features feats;
    private Chart chart;
    private long analysisStart;

    // Clock: song time = base + (now - anchor) while it runs.
    private double clockBase = -LEAD;
    private long anchorNs;
    private boolean clockRunning;
    private float startAt = 0, nextSync;
    private boolean firstLead = true;
    private float volumeBack = -1;

    // Play state.
    private int head, combo, maxCombo, score, perfect, good, ok, miss, notesSeen;
    private float surge, surgeLeft;
    private final Chart.Note[] holding = new Chart.Note[5];
    private final boolean[] pressed = new boolean[5];
    private final float[] padFlash = new float[5], stringBuzz = new float[5];
    private float judgeT = -9;
    private String judgeText = "";
    private int judgeColor;
    private float milestoneT = -9;
    private String milestone = "";
    private boolean newBest;
    private int finalGrade;
    private float finalAcc;
    private float wallT;
    boolean demo;

    // Input from the UI thread.
    private static final class Ev { int kind, lane, id; float x, y; long ns; }
    private final ArrayList<Ev> events = new ArrayList<Ev>();
    private final int[] pointerLane = new int[32];

    // Layout.
    private int W, H, lanes;
    private float cx, hitY, topY, bw, laneW, K, s1;
    private final RectF r = new RectF();
    private final Path path = new Path();
    private Bitmap[] sprites;
    private Bitmap bgBmp;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG), bp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int[] laneColors = new int[5];
    private final RectF[] buttons = {new RectF(), new RectF(), new RectF()};
    private final RectF pauseBtn = new RectF(), surgeBtn = new RectF();

    // Sparks.
    private static final int SPARKS = 160;
    private final float[] sx = new float[SPARKS], sy = new float[SPARKS], svx = new float[SPARKS], svy = new float[SPARKS], sl = new float[SPARKS];
    private final int[] sc = new int[SPARKS];
    private int sparkNext;

    public GameView(Activity a, String uri, String title, String artist, String key, int diff) {
        super(a);
        act = a; this.uri = uri; this.title = title != null ? title : "Song"; this.artist = artist; this.key = key; this.diff = diff;
        view = Store.viewSeconds(Store.speed(a));
        delay = Store.delay(a) / 1000f;
        dp = a.getResources().getDisplayMetrics().density;
        getHolder().addCallback(this);
        setFocusable(true);
        for (int i = 0; i < pointerLane.length; i++) pointerLane[i] = -1;
        lanes = diff == Chart.EASY ? 3 : diff == Chart.MEDIUM ? 4 : 5;
        int[] pick = lanes == 3 ? new int[]{0, 2, 4} : lanes == 4 ? new int[]{0, 1, 3, 4} : new int[]{0, 1, 2, 3, 4};
        for (int i = 0; i < lanes; i++) laneColors[i] = SongsActivity.LANE_COLORS[pick[i]];
        tp.setTypeface(Skin.ROCK);
        tp.setTextAlign(Paint.Align.CENTER);
        startAudio();
        startAnalysis();
    }

    // ---- loading ------------------------------------------------------------------
    private void startAudio() {
        mp = new MediaPlayer();
        try {
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(act, Uri.parse(uri));
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer m) { duration = m.getDuration() / 1000f; prepared = true; }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer m) { songEnded = true; }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer m, int what, int extra) { fail("This phone can't play that file."); return true; }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            fail("Couldn't open the song: " + e.getMessage());
        }
    }

    private void fail(String msg) { error = msg; state = ERROR; }

    private void startAnalysis() {
        final File cache = Store.cacheFile(act, key);
        analysisStart = SystemClock.uptimeMillis();
        analysis = new Thread("analysis") {
            public void run() {
                Features f = Features.load(cache);
                if (f != null) { feats = f; chart = new Chart(f, diff); chart.update(); return; }
                f = new Features();
                final Features ff = f;
                final Chart c = new Chart(f, diff);
                f.onProgress = new Runnable() { public void run() { c.update(); } };
                feats = f; chart = c;
                try {
                    Uri u = Uri.parse(uri);
                    InputStream in = "file".equals(u.getScheme()) ? new FileInputStream(u.getPath()) : act.getContentResolver().openInputStream(u);
                    ff.analyse(in);
                } catch (Exception e) {
                    ff.failed = true; ff.error = "Couldn't read the song: " + e.getMessage(); ff.done = true;
                }
                c.update();
                if (ff.failed) fail(ff.error);
                else if (!ff.cancel) ff.save(cache);
            }
        };
        analysis.setPriority(Thread.NORM_PRIORITY - 1);
        analysis.start();
    }

    /** Can the song start now and stay ahead of the analysis? */
    private boolean readyToStart() {
        Features f = feats; Chart c = chart;
        if (!prepared || f == null || c == null) return false;
        if (f.done) return true;
        float wall = (SystemClock.uptimeMillis() - analysisStart) / 1000f;
        if (wall < 0.5f) return false;
        float speed = f.seconds() / wall * 0.8f; // seconds of song read per second, with margin
        float need = view + 2;
        if (speed < 1) need += (1 - speed) * (duration + LEAD);
        return c.finalUntil > need;
    }

    private float analysedFraction() {
        Features f = feats;
        if (f == null || duration <= 0) return 0;
        return f.done ? 1 : Math.min(0.99f, f.seconds() / duration);
    }

    // ---- clock --------------------------------------------------------------------
    private double songTime() {
        if (!clockRunning) return clockBase;
        return clockBase + (System.nanoTime() - anchorNs) / 1e9;
    }

    private void setClock(double t, boolean run) { clockBase = t; anchorNs = System.nanoTime(); clockRunning = run; }

    private void beginLead(float target) {
        startAt = target;
        setClock(target - (firstLead ? LEAD : 1.5f), true);
        state = LEADIN;
    }

    private void syncClock() {
        if (mp == null || !mp.isPlaying()) return;
        double pos = mp.getCurrentPosition() / 1000.0, now = songTime();
        double d = pos - now;
        if (Math.abs(d) > 0.25) setClock(pos, true);
        else { clockBase += d * 0.1; }
    }

    // ---- lifecycle --------------------------------------------------------------------
    public void surfaceCreated(SurfaceHolder h) { running = true; thread = new Thread(this, "stage"); thread.start(); }
    public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { synchronized (this) { layout(w, hh); } }
    public void surfaceDestroyed(SurfaceHolder h) {
        running = false;
        try { if (thread != null) thread.join(500); } catch (InterruptedException ignored) {}
    }

    public void pauseGame() {
        synchronized (this) {
            if (state == PLAY || state == LEADIN) doPause(PAUSE);
        }
    }

    /** Back key: true if handled here. */
    public boolean back() {
        synchronized (this) {
            if (state == PLAY || state == LEADIN || state == WAIT) { doPause(PAUSE); return true; }
            if (state == PAUSE) { resume(); return true; }
        }
        return false;
    }

    public void release() {
        running = false;
        if (feats != null) feats.cancel = true;
        try { if (mp != null) { mp.release(); mp = null; } } catch (Exception ignored) {}
    }

    private void doPause(int to) {
        double t = songTime();
        boolean wasPlaying = state == PLAY;
        if (mp != null && wasPlaying) { try { mp.pause(); t = mp.getCurrentPosition() / 1000.0; } catch (Exception ignored) {} }
        if (state == LEADIN) t = Math.min(t, startAt);
        setClock(t, false);
        pauseResumeAt = (float) (state == LEADIN ? startAt : t);
        for (int i = 0; i < 5; i++) { pressed[i] = false; if (holding[i] != null) { holding[i].holding = false; holding[i].dropped = true; holding[i] = null; } }
        state = to;
    }
    private float pauseResumeAt;

    private void resume() {
        firstLead = pauseResumeAt <= 0;
        beginLead(pauseResumeAt);
    }

    private void restart() {
        try { if (mp != null) { mp.pause(); mp.seekTo(0); } } catch (Exception ignored) {}
        songEnded = false;
        Chart c = chart;
        if (c != null) for (int i = 0; i < c.n; i++) { Chart.Note x = c.notes[i]; x.judged = 0; x.holding = false; x.dropped = false; x.grade = 0; }
        head = combo = maxCombo = score = perfect = good = ok = miss = notesSeen = 0;
        surge = surgeLeft = 0; newBest = false;
        firstLead = true;
        beginLead(0);
    }

    // ---- input ------------------------------------------------------------------------
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        long lag = (SystemClock.uptimeMillis() - e.getEventTime()) * 1000000L;
        long ns = System.nanoTime() - Math.max(0, lag);
        synchronized (events) {
            if (a == MotionEvent.ACTION_MOVE) {
                for (int i = 0; i < e.getPointerCount(); i++) push(2, e.getPointerId(i), e.getX(i), e.getY(i), ns);
            } else if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
                int i = e.getActionIndex(); push(0, e.getPointerId(i), e.getX(i), e.getY(i), ns);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) {
                int i = e.getActionIndex(); push(1, e.getPointerId(i), e.getX(i), e.getY(i), ns);
            } else if (a == MotionEvent.ACTION_CANCEL) {
                for (int i = 0; i < e.getPointerCount(); i++) push(1, e.getPointerId(i), e.getX(i), e.getY(i), ns);
            }
        }
        return true;
    }

    private void push(int kind, int id, float x, float y, long ns) {
        Ev v = new Ev(); v.kind = kind; v.id = id; v.x = x; v.y = y; v.ns = ns; v.lane = -1;
        events.add(v);
    }

    /** From the keyboard: lane, or -2 for Surge. */
    public void key(int lane, boolean down) {
        synchronized (events) {
            Ev v = new Ev(); v.kind = down ? 3 : 4; v.lane = lane; v.ns = System.nanoTime();
            events.add(v);
        }
    }

    private float timeAt(long ns) { return (float) (songTime() - (System.nanoTime() - ns) / 1e9) - delay; }

    private int laneAt(float x, float y) {
        if (y < hitY - (hitY - topY) * 0.42f) return -1;
        int l = (int) Math.floor((x - cx) / laneW + lanes / 2f);
        return Math.max(0, Math.min(lanes - 1, l));
    }

    private void processInput() {
        Ev[] evs;
        synchronized (events) {
            if (events.isEmpty()) return;
            evs = events.toArray(new Ev[events.size()]); events.clear();
        }
        for (Ev e : evs) {
            if (e.kind == 3 || e.kind == 4) {
                if (e.lane == -2) { if (e.kind == 3) tapUi(-1, -1, true); continue; }
                if (e.lane >= lanes) continue;
                if (e.kind == 3) press(e.lane, timeAt(e.ns)); else release(e.lane, timeAt(e.ns));
                continue;
            }
            int id = e.id & 31;
            if (e.kind == 0) {
                if (state != PLAY && state != LEADIN) { tapUi(e.x, e.y, false); continue; }
                if (pauseBtn.contains(e.x, e.y) || surgeBtn.contains(e.x, e.y)) { tapUi(e.x, e.y, false); continue; }
                int l = laneAt(e.x, e.y);
                pointerLane[id] = l;
                if (l >= 0) press(l, timeAt(e.ns));
            } else if (e.kind == 1) {
                int l = pointerLane[id];
                pointerLane[id] = -1;
                if (l >= 0) release(l, timeAt(e.ns));
            } else if (e.kind == 2) {
                int old = pointerLane[id];
                if (old < 0 && !(state == PLAY || state == LEADIN)) continue;
                int l = laneAt(e.x, e.y);
                if (l != old && old >= 0 && l >= 0) { release(old, timeAt(e.ns)); press(l, timeAt(e.ns)); pointerLane[id] = l; }
            }
        }
    }

    private void tapUi(float x, float y, boolean surgeKey) {
        if (state == PLAY || state == LEADIN) {
            if (surgeKey || surgeBtn.contains(x, y)) { if (surge >= 1 && surgeLeft <= 0) { surgeLeft = 10; milestone = "SURGE!"; milestoneT = wallT; } }
            else if (pauseBtn.contains(x, y)) doPause(PAUSE);
            return;
        }
        if (state == PAUSE) {
            if (buttons[0].contains(x, y)) resume();
            else if (buttons[1].contains(x, y)) restart();
            else if (buttons[2].contains(x, y)) act.finish();
        } else if (state == DONE) {
            if (buttons[0].contains(x, y)) restart();
            else if (buttons[1].contains(x, y)) act.finish();
        } else if (state == ERROR) {
            act.finish();
        }
    }

    private void press(int lane, float t) {
        pressed[lane] = true;
        padFlash[lane] = Math.max(padFlash[lane], 0.35f);
        if (state != PLAY) return;
        Chart c = chart;
        if (c == null) return;
        Chart.Note best = null;
        float bd = MISS;
        for (int i = head; i < c.n; i++) {
            Chart.Note x = c.notes[i];
            if (x.t > t + MISS) break;
            if (x.judged != 0 || x.lane != lane) continue;
            float d = Math.abs(x.t - t);
            if (d <= bd) { bd = d; best = x; }
        }
        if (best == null) return;
        best.judged = 1;
        int g = bd <= PERFECT ? 0 : bd <= GOOD ? 1 : 2;
        best.grade = g;
        notesSeen++;
        if (g == 0) perfect++; else if (g == 1) good++; else ok++;
        combo++; maxCombo = Math.max(maxCombo, combo);
        score += new int[]{50, 35, 20}[g] * mult() * (surgeLeft > 0 ? 2 : 1);
        surge = Math.min(1, surge + new float[]{0.025f, 0.012f, 0.004f}[g]);
        judge(new String[]{"PERFECT!", "GOOD", "OK"}[g], new int[]{0xFFFFC21A, 0xFF4FD8FF, 0xFFB8BCC4}[g]);
        if (combo > 0 && combo % 50 == 0) { milestone = combo + " STREAK!"; milestoneT = wallT; }
        padFlash[lane] = 1; stringBuzz[lane] = 1; flameT[lane] = wallT;
        spark(lane, g == 0 ? 14 : 8);
        if (best.isHold()) { best.holding = true; best.heldUntil = t; holding[lane] = best; }
    }

    private void release(int lane, float t) {
        pressed[lane] = false;
        Chart.Note h = holding[lane];
        if (h != null) {
            h.holding = false;
            if (t < h.end - 0.15f) h.dropped = true;
            holding[lane] = null;
        }
    }

    private int mult() { return 1 + Math.min(3, combo / 10); }

    private void judge(String s, int col) { judgeText = s; judgeColor = col; judgeT = wallT; }

    private void spark(int lane, int n) {
        if (lite) n = (n + 1) / 2;
        float x = cx + (lane + 0.5f - lanes / 2f) * laneW;
        for (int k = 0; k < n; k++) {
            int i = sparkNext = (sparkNext + 1) % SPARKS;
            double a = -Math.PI / 2 + (Math.random() - 0.5) * 2.2;
            float v = (float) (180 + Math.random() * 380) * dp;
            sx[i] = x + (float) (Math.random() - 0.5) * laneW * 0.4f; sy[i] = hitY;
            svx[i] = (float) Math.cos(a) * v; svy[i] = (float) Math.sin(a) * v;
            sl[i] = 0.35f + (float) Math.random() * 0.35f; sc[i] = k % 3 == 0 ? laneColors[lane] : k % 3 == 1 ? 0xFFFFE070 : 0xFFFFA030;
        }
    }

    // ---- update -----------------------------------------------------------------------
    private void update(float dt) {
        wallT += dt;
        for (int i = 0; i < 5; i++) { padFlash[i] = Math.max(pressed[i] ? 0.35f : 0, padFlash[i] - dt * 3); stringBuzz[i] = Math.max(holding[i] != null ? 0.5f : 0, stringBuzz[i] - dt * 3); }
        for (int i = 0; i < SPARKS; i++) if (sl[i] > 0) { sl[i] -= dt; sx[i] += svx[i] * dt; sy[i] += svy[i] * dt; svy[i] += 900 * dp * dt; }
        if (volumeBack > 0 && wallT > volumeBack) { volumeBack = -1; try { if (mp != null) mp.setVolume(1, 1); } catch (Exception ignored) {} }

        if (state == LOAD) {
            if (readyToStart()) { lanes = chart.lanes; beginLead(0); }
            return;
        }
        if (state == LEADIN) {
            if (songTime() >= startAt) {
                try { mp.start(); } catch (Exception e) { fail("The song stopped playing."); return; }
                setClock(startAt, true);
                state = PLAY; nextSync = wallT + 0.3f;
            }
        }
        if (state == PLAY && wallT > nextSync) { syncClock(); nextSync = wallT + 0.25f; }
        Chart c = chart;
        Features f = feats;
        float t = (float) songTime() - delay;
        if (state == PLAY && c != null && f != null && !f.done && c.finalUntil < t + view + 0.6f) {
            doPause(WAIT); // the analysis fell behind; wait for it
            return;
        }
        if (state == WAIT) {
            if (f == null || f.done || c.finalUntil > pauseResumeAt + view + 8) { firstLead = false; beginLead(pauseResumeAt); }
            return;
        }
        if (state != PLAY && state != LEADIN) return;
        if (surgeLeft > 0) { surgeLeft -= dt; surge = Math.max(0, surgeLeft / 10); if (surgeLeft <= 0) surge = 0; }
        if (c == null) return;
        int n = c.n;
        if (demo && state == PLAY) {
            // Demo mode (intent extra "demo"): the game plays itself, for testing and screenshots.
            for (int i = head; i < n; i++) {
                Chart.Note x = c.notes[i];
                if (x.t > t) break;
                if (x.judged == 0) { press(x.lane, x.t + (float) (Math.random() - 0.5) * 0.06f); if (!x.isHold()) pressed[x.lane] = false; }
            }
            for (int l = 0; l < 5; l++) if (holding[l] != null && t >= holding[l].end) { pressed[l] = false; }
        }
        for (int i = head; i < n; i++) {
            Chart.Note x = c.notes[i];
            if (x.t > t) break;
            if (x.judged == 0 && t - x.t > MISS) {
                x.judged = 2; notesSeen++; miss++;
                judge("MISS", 0xFFFF3B30);
                combo = 0;
                try { if (mp != null && state == PLAY) { mp.setVolume(0.35f, 0.35f); volumeBack = wallT + 0.3f; } } catch (Exception ignored) {}
            }
        }
        for (int l = 0; l < 5; l++) {
            Chart.Note h = holding[l];
            if (h == null) continue;
            float upto = Math.min(t, h.end);
            if (upto > h.heldUntil) {
                score += Math.round((upto - h.heldUntil) * 60 * mult() * (surgeLeft > 0 ? 2 : 1));
                surge = Math.min(1, surge + (upto - h.heldUntil) * 0.04f);
                h.heldUntil = upto;
            }
            if (Math.random() < dt * 30) spark(l, 1);
            if (t >= h.end) { h.holding = false; holding[l] = null; score += 20 * mult(); }
        }
        while (head < n && c.notes[head].judged != 0 && !c.notes[head].holding && c.notes[head].end < t) head++;
        boolean allDone = f != null && f.done && head >= c.n;
        if ((songEnded || (duration > 0 && t > duration + 1)) && (allDone || songEnded)) finish();
    }

    private void finish() {
        Chart c = chart;
        int total = Math.max(1, c != null ? c.n : notesSeen);
        miss += Math.max(0, total - notesSeen); // anything left unplayed
        finalAcc = (perfect + good * 0.7f + ok * 0.4f) / total;
        finalGrade = Store.grade(finalAcc, miss);
        newBest = Store.offer(act, key, diff, score, finalGrade);
        setClock(songTime(), false);
        state = DONE;
    }

    // ---- loop ---------------------------------------------------------------------------
    // Frame timing, logged in demo mode for tuning.
    private long perfLock, perfDraw, perfStart;
    private int perfFrames;
    private void perf(long t0, long t1, long t2) {
        perfLock += t1 - t0; perfDraw += t2 - t1; perfFrames++;
        if (perfStart == 0) perfStart = t0;
        if (t2 - perfStart > 3000000000L) {
            android.util.Log.i("Stringfall", String.format(Locale.US, "fps %.1f  lock %.1f ms  draw %.1f ms  state %d",
                    perfFrames / ((t2 - perfStart) / 1e9), perfLock / 1e6 / perfFrames, perfDraw / 1e6 / perfFrames, state));
            perfLock = perfDraw = 0; perfFrames = 0; perfStart = t2;
        }
    }

    public void run() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
        long last = System.nanoTime();
        SurfaceHolder holder = getHolder();
        while (running) {
            long now = System.nanoTime();
            float dt = Math.min(0.1f, (now - last) / 1e9f);
            last = now;
            Canvas cv = null;
            try {
                synchronized (this) {
                    processInput();
                    update(dt);
                }
                long t0 = System.nanoTime();
                cv = holder.lockCanvas();
                long t1 = System.nanoTime();
                long d0 = System.nanoTime();
                if (cv != null) synchronized (this) { drawFrame(cv); }
                float ms = (System.nanoTime() - d0) / 1e6f;
                drawMs += (ms - drawMs) * 0.05f;
                if (!lite && state == PLAY && wallT > 3 && drawMs > 24) {
                    lite = true;
                    android.util.Log.i("Stringfall", "slow device: using fewer effects (" + Math.round(drawMs) + " ms a frame)");
                }
                long t2 = System.nanoTime();
                if (demo) perf(t0, t1, t2);
            } catch (Exception e) {
                android.util.Log.e("Stringfall", "frame", e);
            } finally {
                if (cv != null) try { holder.unlockCanvasAndPost(cv); } catch (Exception ignored) {}
            }
            long spent = (System.nanoTime() - now) / 1000000L;
            // While the song is still being read, draw the loading screen at a gentle rate so
            // the analysis gets the processor.
            long budget = state == LOAD ? 50 : state == PLAY || state == LEADIN ? 15 : 33;
            if (spent < budget) try { Thread.sleep(budget - spent); } catch (InterruptedException ignored) {}
        }
    }

    // ---- drawing ------------------------------------------------------------------------
    // A rock stage in the style of 2012 console music games: a lighting truss, amp stacks,
    // a rosewood neck with silver frets, chrome strike pads, glossy pick-shaped notes and
    // flames on every hit. The static parts are painted once into bgBmp.
    private static final int[] LIGHTS = {0xFFFFB030, 0xFFFF3A30, 0xFFE040FF, 0xFF3A70FF, 0xFFFFB030, 0xFFFF3A30};
    private static final int[] MULT_COLORS = {0xFFE8E8EC, 0xFFFFB020, 0xFFFF4A2A, 0xFFC860FF};
    private Bitmap[] padIdle, padLit;
    private Bitmap flameBmp, haloBmp;
    private final float[] flameT = {-9, -9, -9, -9, -9};
    private final Paint op = new Paint(Paint.ANTI_ALIAS_FLAG), sp = new Paint(Paint.ANTI_ALIAS_FLAG), qp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float trussY;
    private static final float BIND = 0.024f;
    private final float[] buzz = new float[12 * 4]; // the neck's binding, as a share of its width

    private void layout(int w, int h) {
        W = w; H = h;
        cx = w / 2f;
        boolean wide = w > h;
        hitY = h * (wide ? 0.84f : 0.82f);
        topY = h * (wide ? 0.15f : 0.17f);
        bw = wide ? Math.min(w * 0.62f, h * 1.05f) : Math.min(w * 0.94f, h * 0.62f);
        float tw = bw * 0.2f;
        K = bw / tw - 1; s1 = 1 / (1 + K);
        laneW = bw / lanes;
        trussY = topY * 0.36f;
        bgBmp = null; sprites = null; padIdle = null;
        pauseBtn.set(w - 54 * dp, 12 * dp, w - 10 * dp, 56 * dp);
        surgeBtn.set(w - 64 * dp, hitY - 180 * dp, w, hitY - 30 * dp);
        sp.setTypeface(Typeface.DEFAULT_BOLD);
        plateBmp = null; shortTitle = null; liquid = null;
    }

    private float sOf(float z) { return 1 / (1 + K * z); }
    private float yOf(float z) { return topY + (hitY - topY) * (sOf(z) - s1) / (1 - s1); }
    private float xOf(float off, float z) { return cx + off * sOf(z); }
    private float laneOff(int lane) { return (lane + 0.5f - lanes / 2f) * laneW; }
    /** Depth at the bottom edge of the screen. */
    private float zBot() {
        float s = s1 + (H + 4 * dp - topY) / (hitY - topY) * (1 - s1);
        return (1 / s - 1) / K;
    }

    private void plain(Canvas c, String s, float x, float y, float size, int color) {
        sp.setTextSize(size);
        sp.setColor(0xC8000000); c.drawText(s, x + 0.8f * dp, y + 1.3f * dp, sp);
        sp.setColor(color); c.drawText(s, x, y, sp);
    }

    private void rock(Canvas c, String s, float x, float y, float size, int top, int bottom, int alpha) {
        Skin.rock(c, tp, op, s, x, y, size, top, bottom, Math.max(0, Math.min(255, alpha)));
    }

    /** A guitar pick lying on the neck, point toward the player. */
    private static Path pick(float w, float h, float inset) {
        Path q = new Path();
        float l = w * inset, r = w * (1 - inset), t = h * inset, b = h * (1 - inset * 0.7f);
        float mx = w / 2, ww = r - l, hh = b - t;
        q.moveTo(mx, b);
        q.cubicTo(mx - ww * 0.3f, b - hh * 0.08f, l, t + hh * 0.5f, l + ww * 0.03f, t + hh * 0.24f);
        q.cubicTo(l + ww * 0.09f, t - hh * 0.04f, r - ww * 0.09f, t - hh * 0.04f, r - ww * 0.03f, t + hh * 0.24f);
        q.cubicTo(r, t + hh * 0.5f, mx + ww * 0.3f, b - hh * 0.08f, mx, b);
        q.close();
        return q;
    }

    private void makeSprites() {
        sprites = new Bitmap[lanes];
        int S = 128, Hs = 100, Hb = Hs - 8;
        for (int i = 0; i < lanes; i++) {
            Bitmap b = Bitmap.createBitmap(S, Hs, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            int col = laneColors[i];
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            Path outer = pick(S, Hb, 0.06f), body = pick(S, Hb, 0.15f);
            q.setColor(0xA0000000);
            q.setMaskFilter(new BlurMaskFilter(5, BlurMaskFilter.Blur.NORMAL));
            c.save(); c.translate(0, 7); c.drawPath(outer, q); c.restore();
            q.setMaskFilter(null);
            q.setShader(Skin.chrome(Hb * 0.05f, Hb));
            c.drawPath(outer, q);
            q.setShader(new LinearGradient(0, Hb * 0.12f, 0, Hb * 0.9f, new int[]{Skin.lighter(col), col, Skin.darker(col)}, new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP));
            c.drawPath(body, q);
            c.save();
            c.clipPath(body);
            q.setShader(new LinearGradient(0, Hb * 0.12f, 0, Hb * 0.5f, 0xD0FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawOval(new RectF(S * 0.2f, Hb * 0.1f, S * 0.8f, Hb * 0.52f), q);
            c.restore();
            q.setShader(null);
            q.setStyle(Paint.Style.STROKE);
            q.setStrokeWidth(3); q.setColor(0xFF0A0A0A); c.drawPath(outer, q);
            q.setStrokeWidth(2); q.setColor(Skin.darker(Skin.darker(col))); c.drawPath(body, q);
            q.setStyle(Paint.Style.FILL);
            glint(c, q, S * 0.34f, Hb * 0.26f, 9);
            sprites[i] = b;
        }
        haloBmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        q.setShader(new RadialGradient(48, 48, 48, new int[]{0xD0FFE060, 0x70FF9A00, 0x00FF6000}, new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
        new Canvas(haloBmp).drawCircle(48, 48, 48, q);
        flameBmp = makeFlame();
        padIdle = new Bitmap[lanes]; padLit = new Bitmap[lanes];
        for (int i = 0; i < lanes; i++) { padIdle[i] = makePad(laneColors[i], false); padLit[i] = makePad(laneColors[i], true); }
    }

    private static void glint(Canvas c, Paint q, float x, float y, float r) {
        q.setColor(0xFFFFFFFF);
        c.drawOval(new RectF(x - r, y - r * 0.16f, x + r, y + r * 0.16f), q);
        c.drawOval(new RectF(x - r * 0.16f, y - r, x + r * 0.16f, y + r), q);
        c.drawCircle(x, y, r * 0.3f, q);
    }

    private static Bitmap makeFlame() {
        Bitmap f = Bitmap.createBitmap(64, 128, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(f);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path fl = new Path();
        fl.moveTo(32, 2);
        fl.cubicTo(38, 34, 63, 58, 59, 94);
        fl.cubicTo(56, 122, 8, 122, 5, 94);
        fl.cubicTo(1, 58, 26, 34, 32, 2);
        fl.close();
        q.setShader(new LinearGradient(0, 0, 0, 120, new int[]{0x00FF2000, 0xB0FF4A10, 0xF0FF9A20, 0xFFFFE080}, new float[]{0, 0.35f, 0.7f, 1}, Shader.TileMode.CLAMP));
        c.drawPath(fl, q);
        Path in = new Path();
        in.moveTo(32, 40);
        in.cubicTo(36, 62, 50, 76, 47, 98);
        in.cubicTo(45, 116, 19, 116, 17, 98);
        in.cubicTo(14, 76, 28, 62, 32, 40);
        in.close();
        q.setShader(new LinearGradient(0, 40, 0, 112, 0x00FFF0A0, 0xFFFFFFFF, Shader.TileMode.CLAMP));
        c.drawPath(in, q);
        return f;
    }

    private Bitmap makePad(int col, boolean lit) {
        int w = Math.max(12, (int) (laneW * 0.86f)), h = (int) (w * 0.72f), d = Math.max(3, (int) (w * 0.1f));
        Bitmap b = Bitmap.createBitmap(w, h + d, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF o = new RectF(1, 1, w - 1, h - 1);
        q.setColor(0xFF070708);
        c.drawOval(new RectF(1, 1 + d, w - 1, h - 1 + d), q);
        q.setColor(0xFF2A2B30);
        c.drawRect(1, h / 2f, w - 1, h / 2f + d, q);
        q.setShader(Skin.chrome(0, h));
        c.drawOval(o, q);
        q.setShader(null);
        q.setColor(0xFF08080A);
        c.drawOval(inset(o, 0.12f), q);
        RectF in = inset(o, 0.19f);
        q.setShader(lit
                ? new RadialGradient(in.centerX(), in.centerY() - in.height() * 0.15f, in.width() * 0.6f, new int[]{0xFFFFFFFF, Skin.lighter(col), col}, new float[]{0, 0.35f, 1}, Shader.TileMode.CLAMP)
                : new RadialGradient(in.centerX(), in.centerY() + in.height() * 0.25f, in.width() * 0.6f, new int[]{Skin.darker(col), Skin.darker(Skin.darker(col))}, null, Shader.TileMode.CLAMP));
        c.drawOval(in, q);
        q.setShader(new LinearGradient(0, in.top, 0, in.centerY(), lit ? 0xB0FFFFFF : 0x60FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawOval(new RectF(in.left + in.width() * 0.14f, in.top + in.height() * 0.04f, in.right - in.width() * 0.14f, in.centerY() + in.height() * 0.05f), q);
        q.setShader(null);
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(Math.max(2, w * 0.04f));
        q.setColor(lit ? Skin.lighter(col) : col);
        c.drawOval(inset(o, 0.16f), q);
        q.setStrokeWidth(1.5f);
        q.setColor(0xFF000000);
        c.drawOval(o, q);
        return b;
    }

    private static RectF inset(RectF o, float k) {
        return new RectF(o.left + o.width() * k / 2, o.top + o.height() * k / 2, o.right - o.width() * k / 2, o.bottom - o.height() * k / 2);
    }

    /** Rosewood: strips of grain running along the neck, drawn in perspective. */
    private void drawWood(Canvas c, Paint q, float zf, float zb) {
        java.util.Random rnd = new java.util.Random(7);
        float p1 = rnd.nextFloat() * 6, p2 = rnd.nextFloat() * 6;
        int strips = 96;
        q.setStyle(Paint.Style.FILL);
        q.setAntiAlias(false);
        for (int i = 0; i < strips; i++) {
            float u = i / (float) strips;
            float v = 0.85f + 0.12f * (float) Math.sin(u * 31 + p1) + 0.07f * (float) Math.sin(u * 83 + p2) + 0.08f * rnd.nextFloat();
            q.setColor(Color.rgb(Math.min(255, (int) (64 * v)), Math.min(255, (int) (37 * v)), Math.min(255, (int) (24 * v))));
            float o0 = -bw / 2 + bw * i / strips, o1 = -bw / 2 + bw * (i + 1) / strips + 0.5f;
            neckPath(zf, zb, o0, o1);
            c.drawPath(path, q);
        }
        q.setAntiAlias(true);
        q.setStyle(Paint.Style.STROKE);
        for (int k = 0; k < 26; k++) {
            float o = (rnd.nextFloat() - 0.5f) * bw;
            q.setStrokeWidth((0.5f + rnd.nextFloat()) * dp);
            q.setColor(rnd.nextBoolean() ? 0x50140804 : 0x20FFD0A0);
            c.drawLine(xOf(o, zf), yOf(zf), xOf(o, zb), yOf(zb), q);
        }
        q.setStyle(Paint.Style.FILL);
    }

    private void makeBackground() {
        bgBmp = Bitmap.createBitmap(Math.max(1, W), Math.max(1, H), Bitmap.Config.RGB_565);
        Canvas c = new Canvas(bgBmp);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        q.setDither(true);
        float floorY = topY + (hitY - topY) * 0.32f;
        // Back wall: a velvet curtain.
        q.setShader(new LinearGradient(0, 0, 0, floorY, new int[]{0xFF070304, 0xFF2A0A0C, 0xFF3A1210}, new float[]{0, 0.6f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, floorY, q);
        q.setShader(new LinearGradient(0, 0, 22 * dp, 0, new int[]{0x70000000, 0x00000000, 0x18FFB080, 0x00000000, 0x70000000}, null, Shader.TileMode.REPEAT));
        c.drawRect(0, 0, W, floorY, q);
        // Stage floor.
        q.setShader(new LinearGradient(0, floorY, 0, H, 0xFF24150E, 0xFF0A0605, Shader.TileMode.CLAMP));
        c.drawRect(0, floorY, W, H, q);
        q.setShader(null);
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(1);
        q.setColor(0x40000000);
        for (int k = 1; k < 14; k++) { float y = floorY + (H - floorY) * k * k / 196f; c.drawLine(0, y, W, y, q); }
        q.setStyle(Paint.Style.FILL);
        // Washes of colour from the lights.
        for (int i = 0; i < LIGHTS.length; i++) {
            float lx = W * (i + 0.5f) / LIGHTS.length;
            q.setShader(new RadialGradient(lx, trussY + 30 * dp, Math.max(W, H) * 0.3f, (LIGHTS[i] & 0xFFFFFF) | 0x3A000000, 0, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, q);
        }
        q.setShader(null);
        float ampW = Math.min(Math.min(W * 0.21f, 110 * dp), (floorY - trussY - 34 * dp) / 1.36f);
        if (ampW > 30 * dp) {
            drawAmp(c, q, W * 0.025f, floorY, ampW);
            drawAmp(c, q, W - W * 0.025f - ampW, floorY, ampW);
        }
        drawTruss(c, q);
        drawCrowd(c, q);
        drawNeck(c, q);
    }

    private void drawAmp(Canvas c, Paint q, float x, float bottom, float w) {
        float cabH = w * 0.92f, headH = w * 0.4f, rad = 3 * dp;
        RectF cab = new RectF(x, bottom - cabH, x + w, bottom);
        RectF head = new RectF(x + w * 0.02f, cab.top - headH - 2 * dp, x + w * 0.98f, cab.top - 2 * dp);
        q.setStyle(Paint.Style.FILL);
        q.setColor(0x90000000);
        c.drawRect(x - 3 * dp, bottom - 3 * dp, x + w + 3 * dp, bottom + 5 * dp, q);
        RectF[] boxes = {cab, head};
        for (RectF bx : boxes) {
            q.setShader(new LinearGradient(0, bx.top, 0, bx.bottom, 0xFF2A2321, 0xFF0E0C0C, Shader.TileMode.CLAMP));
            c.drawRoundRect(bx, rad, rad, q);
        }
        q.setShader(null);
        // Grille cloth.
        RectF g = new RectF(cab.left + w * 0.07f, cab.top + w * 0.07f, cab.right - w * 0.07f, cab.bottom - w * 0.07f);
        q.setColor(0xFF3A3029);
        c.drawRect(g, q);
        c.save();
        c.clipRect(g);
        q.setStrokeWidth(1);
        for (float k = -g.height(); k < g.width(); k += 3 * dp) {
            q.setColor(0x48000000); c.drawLine(g.left + k, g.bottom, g.left + k + g.height(), g.top, q);
            q.setColor(0x16FFE0C0); c.drawLine(g.left + k, g.top, g.left + k + g.height(), g.bottom, q);
        }
        for (int i = 0; i < 4; i++) {
            float spx = g.left + g.width() * (i % 2 == 0 ? 0.27f : 0.73f), spy = g.top + g.height() * (i < 2 ? 0.27f : 0.73f);
            q.setShader(new RadialGradient(spx, spy, g.width() * 0.24f, 0x50000000, 0x00000000, Shader.TileMode.CLAMP));
            c.drawCircle(spx, spy, g.width() * 0.24f, q);
        }
        q.setShader(null);
        c.restore();
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(1.8f * dp);
        q.setColor(0xFFBFAE84);
        c.drawRect(g, q);
        q.setStyle(Paint.Style.FILL);
        // Corner guards.
        float k = 5 * dp;
        RectF[] corners = {cab, head};
        for (RectF bx : corners) {
            q.setColor(0xFFA8ACB4);
            c.drawRect(bx.left, bx.top, bx.left + k, bx.top + k, q); c.drawRect(bx.right - k, bx.top, bx.right, bx.top + k, q);
            c.drawRect(bx.left, bx.bottom - k, bx.left + k, bx.bottom, q); c.drawRect(bx.right - k, bx.bottom - k, bx.right, bx.bottom, q);
        }
        // Control panel with knobs and a pilot light.
        RectF pn = new RectF(head.left + w * 0.06f, head.top + headH * 0.3f, head.right - w * 0.06f, head.bottom - headH * 0.22f);
        q.setShader(new LinearGradient(0, pn.top, 0, pn.bottom, 0xFFEAD49A, 0xFF8E7038, Shader.TileMode.CLAMP));
        c.drawRect(pn, q);
        q.setShader(null);
        float kr = Math.min(pn.height() * 0.3f, pn.width() / 18);
        for (int i = 0; i < 6; i++) {
            float kx = pn.left + pn.width() * (0.1f + 0.13f * i), ky = pn.centerY();
            q.setColor(0xFF0C0C0C); c.drawCircle(kx, ky, kr, q);
            q.setColor(0xFF8A8E96); c.drawCircle(kx, ky, kr * 0.45f, q);
            q.setColor(0xFFFFFFFF); q.setStrokeWidth(1.2f); c.drawLine(kx, ky, kx + kr * 0.8f * (float) Math.cos(-2 + i), ky + kr * 0.8f * (float) Math.sin(-2 + i), q);
        }
        float jx = pn.right - pn.width() * 0.1f;
        q.setShader(new RadialGradient(jx, pn.centerY(), kr * 2.5f, new int[]{0xFFFFE0D0, 0xFFFF2010, 0x00FF0000}, new float[]{0, 0.35f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(jx, pn.centerY(), kr * 2.5f, q);
        // Light from above catching the top edges.
        q.setShader(new LinearGradient(0, head.top, 0, head.top + headH * 0.35f, 0x70FFC080, 0x00FFC080, Shader.TileMode.CLAMP));
        c.drawRect(head.left, head.top, head.right, head.top + headH * 0.35f, q);
        q.setShader(null);
    }

    private void drawTruss(Canvas c, Paint q) {
        float y0 = trussY - 7 * dp, y1 = trussY + 7 * dp;
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(1.3f * dp);
        q.setColor(0xFF9EA2AA);
        for (float x = 0; x < W; x += 14 * dp) {
            c.drawLine(x, y0, x + 7 * dp, y1, q);
            c.drawLine(x + 7 * dp, y1, x + 14 * dp, y0, q);
        }
        q.setStrokeWidth(2.6f * dp);
        q.setColor(0xFF6E727A);
        c.drawLine(0, y0, W, y0, q); c.drawLine(0, y1, W, y1, q);
        q.setStrokeWidth(1);
        q.setColor(0xFFE8EAF0);
        c.drawLine(0, y0 - dp, W, y0 - dp, q); c.drawLine(0, y1 - dp, W, y1 - dp, q);
        q.setStyle(Paint.Style.FILL);
        for (int i = 0; i < LIGHTS.length; i++) {
            float lx = W * (i + 0.5f) / LIGHTS.length, ly = y1 + 14 * dp;
            q.setShader(new RadialGradient(lx, ly, 40 * dp, (LIGHTS[i] & 0xFFFFFF) | 0x90000000, 0, Shader.TileMode.CLAMP));
            c.drawCircle(lx, ly, 40 * dp, q);
            q.setShader(new LinearGradient(lx - 9 * dp, 0, lx + 9 * dp, 0, new int[]{0xFF1A1A1E, 0xFF5A5E66, 0xFF1A1A1E}, null, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(lx - 9 * dp, y1, lx + 9 * dp, ly + 2 * dp), 3 * dp, 3 * dp, q);
            q.setShader(new RadialGradient(lx, ly + dp, 8 * dp, new int[]{0xFFFFFFFF, LIGHTS[i], Skin.darker(LIGHTS[i])}, new float[]{0, 0.4f, 1}, Shader.TileMode.CLAMP));
            c.drawCircle(lx, ly + dp, 7.5f * dp, q);
        }
        q.setShader(null);
    }

    private void drawCrowd(Canvas c, Paint q) {
        java.util.Random rnd = new java.util.Random(3);
        q.setStyle(Paint.Style.FILL);
        for (float x = -8 * dp; x < W + 8 * dp; x += (14 + rnd.nextFloat() * 10) * dp) {
            float hr = (8 + rnd.nextFloat() * 4) * dp, hy = H - (22 + rnd.nextFloat() * 16) * dp;
            q.setColor(0xFF040303);
            c.drawCircle(x, hy, hr, q);
            c.drawRoundRect(new RectF(x - hr * 1.7f, hy + hr * 0.8f, x + hr * 1.7f, H + 20 * dp), hr, hr, q);
            if (rnd.nextFloat() < 0.35f) {
                float ax = x + (rnd.nextBoolean() ? 1 : -1) * hr * 1.3f;
                q.setStrokeWidth(hr * 0.7f);
                q.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(ax, hy + hr, ax + (rnd.nextFloat() - 0.5f) * hr * 2, hy - hr * 3.2f, q);
            }
            q.setStyle(Paint.Style.STROKE);
            q.setStrokeWidth(1.2f * dp);
            q.setColor(0x50FFB060);
            c.drawArc(new RectF(x - hr, hy - hr, x + hr, hy + hr), 200, 140, false, q);
            q.setStyle(Paint.Style.FILL);
        }
    }

    private void neckPath(float z0, float z1, float off0, float off1) {
        path.reset();
        path.moveTo(xOf(off0, z0), yOf(z0));
        path.lineTo(xOf(off1, z0), yOf(z0));
        path.lineTo(xOf(off1, z1), yOf(z1));
        path.lineTo(xOf(off0, z1), yOf(z1));
        path.close();
    }

    private void drawNeck(Canvas c, Paint q) {
        float zf = 1, zb = zBot();
        drawWood(c, q, zf, zb);
        // Bindings along both edges.
        q.setStyle(Paint.Style.FILL);
        for (int side = -1; side <= 1; side += 2) {
            neckPath(zf, zb, side * bw / 2, side * bw * (0.5f - BIND));
            q.setColor(0xFFD8CCA8);
            c.drawPath(path, q);
        }
        // Shade the edges of the board so it reads as rounded.
        for (int side = -1; side <= 1; side += 2) {
            neckPath(zf, zb, side * bw * (0.5f - BIND), side * bw * (0.5f - BIND - 0.07f));
            q.setColor(0x50000000);
            c.drawPath(path, q);
        }
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(2 * dp);
        q.setColor(0xFF000000);
        for (int side = -1; side <= 1; side += 2) {
            c.drawLine(xOf(side * bw / 2, zf), yOf(zf), xOf(side * bw / 2, zb), yOf(zb), q);
        }
        q.setStyle(Paint.Style.FILL);
        // Shadows the strings cast on the board (the strings themselves are drawn live).
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(2.2f * dp);
        q.setColor(0x90000000);
        for (int l = 0; l < lanes; l++) {
            float off = laneOff(l);
            c.drawLine(xOf(off, zf) + dp, yOf(zf), xOf(off, zb) + 2.5f * dp, yOf(zb), q);
        }
        q.setStyle(Paint.Style.FILL);
        // Fade into darkness at the far end.
        neckPath(zf, zb, -bw / 2 - 2 * dp, bw / 2 + 2 * dp);
        q.setShader(new LinearGradient(0, yOf(1), 0, yOf(0.4f), 0xF0000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawPath(path, q);
        q.setShader(null);
        // The player's end of the neck, under the pads.
        neckPath(0, zb, -bw / 2, bw / 2);
        q.setShader(new LinearGradient(0, hitY, 0, H, 0x30000000, 0xB0000000, Shader.TileMode.CLAMP));
        c.drawPath(path, q);
        q.setShader(null);
        // Chrome strike bar.
        RectF sb = new RectF(xOf(-bw / 2, 0) - 4 * dp, hitY - 5 * dp, xOf(bw / 2, 0) + 4 * dp, hitY + 5 * dp);
        q.setShader(Skin.chrome(sb.top, sb.bottom));
        c.drawRoundRect(sb, 3 * dp, 3 * dp, q);
        q.setShader(null);
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(1.5f);
        q.setColor(0xFF000000);
        c.drawRoundRect(sb, 3 * dp, 3 * dp, q);
        q.setStyle(Paint.Style.FILL);
    }

    private void drawFrame(Canvas c) {
        if (W == 0) return;
        if (chart != null && lanes != chart.lanes) { lanes = chart.lanes; layout(W, H); }
        if (bgBmp == null) makeBackground();
        if (sprites == null) makeSprites();
        c.drawBitmap(bgBmp, 0, 0, null);
        float t = (float) songTime() - delay;
        drawBeams(c);
        if (state == LOAD) { drawHighway(c, t, false); drawLoading(c); return; }
        drawHighway(c, t, true);
        drawHud(c, t);
        if (state == LEADIN && songTime() < startAt) {
            int n = (int) Math.ceil(startAt - songTime());
            float k = (float) (Math.ceil(startAt - songTime()) - (startAt - songTime()));
            tp.setTextAlign(Paint.Align.CENTER);
            if (n > 0 && n < COUNT.length) rockCached(c, COUNT[n], cx, H * 0.45f, 100 * dp, (70 + 30 * (1 - k)) * dp, 0xFFFFFFFF, 0xFFFFA41C, 255, Paint.Align.CENTER);
        }
        if (state == PAUSE) drawPause(c);
        if (state == WAIT) drawWait(c);
        if (state == DONE) drawResults(c);
        if (state == ERROR) drawError(c);
    }

    private static final String[] COUNT = {"", "1", "2", "3", "4", "5"};
    private final Paint beamPaint = new Paint(); // no anti-aliasing: big soft fills are cheaper without it
    private boolean lite; // set when this device can't keep up; drops the costliest effects
    private float drawMs = 16;

    private void drawBeams(Canvas c) {
        if (lite) return;
        Paint p = beamPaint;
        int nl = LIGHTS.length;
        for (int i = 0; i < nl; i++) {
            float lx = W * (i + 0.5f) / nl, ly = trussY + 22 * dp;
            float a = (float) Math.sin(wallT * (0.45f + 0.11f * i) + i * 1.7f) * 0.45f + (i < nl / 2 ? 0.2f : -0.2f);
            float len = H * 1.2f, spread = 0.085f;
            path.reset();
            path.moveTo(lx - 5 * dp, ly);
            path.lineTo(lx + 5 * dp, ly);
            path.lineTo(lx + (float) Math.sin(a + spread) * len, ly + (float) Math.cos(a + spread) * len);
            path.lineTo(lx + (float) Math.sin(a - spread) * len, ly + (float) Math.cos(a - spread) * len);
            path.close();
            p.setColor((LIGHTS[i] & 0xFFFFFF) | ((surgeLeft > 0 ? 0x28 : 0x13) << 24));
            c.drawPath(path, p);
        }
    }

    private void drawHighway(Canvas c, float t, boolean notes) {
        float zf = 1, zb = zBot();
        Chart ch = chart;
        // Surge: the neck's edges burn gold.
        if (surgeLeft > 0) {
            float pulse = 0.6f + 0.4f * (float) Math.sin(wallT * 10);
            p.setStyle(Paint.Style.STROKE);
            for (int side = -1; side <= 1; side += 2) {
                float x0 = xOf(side * bw / 2, zf), x1 = xOf(side * bw / 2, zb);
                p.setStrokeWidth(9 * dp); p.setColor(Color.argb((int) (110 * pulse), 255, 190, 40));
                c.drawLine(x0, yOf(zf), x1, yOf(zb), p);
                p.setStrokeWidth(3 * dp); p.setColor(0xFFFFE9A0);
                c.drawLine(x0, yOf(zf), x1, yOf(zb), p);
            }
        }
        // Frets, one per beat; a heavier one every bar.
        p.setStyle(Paint.Style.STROKE);
        if (notes && ch != null) {
            float[] beats = ch.beats; int nb = ch.nBeats;
            float in = bw * (0.5f - BIND);
            for (int i = 0; i < nb; i++) {
                float z = (beats[i] - t) / view;
                if (z < zb) continue;
                if (z > 1) break;
                float s = sOf(z), y = yOf(z), xl = xOf(-in, z), xr = xOf(in, z);
                float th = Math.min(9 * dp, (i % 4 == 0 ? 4.5f : 3f) * dp * s);
                int a = z > 0.45f ? (int) (255 * (1 - z) / 0.55f) : 255;
                p.setStrokeWidth(th);
                p.setColor(Color.argb(a * 150 / 255, 0, 0, 0)); c.drawLine(xl, y + th * 0.7f, xr, y + th * 0.7f, p);
                p.setColor(Color.argb(a, 146, 150, 158)); c.drawLine(xl, y, xr, y, p);
                p.setStrokeWidth(Math.max(1, th * 0.35f));
                p.setColor(Color.argb(a, 255, 255, 255)); c.drawLine(xl, y - th * 0.22f, xr, y - th * 0.22f, p);
                if (i % 4 == 2 && i + 1 < nb) { // mother-of-pearl inlay between frets
                    float zm = ((beats[i] + beats[i + 1]) / 2 - t) / view;
                    if (zm > zb && zm < 1) {
                        float sm = sOf(zm), ym = yOf(zm), rw = laneW * 0.12f * sm;
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(Color.argb(a * 200 / 255, 232, 226, 214));
                        r.set(cx - rw, ym - rw * 0.55f, cx + rw, ym + rw * 0.55f);
                        c.drawOval(r, p);
                        p.setStyle(Paint.Style.STROKE);
                    }
                }
            }
        }
        // Strings: silver wire, tinted while held. Drawn as hairlines, which software
        // rendering does far faster than thick lines; their shadows are in the background.
        p.setStrokeWidth(0);
        int lines = Math.max(2, Math.round(1.4f * dp));
        for (int l = 0; l < lanes; l++) {
            float off = laneOff(l);
            boolean held = holding[l] != null;
            p.setColor(held ? Skin.lighter(laneColors[l]) : 0xFFC4C8D0);
            int nl = held ? lines + 1 : lines;
            if (stringBuzz[l] > 0.02f) {
                int segs = 12, k4 = 0;
                for (int k = 0; k < segs; k++) {
                    for (int e = 0; e < 2; e++) {
                        int kk = k + e;
                        float z = zf + (zb - zf) * kk / segs, u = kk / (float) segs;
                        float wob = (float) (Math.sin(u * Math.PI) * Math.sin(wallT * 70 + kk * 1.7) * stringBuzz[l] * 4 * dp * sOf(z));
                        buzz[k4++] = xOf(off, z) + wob; buzz[k4++] = yOf(z);
                    }
                }
                for (int i = 0; i < nl; i++) {
                    c.drawLines(buzz, 0, k4, p);
                    for (int j = 0; j < k4; j += 2) buzz[j] += 1;
                }
            } else {
                float x0 = xOf(off, zf), y0 = yOf(zf), x1 = xOf(off, zb), y1 = yOf(zb);
                for (int i = 0; i < nl; i++) c.drawLine(x0 + i, y0, x1 + i, y1, p);
            }
        }
        p.setStrokeWidth(dp);
        // Strike pads.
        for (int l = 0; l < lanes; l++) {
            Bitmap pb = (pressed[l] || padFlash[l] > 0.6f) ? padLit[l] : padIdle[l];
            float x = xOf(laneOff(l), 0), h = pb.getWidth() * 0.72f;
            c.drawBitmap(pb, x - pb.getWidth() / 2f, hitY - h / 2, null);
        }
        if (!notes || ch == null) return;
        // Notes, far ones first.
        Chart.Note[] ns = ch.notes;
        int n = ch.n, last = head;
        while (last < n && ns[last].t < t + view) last++;
        for (int i = last - 1; i >= head; i--) {
            Chart.Note x = ns[i];
            if (x.isHold() && !(x.judged == 2 && x.end < t)) drawTail(c, x, t);
        }
        for (int i = last - 1; i >= head; i--) {
            Chart.Note x = ns[i];
            if (x.judged == 1) continue; // hit notes burst into flame at the pad
            float z = (x.t - t) / view;
            if (z < -0.25f) continue;
            float s = sOf(z), xx = xOf(laneOff(x.lane), z), y = yOf(z);
            float w = laneW * 0.8f * s, hh = w * 100 / 128f;
            int alpha = x.judged == 2 ? 80 : z > 0.85f ? (int) (255 * (1 - z) / 0.15f) : 255;
            alpha = Math.max(0, Math.min(255, alpha));
            if (surgeLeft > 0 && x.judged == 0 && !lite) {
                bp.setAlpha(alpha);
                r.set(xx - w * 0.85f, y - w * 0.85f, xx + w * 0.85f, y + w * 0.85f);
                c.drawBitmap(haloBmp, null, r, bp);
            }
            bp.setAlpha(alpha);
            r.set(xx - w / 2, y - hh * 0.46f, xx + w / 2, y + hh * 0.54f);
            c.drawBitmap(sprites[x.lane], null, r, bp);
        }
        // Flames on hits, and a steady burn while holding.
        for (int l = 0; l < lanes; l++) {
            float age = wallT - flameT[l];
            boolean held = holding[l] != null;
            float k = age < 0.3f ? 1 - age / 0.3f : 0;
            if (k <= 0 && !held) continue;
            float hgt = held && k < 0.5f ? laneW * (0.85f + 0.3f * (float) Math.random()) : laneW * (0.9f + 0.8f * (1 - k));
            int a = held && k < 0.5f ? 220 : (int) (255 * Math.min(1, k * 1.6f));
            float wf = hgt * 0.55f, x = xOf(laneOff(l), 0);
            bp.setAlpha(a);
            r.set(x - wf / 2, hitY - hgt * 0.9f, x + wf / 2, hitY + hgt * 0.1f);
            c.drawBitmap(flameBmp, null, r, bp);
        }
        bp.setAlpha(255);
        // Sparks, as short streaks.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(2.2f * dp);
        for (int i = 0; i < SPARKS; i++) if (sl[i] > 0) {
            p.setColor((sc[i] & 0xFFFFFF) | ((int) Math.min(255, sl[i] * 600) << 24));
            c.drawLine(sx[i], sy[i], sx[i] - svx[i] * 0.022f, sy[i] - svy[i] * 0.022f, p);
        }
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawTail(Canvas c, Chart.Note x, float t) {
        float z0 = Math.max(-0.02f, (Math.max(x.t, x.holding ? t : x.t) - t) / view), z1 = Math.min(1, (x.end - t) / view);
        if (z1 <= z0) return;
        float off = laneOff(x.lane);
        int segs = 14;
        float amp = x.holding ? 0.07f * laneW : 0;
        path.reset();
        for (int k = 0; k <= segs; k++) {
            float z = z0 + (z1 - z0) * k / segs, s = sOf(z), w = laneW * 0.13f * s;
            float wob = amp * s * (float) Math.sin(wallT * 28 + k * 1.3f);
            if (k == 0) path.moveTo(xOf(off, z) - w + wob, yOf(z)); else path.lineTo(xOf(off, z) - w + wob, yOf(z));
        }
        for (int k = segs; k >= 0; k--) {
            float z = z0 + (z1 - z0) * k / segs, s = sOf(z), w = laneW * 0.13f * s;
            float wob = amp * s * (float) Math.sin(wallT * 28 + k * 1.3f);
            path.lineTo(xOf(off, z) + w + wob, yOf(z));
        }
        path.close();
        int col = laneColors[x.lane];
        boolean dim = x.dropped || x.judged == 2;
        p.setStyle(Paint.Style.FILL);
        p.setColor(dim ? 0x60505058 : (x.holding ? Skin.lighter(col) : col));
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * dp);
        p.setColor(dim ? 0x60000000 : 0xC0000000);
        c.drawPath(path, p);
        p.setColor(dim ? 0x30FFFFFF : 0xB0FFFFFF);
        p.setStrokeWidth(1.2f * dp);
        c.drawLine(xOf(off, z0) - laneW * 0.04f * sOf(z0), yOf(z0), xOf(off, z1) - laneW * 0.04f * sOf(z1), yOf(z1), p);
    }

    // ---- HUD, drawn from cached pieces ------------------------------------------------
    // Outlined lettering and the chrome trims are slow to draw in software, so they are
    // rendered once into bitmaps and blitted each frame. Nothing here allocates per frame.
    private Bitmap plateBmp, pauseBmp, dialBmp, tubeBack, tubeFront;
    private int dialLit = -1, dialMult = -1;
    private Shader liquid;
    private final Paint lp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();

    /** One cached piece of outlined text. */
    private static final class Label {
        String s; float size; int top, bottom; Bitmap bmp; float pad, base; int w, h; long used;
    }
    private final ArrayList<Label> labels = new ArrayList<Label>();
    private long labelClock;

    private Label label(String s, float size, int top, int bottom) {
        labelClock++;
        for (int i = 0; i < labels.size(); i++) {
            Label L = labels.get(i);
            if (L.size == size && L.top == top && L.bottom == bottom && L.s.equals(s)) { L.used = labelClock; return L; }
        }
        Label L;
        if (labels.size() < 48) { L = new Label(); labels.add(L); }
        else { // reuse the least recently used one
            L = labels.get(0);
            for (int i = 1; i < labels.size(); i++) if (labels.get(i).used < L.used) L = labels.get(i);
        }
        tp.setTextAlign(Paint.Align.LEFT);
        tp.setTextSize(size);
        float pad = size * 0.2f;
        int w = (int) Math.ceil(tp.measureText(s) + 2 * pad), h = (int) Math.ceil(size * 1.45f);
        if (L.bmp == null || L.bmp.getWidth() < w || L.bmp.getHeight() < h) {
            if (L.bmp != null) L.bmp.recycle();
            L.bmp = Bitmap.createBitmap(Math.max(w, 8), Math.max(h, 8), Bitmap.Config.ARGB_8888);
        } else L.bmp.eraseColor(0);
        L.s = s; L.size = size; L.top = top; L.bottom = bottom; L.pad = pad; L.base = size * 1.02f; L.w = w; L.h = h; L.used = labelClock;
        Skin.rock(new Canvas(L.bmp), tp, op, s, pad, L.base, size, top, bottom, 255);
        return L;
    }

    /** Draws cached outlined text; drawSize lets it pop without re-rendering. */
    private void rockCached(Canvas c, String s, float x, float y, float size, float drawSize, int top, int bottom, int alpha, Paint.Align align) {
        Label L = label(s, size, top, bottom);
        float k = drawSize / size, w = L.w * k;
        float left = align == Paint.Align.CENTER ? x - w / 2 : align == Paint.Align.RIGHT ? x - w + L.pad * k : x - L.pad * k;
        float tt = y - L.base * k;
        lp.setAlpha(Math.max(0, Math.min(255, alpha)));
        src.set(0, 0, L.w, L.h);
        r.set(left, tt, left + w, tt + L.h * k);
        c.drawBitmap(L.bmp, src, r, lp);
    }

    // Score digits: outline and fill images per character, so changing scores cost nothing.
    private static final String SCORE_CHARS = "0123456789,";
    private Bitmap[] glyphLine, glyphFill;
    private float[] glyphAdv;
    private float glyphPad, glyphBase;
    private final char[] scoreChars = new char[16];

    private void makeGlyphs(float size) {
        int n = SCORE_CHARS.length();
        glyphLine = new Bitmap[n]; glyphFill = new Bitmap[n]; glyphAdv = new float[n];
        tp.setTextAlign(Paint.Align.LEFT); tp.setTextSize(size);
        glyphPad = size * 0.2f; glyphBase = size * 1.02f;
        int h = (int) Math.ceil(size * 1.45f);
        for (int i = 0; i < n; i++) {
            String ch = SCORE_CHARS.substring(i, i + 1);
            glyphAdv[i] = tp.measureText(ch);
            int w = (int) Math.ceil(glyphAdv[i] + 2 * glyphPad);
            glyphLine[i] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            glyphFill[i] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas cl = new Canvas(glyphLine[i]), cf = new Canvas(glyphFill[i]);
            op.setTypeface(tp.getTypeface()); op.setTextAlign(Paint.Align.LEFT); op.setTextSize(size);
            op.setStyle(Paint.Style.STROKE); op.setStrokeJoin(Paint.Join.ROUND); op.setStrokeWidth(Math.max(2, size * 0.13f));
            op.setColor(0xAA000000); cl.drawText(ch, glyphPad + size * 0.03f, glyphBase + size * 0.08f, op);
            op.setColor(0xFF0E0806); cl.drawText(ch, glyphPad, glyphBase, op);
            tp.setColor(Color.WHITE);
            tp.setShader(new LinearGradient(0, glyphBase - size * 0.75f, 0, glyphBase, Skin.GOLD_TOP, Skin.GOLD_BOTTOM, Shader.TileMode.CLAMP));
            cf.drawText(ch, glyphPad, glyphBase, tp);
            tp.setShader(null);
        }
    }

    private void drawScore(Canvas c, int value, float x, float y) {
        int n = 0, digits = 0;
        if (value <= 0) scoreChars[n++] = '0';
        while (value > 0) {
            if (digits > 0 && digits % 3 == 0) scoreChars[n++] = ',';
            scoreChars[n++] = (char) ('0' + value % 10); value /= 10; digits++;
        }
        for (int pass = 0; pass < 2; pass++) {
            float cx2 = x;
            for (int i = n - 1; i >= 0; i--) {
                int g = SCORE_CHARS.indexOf(scoreChars[i]);
                c.drawBitmap(pass == 0 ? glyphLine[g] : glyphFill[g], cx2 - glyphPad, y - glyphBase, null);
                cx2 += glyphAdv[g];
            }
        }
    }

    private void makeHud() {
        // Score plate.
        int m = (int) (6 * dp);
        plateBmp = Bitmap.createBitmap((int) (160 * dp) + 2 * m, (int) (46 * dp) + 2 * m, Bitmap.Config.ARGB_8888);
        Skin.plate(new Canvas(plateBmp), qp, new RectF(m, m, m + 160 * dp, m + 46 * dp), dp, true);
        makeGlyphs(25 * dp);
        // Pause button.
        float br = 19 * dp;
        int ps = (int) (2 * br + 6 * dp);
        pauseBmp = Bitmap.createBitmap(ps, ps, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(pauseBmp);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        float bx = ps / 2f - dp, by = ps / 2f - 2 * dp;
        q.setColor(0x90000000); c.drawCircle(bx + dp, by + 2 * dp, br, q);
        q.setShader(Skin.chrome(by - br, by + br)); c.drawCircle(bx, by, br, q); q.setShader(null);
        q.setColor(0xFF141214); c.drawCircle(bx, by, br * 0.74f, q);
        q.setColor(0xFFF0F0F0);
        c.drawRect(bx - 6 * dp, by - 7 * dp, bx - 2 * dp, by + 7 * dp, q);
        c.drawRect(bx + 2 * dp, by - 7 * dp, bx + 6 * dp, by + 7 * dp, q);
        // Multiplier dial (redrawn when the streak changes).
        dialBmp = Bitmap.createBitmap((int) (68 * dp), (int) (68 * dp), Bitmap.Config.ARGB_8888);
        dialLit = -1;
        // Surge tube: the glass behind the liquid, and the rim and caps in front.
        int tw = (int) (30 * dp), th = (int) (118 * dp + 16 * dp);
        tubeBack = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        tubeFront = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        float tx = tw / 2f, top = 8 * dp, bot = th - 8 * dp;
        c = new Canvas(tubeBack);
        q.setColor(0xC0000000); c.drawRoundRect(new RectF(tx - 8 * dp, top, tx + 8 * dp, bot), 8 * dp, 8 * dp, q);
        c = new Canvas(tubeFront);
        q.setColor(0x50FFFFFF); c.drawRect(tx - 5 * dp, top + 6 * dp, tx - 2.5f * dp, bot - 6 * dp, q);
        q.setStyle(Paint.Style.STROKE); q.setStrokeWidth(2 * dp); q.setColor(0xFFB8BCC4);
        c.drawRoundRect(new RectF(tx - 8 * dp, top, tx + 8 * dp, bot), 8 * dp, 8 * dp, q);
        q.setStyle(Paint.Style.FILL);
        for (int e = 0; e < 2; e++) {
            float yy = e == 0 ? top : bot;
            RectF cap = new RectF(tx - 11 * dp, yy - 4 * dp, tx + 11 * dp, yy + 4 * dp);
            q.setShader(Skin.chrome(cap.top, cap.bottom)); c.drawRoundRect(cap, 2 * dp, 2 * dp, q); q.setShader(null);
        }
        liquid = null;
    }

    private void drawDial(int lit, int m) {
        dialBmp.eraseColor(0);
        Canvas c = new Canvas(dialBmp);
        Paint q = qp;
        float x = dialBmp.getWidth() / 2f, y = dialBmp.getHeight() / 2f - 2 * dp;
        q.setStyle(Paint.Style.FILL);
        q.setColor(0xA0000000); c.drawCircle(x + dp, y + 3 * dp, 31 * dp, q);
        q.setShader(Skin.chrome(y - 30 * dp, y + 30 * dp)); c.drawCircle(x, y, 30 * dp, q); q.setShader(null);
        q.setColor(0xFF0E0B0B); c.drawCircle(x, y, 25.5f * dp, q);
        q.setStyle(Paint.Style.STROKE); q.setStrokeWidth(5 * dp);
        RectF a = new RectF(x - 21 * dp, y - 21 * dp, x + 21 * dp, y + 21 * dp);
        for (int k = 0; k < 10; k++) {
            q.setColor(k < lit ? MULT_COLORS[m - 1] : 0xFF2E2828);
            c.drawArc(a, -90 + k * 36 + 4, 28, false, q);
        }
        q.setStyle(Paint.Style.FILL);
    }

    private void drawHud(Canvas c, float t) {
        if (plateBmp == null) makeHud();
        // Song progress along the top edge.
        p.setStyle(Paint.Style.FILL);
        if (duration > 0) {
            float fr = Math.max(0, Math.min(1, t / duration));
            p.setColor(0xC0000000); c.drawRect(0, 0, W, 5 * dp, p);
            p.setColor(0xFFFF8A1A); c.drawRect(0, 0, W * fr, 4 * dp, p);
            p.setColor(0x90FFFFFF); c.drawRect(0, 0, W * fr, 1.3f * dp, p);
        }
        // Score plate.
        float px0 = 10 * dp, py0 = 12 * dp;
        c.drawBitmap(plateBmp, px0 - 6 * dp, py0 - 6 * dp, null);
        drawScore(c, score, px0 + 14 * dp, py0 + 33 * dp);
        sp.setTextAlign(Paint.Align.LEFT);
        if (shortTitle == null) { sp.setTextSize(12 * dp); shortTitle = ellipsize(sp, title, W - 90 * dp); }
        plain(c, shortTitle, px0 + 2 * dp, py0 + 46 * dp + 17 * dp, 12 * dp, 0xFFF0E2C8);
        // Pause button.
        c.drawBitmap(pauseBmp, pauseBtn.centerX() - pauseBmp.getWidth() / 2f + dp, pauseBtn.centerY() - pauseBmp.getHeight() / 2f + 2 * dp, null);
        // Multiplier dial.
        float mx = Math.max(38 * dp, xOf(-bw / 2, 0) - 4 * dp), my = hitY - 104 * dp;
        int m = mult(), lit = m >= 4 ? 10 : combo % 10;
        if (lit != dialLit || m != dialMult) { drawDial(lit, m); dialLit = lit; dialMult = m; }
        c.drawBitmap(dialBmp, mx - dialBmp.getWidth() / 2f, my - dialBmp.getHeight() / 2f + 2 * dp, null);
        rockCached(c, MULT_LABELS[m - 1], mx, my + 8 * dp, 21 * dp, 21 * dp, 0xFFFFFFFF, MULT_COLORS[m - 1], 255, Paint.Align.CENTER);
        if (combo >= 5) {
            if (combo != streakShown) { streakShown = combo; streakText = combo + " STREAK"; }
            sp.setTextAlign(Paint.Align.CENTER);
            plain(c, streakText, mx, my + 47 * dp, 11 * dp, 0xFFFFE0B0);
        }
        // Surge tube.
        float sxp = Math.min(W - 22 * dp, xOf(bw / 2, 0) + 10 * dp), top = hitY - 164 * dp, bot = hitY - 46 * dp;
        boolean ready = surge >= 1 && surgeLeft <= 0;
        float pulse = 0.5f + 0.5f * (float) Math.sin(wallT * 9);
        if (ready || surgeLeft > 0) {
            p.setColor(Color.argb((int) (40 + 90 * pulse), 255, 190, 40));
            r.set(sxp - 14 * dp, top - 8 * dp, sxp + 14 * dp, bot + 8 * dp);
            c.drawRoundRect(r, 14 * dp, 14 * dp, p);
        }
        float tl = sxp - tubeBack.getWidth() / 2f, tt = top - 8 * dp;
        c.drawBitmap(tubeBack, tl, tt, null);
        if (surge > 0) {
            if (liquid == null) liquid = new LinearGradient(0, top, 0, bot, 0xFFFFF4B0, 0xFFFF7A00, Shader.TileMode.CLAMP);
            float fy = bot - 2 * dp - (bot - top - 4 * dp) * surge;
            r.set(sxp - 6 * dp, fy, sxp + 6 * dp, bot - 2 * dp);
            p.setColor(Color.WHITE); p.setShader(liquid); c.drawRect(r, p); p.setShader(null);
            p.setColor(0xA0FFFFFF); c.drawRect(sxp - 6 * dp, fy, sxp + 6 * dp, fy + 1.5f * dp, p);
        }
        c.drawBitmap(tubeFront, tl, tt, null);
        if (ready) {
            rockCached(c, "SURGE!", W - 6 * dp, top - 26 * dp, 15 * dp, 15 * dp, 0xFFFFFFFF, 0xFFFFA41C, (int) (150 + 105 * pulse), Paint.Align.RIGHT);
            sp.setTextAlign(Paint.Align.RIGHT);
            plain(c, "TAP", W - 8 * dp, top - 10 * dp, 11 * dp, 0xFFFFE0A0);
        }
        // Judgement and milestones: cached at their largest size and scaled for the pop.
        float age = wallT - judgeT;
        if (age < 0.55f) {
            float size = (28 + 12 * Math.max(0, 0.12f - age) / 0.12f) * dp;
            rockCached(c, judgeText, cx, hitY - (hitY - topY) * 0.42f, 40 * dp, size, 0xFFFFFFFF, judgeColor, (int) (255 * Math.min(1, (0.55f - age) * 4)), Paint.Align.CENTER);
        }
        float ma = wallT - milestoneT;
        if (ma < 1.4f) {
            float size = (32 + 10 * Math.max(0, 0.15f - ma) / 0.15f) * dp;
            rockCached(c, milestone, cx, topY + 74 * dp, 42 * dp, size, 0xFFFFFFFF, 0xFFFFA41C, (int) (255 * Math.min(1, (1.4f - ma) * 2)), Paint.Align.CENTER);
        }
    }
    private static final String[] MULT_LABELS = {"x1", "x2", "x3", "x4"};
    private String shortTitle, streakText = "";
    private int streakShown = -1;

    /** Dims the stage and draws a riveted metal panel; returns its top edge. */
    private float panel(Canvas c, float w, float h) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xB0000000); c.drawRect(0, 0, W, H, p);
        r.set(cx - w / 2, H / 2f - h / 2, cx + w / 2, H / 2f + h / 2);
        Skin.plate(c, qp, r, dp, true);
        return r.top;
    }

    private void button(Canvas c, RectF b, String s, boolean main) {
        if (main) Skin.gel(c, qp, b, 0xFFFFB040, 0xFFC8300C, 10 * dp, false);
        else Skin.gel(c, qp, b, 0xFF6A6C74, 0xFF26272C, 10 * dp, false);
        sp.setTextAlign(Paint.Align.CENTER);
        sp.setTypeface(Skin.ROCK);
        plain(c, s.toUpperCase(Locale.US), b.centerX(), b.centerY() + 6 * dp, 17 * dp, Color.WHITE);
        sp.setTypeface(Typeface.DEFAULT_BOLD);
    }

    private void drawLoading(Canvas c) {
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(26 * dp);
        rock(c, ellipsize(tp, title, W - 40 * dp), cx, H * 0.36f, 26 * dp, 0xFFFFFFFF, 0xFFC8CCD4, 255);
        sp.setTextAlign(Paint.Align.CENTER);
        if (artist != null) { sp.setTextSize(15 * dp); plain(c, ellipsize(sp, artist, W - 40 * dp), cx, H * 0.36f + 26 * dp, 15 * dp, 0xFFF0D8B8); }
        float fr = analysedFraction();
        float bwid = Math.min(W * 0.7f, 320 * dp), y = H * 0.48f;
        r.set(cx - bwid / 2 - 3 * dp, y - 3 * dp, cx + bwid / 2 + 3 * dp, y + 11 * dp);
        p.setStyle(Paint.Style.FILL);
        p.setShader(Skin.chrome(r.top, r.bottom)); c.drawRoundRect(r, 7 * dp, 7 * dp, p); p.setShader(null);
        r.set(cx - bwid / 2, y, cx + bwid / 2, y + 8 * dp);
        p.setColor(0xFF0C0A0A); c.drawRoundRect(r, 4 * dp, 4 * dp, p);
        if (fr > 0) {
            r.set(cx - bwid / 2, y, cx - bwid / 2 + bwid * fr, y + 8 * dp);
            p.setShader(new LinearGradient(0, y, 0, y + 8 * dp, 0xFFFFE080, 0xFFFF6A00, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, 4 * dp, 4 * dp, p);
            p.setShader(null);
        }
        Features f = feats;
        String s = f != null && f.done ? "Ready" : !prepared ? "Opening the song…" : "Listening to the song… " + Math.round(fr * 100) + "%";
        plain(c, s, cx, y + 36 * dp, 14 * dp, 0xFFFFE8C8);
        plain(c, Chart.NAMES[diff] + " · tap the pads as notes reach them", cx, y + 60 * dp, 12 * dp, 0xFFC8B8A0);
        plain(c, "Hold the pad through long notes", cx, y + 78 * dp, 12 * dp, 0xFFC8B8A0);
    }

    private String ellipsize(Paint pt, String s, float max) {
        if (pt.measureText(s) <= max) return s;
        while (s.length() > 1 && pt.measureText(s + "…") > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    private void drawPause(Canvas c) {
        float w = Math.min(W * 0.8f, 320 * dp), h = 300 * dp;
        float top = panel(c, w, h);
        tp.setTextAlign(Paint.Align.CENTER);
        rock(c, "PAUSED", cx, top + 58 * dp, 32 * dp, Skin.GOLD_TOP, Skin.GOLD_BOTTOM, 255);
        float bw2 = w - 48 * dp, y = top + 90 * dp;
        String[] labels = {"Resume", "Start over", "Songs"};
        for (int i = 0; i < 3; i++) {
            buttons[i].set(cx - bw2 / 2, y + i * 62 * dp, cx + bw2 / 2, y + i * 62 * dp + 50 * dp);
            button(c, buttons[i], labels[i], i == 0);
        }
    }

    private void drawWait(Canvas c) {
        panel(c, Math.min(W * 0.8f, 320 * dp), 130 * dp);
        tp.setTextAlign(Paint.Align.CENTER);
        rock(c, "CATCHING UP…", cx, H / 2f - 6 * dp, 22 * dp, Skin.GOLD_TOP, Skin.GOLD_BOTTOM, 255);
        sp.setTextAlign(Paint.Align.CENTER);
        plain(c, "Still listening to the rest of the song", cx, H / 2f + 22 * dp, 13 * dp, 0xFFF0D8B8);
    }

    private void drawResults(Canvas c) {
        float w = Math.min(W * 0.88f, 360 * dp), h = 440 * dp;
        float top = panel(c, w, h);
        tp.setTextAlign(Paint.Align.CENTER);
        sp.setTextAlign(Paint.Align.CENTER);
        sp.setTextSize(15 * dp);
        plain(c, ellipsize(sp, title, w - 40 * dp), cx, top + 36 * dp, 15 * dp, 0xFFF0D8B8);
        int gc = Store.GRADE_COLORS[finalGrade];
        rock(c, Store.GRADES[finalGrade], cx, top + 132 * dp, 96 * dp, Skin.lighter(gc), gc, 255);
        rock(c, String.format(Locale.US, "%,d", score), cx, top + 176 * dp, 30 * dp, Skin.GOLD_TOP, Skin.GOLD_BOTTOM, 255);
        if (newBest) rock(c, "NEW BEST ON " + Chart.NAMES[diff].toUpperCase(Locale.US) + "!", cx, top + 204 * dp, 15 * dp, 0xFFFFFFFF, 0xFFFFC21A, 255);
        else plain(c, Chart.NAMES[diff], cx, top + 202 * dp, 14 * dp, 0xFFC8B8A0);
        plain(c, String.format(Locale.US, "%d%% accuracy  ·  longest streak %d", Math.round(finalAcc * 100), maxCombo), cx, top + 236 * dp, 15 * dp, 0xFFFFF0DC);
        plain(c, String.format(Locale.US, "Perfect %d   Good %d   OK %d   Missed %d", perfect, good, ok, miss), cx, top + 262 * dp, 14 * dp, 0xFFC8B8A0);
        float bw2 = w - 48 * dp;
        buttons[0].set(cx - bw2 / 2, top + h - 142 * dp, cx + bw2 / 2, top + h - 92 * dp);
        buttons[1].set(cx - bw2 / 2, top + h - 80 * dp, cx + bw2 / 2, top + h - 30 * dp);
        button(c, buttons[0], "Play again", true);
        button(c, buttons[1], "Songs", false);
    }

    private void drawError(Canvas c) {
        panel(c, Math.min(W * 0.86f, 340 * dp), 170 * dp);
        tp.setTextAlign(Paint.Align.CENTER);
        rock(c, "CAN'T PLAY THIS ONE", cx, H / 2f - 26 * dp, 20 * dp, Skin.GOLD_TOP, Skin.GOLD_BOTTOM, 255);
        sp.setTextAlign(Paint.Align.CENTER);
        sp.setTextSize(13 * dp);
        plain(c, ellipsize(sp, error, Math.min(W * 0.8f, 320 * dp)), cx, H / 2f + 4 * dp, 13 * dp, 0xFFFFF0DC);
        plain(c, "Tap to go back", cx, H / 2f + 42 * dp, 13 * dp, 0xFFC8B8A0);
    }
}
