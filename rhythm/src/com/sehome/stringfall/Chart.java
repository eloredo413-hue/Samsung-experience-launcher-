package com.sehome.stringfall;

/**
 * Turns {@link Features} into notes, as the features arrive.
 *
 * 1. Onset strength: how much louder each band got than in the two granules
 *    before, ignoring bands far below the loudest part of the song.
 * 2. Onsets: peaks of that strength above a local threshold.
 * 3. Beat: the tempo is the strongest repeat of the onset strength over the
 *    last six seconds (70-180 bpm); a grid locks onto onsets near each beat.
 * 4. Notes: onsets kept by difficulty (threshold, spacing, preference for beats),
 *    put on a lane by which bands rose (low sounds left, high sounds right),
 *    strong broad hits become chords, and long ringing sounds become holds.
 *
 * Every step looks at most 3.3 s ahead, so a note is final once the features
 * reach 3.3 s past it, and the game can start before the whole song is read.
 */
public final class Chart {
    public static final int EASY = 0, MEDIUM = 1, HARD = 2;
    public static final String[] NAMES = {"Easy", "Medium", "Hard"};
    private static final float LOOK = 3.3f;
    public static boolean DEBUG = false;

    public static final class Note {
        public float t, end; // seconds; end == t for a tap
        public int lane;
        // Play state, owned by the game thread.
        public int judged;   // 0 not yet, 1 hit, 2 missed
        public boolean holding, dropped;
        public float heldUntil;
        public int grade;
        Note(float t, int lane) { this.t = t; this.end = t; this.lane = lane; }
        public boolean isHold() { return end > t; }
    }

    private final Features f;
    public final int diff, lanes;
    private final float thrK, gap, minHold;

    // Output: appended by the analysis thread, read by the game thread up to n / nBeats.
    public volatile Note[] notes = new Note[512];
    public volatile int n;
    public volatile float[] beats = new float[512];
    public volatile int nBeats;
    /** Notes before this time are final. */
    public volatile float finalUntil;

    // Working state.
    private float[] onset = new float[8192];
    private float[] cent = new float[8192];
    private float[] lowF = new float[8192], highF = new float[8192];
    private float ref = -60;
    private int derived, peaked;
    private int lastG = -100000; // pending (not yet final) note candidates
    private final java.util.ArrayList<Cand> pending = new java.util.ArrayList<Cand>();
    private float period = -1, lastBeat = -1;
    private int tempoAt = 0;
    private final float[] recentC = new float[16];
    private int recentN;
    private final float[] recentS = new float[16];
    private int recentSN;
    private int prevLane = -1, sameRun;
    private float prevC = -1;

    private static final class Cand { int g; float s, c, lo, hi; boolean beat; }

    public Chart(Features f, int diff) {
        this.f = f; this.diff = diff;
        lanes = diff == EASY ? 3 : diff == MEDIUM ? 4 : 5;
        thrK = diff == EASY ? 1.5f : diff == MEDIUM ? 1.0f : 0.6f;
        gap = diff == EASY ? 0.40f : diff == MEDIUM ? 0.21f : 0.12f;
        minHold = diff == EASY ? 0.75f : diff == MEDIUM ? 0.6f : 0.5f;
    }

    // Onsets show up about one granule late in the band energies (measured on a
    // synthesised test song: +15 ms), so times are moved back by that.
    private float time(int g) { return (g - 0.65f) / f.rate; }

    /** Process whatever has arrived. Call from the analysis thread. */
    public void update() {
        boolean done = f.done;
        int c = f.count;
        derive(c);
        int win = Math.round(0.3f * f.rate);
        int upto = done ? c : c - win;
        for (; peaked < upto; peaked++) peak(peaked, c);
        float safe = done ? Float.MAX_VALUE : time(upto) - LOOK;
        finalise(safe, c, done);
        finalUntil = done ? Float.MAX_VALUE : Math.max(0, safe);
    }

    private float[] grow(float[] a, int need) {
        if (need < a.length) return a;
        float[] b = new float[Math.max(need + 1, a.length * 2)];
        System.arraycopy(a, 0, b, 0, a.length);
        return b;
    }

    private void derive(int c) {
        onset = grow(onset, c); cent = grow(cent, c); lowF = grow(lowF, c); highF = grow(highF, c);
        for (int g = derived; g < c; g++) {
            float loud = -200;
            for (int b = 0; b < Features.BANDS; b++) loud = Math.max(loud, f.db(g, b));
            ref = Math.max(loud, ref - 0.06f);
            float sum = 0, wsum = 0, lo = 0, hi = 0;
            if (g >= 2) {
                for (int b = 0; b < Features.BANDS; b++) {
                    float v = f.db(g, b);
                    if (v < ref - 42) continue;
                    float d = v - Math.max(f.db(g - 1, b), f.db(g - 2, b));
                    if (d <= 0) continue;
                    float w = b <= 1 ? 1.3f : b >= 6 ? 0.7f : 1f;
                    d = Math.min(d, 24) * w;
                    sum += d; wsum += d * b;
                    if (b <= 2) lo += d; if (b >= 5) hi += d;
                }
            }
            onset[g] = sum;
            cent[g] = sum > 0 ? wsum / sum : 3.5f;
            lowF[g] = lo; highF[g] = hi;
        }
        derived = c;
    }

    private void peak(int g, int c) {
        if (g < 3) return;
        float v = onset[g];
        if (v < 4) return;
        for (int k = g - 4; k <= g + 4; k++) if (k != g && k >= 0 && k < c && onset[k] > v) return;
        if (g + 1 < c && onset[g + 1] == v) return;
        int a = Math.max(0, g - Math.round(0.5f * f.rate)), b = Math.min(c - 1, g + Math.round(0.2f * f.rate));
        double m = 0, m2 = 0; int k = 0;
        for (int i = a; i <= b; i++) { m += onset[i]; m2 += onset[i] * onset[i]; k++; }
        m /= k; double sd = Math.sqrt(Math.max(0, m2 / k - m * m));
        float thr = (float) (m + thrK * sd) + 2;
        tempo(g);
        float t = time(g);
        boolean onBeat = beatTrack(t, v > m + 1.5 * sd);
        float s = (float) (v - m);
        if (diff == EASY) s *= onBeat ? 1.5f : 0.6f;
        else if (diff == MEDIUM) s *= onBeat ? 1.25f : 0.9f;
        if (v < thr && !(onBeat && diff != EASY && v > m + 0.3 * sd + 2)) return;
        // Find the band centroid around the peak.
        float cc = 0, w = 0, lo = 0, hi = 0;
        for (int i = Math.max(0, g - 1); i <= Math.min(c - 1, g + 1); i++) { cc += cent[i] * onset[i]; w += onset[i]; lo += lowF[i]; hi += highF[i]; }
        Cand cd = new Cand();
        cd.g = g; cd.s = s; cd.c = w > 0 ? cc / w : 3.5f; cd.lo = lo / Math.max(w, 1e-3f); cd.hi = hi / Math.max(w, 1e-3f); cd.beat = onBeat;
        // Spacing: keep the stronger of two candidates that are too close.
        if (!pending.isEmpty()) {
            Cand last = pending.get(pending.size() - 1);
            if (t - time(last.g) < gap) {
                if (s > last.s * 1.15f) pending.set(pending.size() - 1, cd);
                return;
            }
        } else if (time(g) - time(lastG) < gap) return;
        pending.add(cd);
    }

    // Tempo from the autocorrelation of onset strength over the last six seconds.
    private void tempo(int g) {
        if (g - tempoAt < Math.round(2 * f.rate)) return;
        int span = Math.round(6 * f.rate);
        if (g < span) return;
        tempoAt = g;
        int pMin = Math.round(60f / 180 * f.rate), pMax = Math.round(60f / 70 * f.rate);
        double best = 0; int bp = -1;
        double p120 = 0.5 * f.rate;
        for (int p = pMin; p <= pMax; p++) {
            double a = 0;
            for (int i = g - span + p; i <= g; i++) a += onset[i] * onset[i - p];
            double oct = Math.log(p / p120) / Math.log(2);
            a *= Math.exp(-oct * oct / 2);
            if (a > best) { best = a; bp = p; }
        }
        if (bp > 0) {
            // Refine with the neighbours for sub-granule precision.
            float np = bp / f.rate;
            period = period < 0 ? np : period * 0.6f + np * 0.4f;
        }
    }

    // A beat grid that coasts at the tempo and locks onto strong onsets near a beat.
    private boolean beatTrack(float t, boolean strong) {
        if (period <= 0) return false;
        if (lastBeat < 0) { if (strong) { lastBeat = t; addBeat(t); } return strong; }
        while (lastBeat + period * 1.15f < t) { lastBeat += period; addBeat(lastBeat); }
        float next = lastBeat + period;
        float d = t - next;
        if (Math.abs(d) < period * 0.15f) {
            if (strong) { lastBeat = t; addBeat(t); } else { lastBeat = next; addBeat(next); }
            return true;
        }
        float half = lastBeat + period * 0.5f;
        if (Math.abs(t - lastBeat) < period * 0.12f) return true;
        return diff == MEDIUM && Math.abs(t - half) < period * 0.1f;
    }

    private void addBeat(float t) {
        float[] a = beats; int k = nBeats;
        if (k > 0 && t - a[k - 1] < 0.2f) return;
        if (k >= a.length) { float[] b = new float[a.length * 2]; System.arraycopy(a, 0, b, 0, k); beats = a = b; }
        a[k] = t; nBeats = k + 1;
    }

    private void finalise(float safe, int c, boolean done) {
        while (!pending.isEmpty()) {
            Cand cd = pending.get(0);
            float t = time(cd.g);
            if (t > safe) break;
            // The next note is known: anything before t + LOOK is already a candidate.
            pending.remove(0);
            lastG = cd.g;
            place(cd, c);
        }
    }

    private void place(Cand cd, int c) {
        // Lane from the centroid, relative to the range of recent notes.
        recentC[recentN++ % recentC.length] = cd.c;
        int m = Math.min(recentN, recentC.length);
        float lo = 99, hi = -99;
        for (int i = 0; i < m; i++) { lo = Math.min(lo, recentC[i]); hi = Math.max(hi, recentC[i]); }
        if (hi - lo < 1.5f) { float mid = (hi + lo) / 2; lo = mid - 0.75f; hi = mid + 0.75f; }
        float norm = (cd.c - lo) / (hi - lo);
        int lane = Math.min(lanes - 1, Math.max(0, Math.round(norm * (lanes - 1))));
        if (prevLane >= 0) {
            if (lane == prevLane && Math.abs(cd.c - prevC) > 0.5f) lane = step(prevLane, cd.c > prevC ? 1 : -1);
            if (lane == prevLane) { if (++sameRun >= 3) { lane = step(prevLane, prevLane < lanes / 2 ? 1 : -1); sameRun = 0; } }
            else sameRun = 0;
            if (diff == EASY && Math.abs(lane - prevLane) > 1) lane = prevLane + (lane > prevLane ? 1 : -1);
        }
        prevLane = lane; prevC = cd.c;
        // Chords for big, broad hits.
        recentS[recentSN++ % recentS.length] = cd.s;
        int sm = Math.min(recentSN, recentS.length);
        float avg = 0; for (int i = 0; i < sm; i++) avg += recentS[i]; avg /= sm;
        int lane2 = -1;
        float chordK = diff == HARD ? 1.8f : diff == MEDIUM ? 2.6f : 99;
        if (sm >= 4 && cd.s > avg * chordK && cd.lo > 0.15f && cd.hi > 0.1f) {
            lane2 = lane + (lane >= lanes / 2 ? -2 : 2);
            if (lane2 < 0 || lane2 >= lanes) lane2 = -1;
        }
        // Hold while a new sound keeps ringing: follow the band that rose most once the
        // attack is over, taking the quietest of four granules so drum hits on top
        // don't count as ringing.
        int g0 = cd.g;
        float t = time(g0);
        int bb = -1; float rise = 0, body = 0;
        int a0 = Math.round(0.2f * f.rate);
        if (g0 > 4 && g0 + a0 + 3 < c) {
            for (int b = 1; b <= 5; b++) {
                float after = Math.min(f.db(g0 + a0, b), Math.min(f.db(g0 + a0 + 1, b), f.db(g0 + a0 + 2, b)));
                float pre = Math.max(f.db(g0 - 2, b), Math.max(f.db(g0 - 3, b), f.db(g0 - 4, b)));
                if (after - pre > rise && after > ref - 30) { rise = after - pre; bb = b; body = after; }
            }
        }
        float end = t, p0 = body, before = rise;
        if (bb >= 0 && rise > 4) {
            for (int g = g0 + a0 + 3; g < c && time(g) < t + 3f; g++) {
                float lvl = Math.min(f.db(g, bb), Math.min(f.db(g - 1, bb), Math.min(f.db(g - 2, bb), f.db(g - 3, bb))));
                if (lvl < body - 9) break;
                end = time(g);
            }
        }
        if (DEBUG) System.out.printf("hold? t=%.2f band=%d body=%.1f rise=%.1f ring=%.2f%n", t, bb, p0, before, end - t);
        if (end - t >= minHold) {
            // Weaker hits under the hold are dropped; a stronger one cuts it short.
            float absorb = diff == EASY ? 1.2f : diff == MEDIUM ? 1.0f : 0.6f;
            while (!pending.isEmpty() && time(pending.get(0).g) < end - 0.1f && pending.get(0).s < cd.s * absorb) pending.remove(0);
            if (!pending.isEmpty()) end = Math.min(end, time(pending.get(0).g) - 0.15f);
        } else if (!pending.isEmpty()) end = Math.min(end, time(pending.get(0).g) - 0.15f);
        Note a = new Note(t, lane);
        if (end - t >= minHold) a.end = end;
        add(a);
        if (lane2 >= 0) { Note b = new Note(t, lane2); b.end = a.end; add(b); }
    }

    private int step(int lane, int dir) {
        int l = lane + dir;
        if (l < 0 || l >= lanes) l = lane - dir;
        return Math.max(0, Math.min(lanes - 1, l));
    }

    private float mids(int g) {
        float m = -200;
        for (int b = 2; b <= 5; b++) m = Math.max(m, f.db(g, b));
        return m;
    }

    private void add(Note x) {
        Note[] a = notes; int k = n;
        if (k >= a.length) { Note[] b = new Note[a.length * 2]; System.arraycopy(a, 0, b, 0, k); notes = a = b; }
        a[k] = x; n = k + 1;
    }
}
