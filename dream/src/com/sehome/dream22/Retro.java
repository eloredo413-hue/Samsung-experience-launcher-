package com.sehome.dream22;

import java.util.Random;

/**
 * Filters that make a picture look like AI art from 2022: the smeary, melted look of the
 * small "mini" models, painterly dreamy art, early diffusion's wobbly detail, and the
 * psychedelic repeating textures of VQGAN+CLIP. Pure Java on ARGB pixels, so it runs the
 * same on a phone and on a desktop.
 */
final class Retro {
    private Retro() {}

    static final int MINI = 0, DREAMY = 1, DIFFUSION = 2, CLIP = 3;
    static final String[] NAMES = {"Mini grid", "Dreamy v3", "Diffusion 1.4", "CLIP dream"};
    static final String[] ABOUT = {
            "Nine smeary 256 px tries, like the free mini models of mid-2022",
            "Soft, ornate digital painting, mid-2022",
            "Wobbly detail and that \"trending on artstation\" look, Aug 2022",
            "Psychedelic, repeating VQGAN+CLIP textures, early 2022",
    };
    /** Words people added to every prompt in 2022, one set per style. */
    static final String[] SUFFIX = {
            "",
            ", ornate, dreamy, painterly digital painting, soft volumetric light, intricate, highly detailed concept art",
            ", trending on artstation, highly detailed, sharp focus, 4k, octane render, unreal engine",
            ", psychedelic, intricate fractal patterns, vivid colors, trending on artstation, unreal engine",
    };
    /** Size to ask the drawing service for (a little taller, so the bottom can be cropped). */
    static int requestSize(int style) { return style == MINI ? 768 : 512; }

    /** A picture as ARGB pixels. */
    static final class Img {
        final int w, h;
        final int[] p;
        Img(int w, int h) { this.w = w; this.h = h; p = new int[w * h]; }
        Img(int w, int h, int[] p) { this.w = w; this.h = h; this.p = p; }
    }

    /** JPEG compression, supplied by the platform (Android's Bitmap, or ImageIO on a desktop). */
    interface Jpeg { Img roundTrip(Img im, int quality); }

    /** Progress, from 0 to 1. */
    interface Progress { void at(float f); }

    // ---- styles -------------------------------------------------------------------------

    static Img apply(int style, Img src, long seed, Jpeg jpeg, Progress pr) {
        switch (style) {
            case MINI: return mini(src, seed, jpeg, pr);
            case DREAMY: return dreamy(src, seed, jpeg, pr);
            case DIFFUSION: return diffusion(src, seed, jpeg, pr);
            default: return clip(src, seed, jpeg, pr);
        }
    }

    static Img mini(Img src, long seed, Jpeg jpeg, Progress pr) {
        Random rnd = new Random(seed);
        Img[] tiles = new Img[9];
        int n = Math.min(src.w, src.h);
        for (int i = 0; i < 9; i++) {
            float sz = i == 0 ? 1f : 0.5f + 0.42f * rnd.nextFloat();
            int cw = Math.max(16, (int) (n * sz));
            int x = (int) ((src.w - cw) * rnd.nextFloat()), y = (int) ((src.h - cw) * rnd.nextFloat());
            Img t = crop(src, x, y, cw, cw, i > 0 && rnd.nextBoolean());
            t = resize(t, 104, 104);                       // the mini models only had this much detail
            t = warp(t, 3.2f, 13, seed * 31 + i, 2);        // ...and it melted
            t = resize(t, 256, 256);
            t = kuwahara(t, 2);                             // smudgy brush texture
            float warm = rnd.nextFloat() - 0.5f;
            grade(t, 0.8f + 0.18f * rnd.nextFloat(), 0.9f, 1.03f);
            tint(t, warm > 0 ? 255 : 150, 200, warm > 0 ? 150 : 255, Math.abs(warm) * 0.12f);
            grain(t, 0.025f, seed + i, true);
            tiles[i] = jpeg != null ? jpeg.roundTrip(t, 55) : t;
            if (pr != null) pr.at((i + 1) / 9f);
        }
        return grid(tiles, 256, 6, 0xFFF4F4F4);
    }

    static Img dreamy(Img src, long seed, Jpeg jpeg, Progress pr) {
        Img im = resize(src, 512, 512);
        im = warp(im, 3f, 70, seed, 3);
        if (pr != null) pr.at(0.2f);
        im = kuwahara(im, 3);
        if (pr != null) pr.at(0.6f);
        glow(im, blur(im, 10), 0.28f);
        grade(im, 1.14f, 1.06f, 1.0f);
        splitTone(im, 0xFF14465A, 0xFFFFB46E, 0.2f);
        vignette(im, 0.38f);
        grain(im, 0.025f, seed, false);
        if (pr != null) pr.at(0.9f);
        return jpeg != null ? jpeg.roundTrip(im, 82) : im;
    }

    static Img diffusion(Img src, long seed, Jpeg jpeg, Progress pr) {
        Img im = resize(src, 512, 512);
        im = warp(im, 5f, 28, seed, 2);      // the local wobble that melted hands and faces
        if (pr != null) pr.at(0.3f);
        im = warp(im, 1.6f, 6, seed + 1, 1);  // and turned fine detail to mush
        if (pr != null) pr.at(0.6f);
        unsharp(im, blur(im, 2), 0.75f);
        grade(im, 1.06f, 1.08f, 0.98f);
        tint(im, 150, 175, 135, 0.05f);
        grain(im, 0.03f, seed, true);
        if (pr != null) pr.at(0.9f);
        return jpeg != null ? jpeg.roundTrip(im, 72) : im;
    }

    static Img clip(Img src, long seed, Jpeg jpeg, Progress pr) {
        Img im = resize(src, 256, 256);
        im = mixTiled(im, 0.3f);              // motifs repeated all over, like VQGAN's codebook
        im = warp(im, 2.5f, 22, seed, 2);
        im = warp(im, 0.9f, 9, seed + 5, 1);
        im = kuwahara(im, 1);
        if (pr != null) pr.at(0.5f);
        unsharp(im, blur(im, 2), 1.6f);       // crunchy high-frequency detail
        grade(im, 1.65f, 1.15f, 1.02f);
        posterize(im, 24);
        im = resize(im, 480, 480);
        unsharp(im, blur(im, 1), 0.8f);
        if (pr != null) pr.at(0.9f);
        return jpeg != null ? jpeg.roundTrip(im, 76) : im;
    }

    // ---- building blocks --------------------------------------------------------------

    static int clamp(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

    static Img crop(Img s, int x, int y, int w, int h, boolean mirror) {
        Img o = new Img(w, h);
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++)
                o.p[j * w + i] = s.p[(y + j) * s.w + x + (mirror ? w - 1 - i : i)];
        return o;
    }

    /** Bilinear resize; big reductions average blocks first so nothing shimmers. */
    static Img resize(Img s, int w, int h) {
        while (s.w >= w * 2 && s.h >= h * 2) s = half(s);
        Img o = new Img(w, h);
        float sx = (float) s.w / w, sy = (float) s.h / h;
        for (int j = 0; j < h; j++) {
            float fy = (j + 0.5f) * sy - 0.5f;
            for (int i = 0; i < w; i++) o.p[j * w + i] = sample(s, (i + 0.5f) * sx - 0.5f, fy);
        }
        return o;
    }

    private static Img half(Img s) {
        int w = s.w / 2, h = s.h / 2;
        Img o = new Img(w, h);
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                int a = s.p[2 * j * s.w + 2 * i], b = s.p[2 * j * s.w + 2 * i + 1];
                int c = s.p[(2 * j + 1) * s.w + 2 * i], d = s.p[(2 * j + 1) * s.w + 2 * i + 1];
                int r = (((a >> 16) & 255) + ((b >> 16) & 255) + ((c >> 16) & 255) + ((d >> 16) & 255)) >> 2;
                int g = (((a >> 8) & 255) + ((b >> 8) & 255) + ((c >> 8) & 255) + ((d >> 8) & 255)) >> 2;
                int bl = ((a & 255) + (b & 255) + (c & 255) + (d & 255)) >> 2;
                o.p[j * w + i] = 0xFF000000 | (r << 16) | (g << 8) | bl;
            }
        return o;
    }

    /** Bilinear sample with the edges clamped. */
    static int sample(Img s, float x, float y) {
        if (x < 0) x = 0; if (y < 0) y = 0;
        if (x > s.w - 1) x = s.w - 1; if (y > s.h - 1) y = s.h - 1;
        int x0 = (int) x, y0 = (int) y, x1 = Math.min(x0 + 1, s.w - 1), y1 = Math.min(y0 + 1, s.h - 1);
        float fx = x - x0, fy = y - y0;
        int a = s.p[y0 * s.w + x0], b = s.p[y0 * s.w + x1], c = s.p[y1 * s.w + x0], d = s.p[y1 * s.w + x1];
        float w00 = (1 - fx) * (1 - fy), w10 = fx * (1 - fy), w01 = (1 - fx) * fy, w11 = fx * fy;
        int r = (int) (((a >> 16) & 255) * w00 + ((b >> 16) & 255) * w10 + ((c >> 16) & 255) * w01 + ((d >> 16) & 255) * w11 + 0.5f);
        int g = (int) (((a >> 8) & 255) * w00 + ((b >> 8) & 255) * w10 + ((c >> 8) & 255) * w01 + ((d >> 8) & 255) * w11 + 0.5f);
        int bl = (int) ((a & 255) * w00 + (b & 255) * w10 + (c & 255) * w01 + (d & 255) * w11 + 0.5f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static float hash(int x, int y, long seed) {
        int h = x * 374761393 + y * 668265263 + (int) (seed * 1442695041L) + (int) (seed >>> 32);
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFF) / 32767.5f - 1f;
    }

    /** Smooth value noise in [-1, 1]. */
    static float noise(float x, float y, long seed) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = x - ix, fy = y - iy;
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy);
        float a = hash(ix, iy, seed), b = hash(ix + 1, iy, seed), c = hash(ix, iy + 1, seed), d = hash(ix + 1, iy + 1, seed);
        return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy;
    }

    /** Pushes pixels around along a smooth random field: the "melted" look. */
    static Img warp(Img s, float amp, float cell, long seed, int octaves) {
        Img o = new Img(s.w, s.h);
        for (int j = 0; j < s.h; j++)
            for (int i = 0; i < s.w; i++) {
                float dx = 0, dy = 0, k = 1, norm = 0;
                for (int oc = 0; oc < octaves; oc++) {
                    float f = (1 << oc) / cell;
                    dx += noise(i * f, j * f, seed + oc * 7) * k;
                    dy += noise(i * f + 31.7f, j * f + 17.3f, seed + oc * 7 + 3) * k;
                    norm += k; k *= 0.5f;
                }
                o.p[j * s.w + i] = sample(s, i + amp * dx / norm * 1.6f, j + amp * dy / norm * 1.6f);
            }
        return o;
    }

    /** Kuwahara filter: flat, brushy patches with sharp edges, like oil paint. */
    static Img kuwahara(Img s, int r) {
        int w = s.w, h = s.h, W = w + 1;
        int[] sr = new int[W * (h + 1)], sg = new int[W * (h + 1)], sb = new int[W * (h + 1)], sl = new int[W * (h + 1)];
        long[] sq = new long[W * (h + 1)];
        for (int j = 0; j < h; j++) {
            int rr = 0, gg = 0, bb = 0, ll = 0; long qq = 0;
            for (int i = 0; i < w; i++) {
                int c = s.p[j * w + i];
                int cr = (c >> 16) & 255, cg = (c >> 8) & 255, cb = c & 255, cl = (cr * 77 + cg * 151 + cb * 28) >> 8;
                rr += cr; gg += cg; bb += cb; ll += cl; qq += cl * cl;
                int k = (j + 1) * W + i + 1, u = j * W + i + 1;
                sr[k] = sr[u] + rr; sg[k] = sg[u] + gg; sb[k] = sb[u] + bb; sl[k] = sl[u] + ll; sq[k] = sq[u] + qq;
            }
        }
        Img o = new Img(w, h);
        int[] qx0 = new int[4], qy0 = new int[4], qx1 = new int[4], qy1 = new int[4];
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                qx0[0] = i - r; qx1[0] = i; qy0[0] = j - r; qy1[0] = j;
                qx0[1] = i; qx1[1] = i + r; qy0[1] = j - r; qy1[1] = j;
                qx0[2] = i - r; qx1[2] = i; qy0[2] = j; qy1[2] = j + r;
                qx0[3] = i; qx1[3] = i + r; qy0[3] = j; qy1[3] = j + r;
                double best = Double.MAX_VALUE;
                int br = 0, bg = 0, bbl = 0;
                for (int q = 0; q < 4; q++) {
                    int x0 = Math.max(0, qx0[q]), y0 = Math.max(0, qy0[q]), x1 = Math.min(w - 1, qx1[q]) + 1, y1 = Math.min(h - 1, qy1[q]) + 1;
                    int a = y0 * W + x0, b = y0 * W + x1, c = y1 * W + x0, d = y1 * W + x1;
                    int n = (x1 - x0) * (y1 - y0);
                    double ml = (double) (sl[d] - sl[b] - sl[c] + sl[a]) / n;
                    double var = (double) (sq[d] - sq[b] - sq[c] + sq[a]) / n - ml * ml;
                    if (var < best) {
                        best = var;
                        br = (sr[d] - sr[b] - sr[c] + sr[a]) / n; bg = (sg[d] - sg[b] - sg[c] + sg[a]) / n; bbl = (sb[d] - sb[b] - sb[c] + sb[a]) / n;
                    }
                }
                o.p[j * w + i] = 0xFF000000 | (br << 16) | (bg << 8) | bbl;
            }
        return o;
    }

    /** Box blur, run twice (close to a Gaussian). */
    static Img blur(Img s, int r) {
        Img a = boxH(s, r);
        a = boxV(a, r);
        a = boxH(a, r);
        return boxV(a, r);
    }

    private static Img boxH(Img s, int r) {
        Img o = new Img(s.w, s.h);
        int n = 2 * r + 1;
        for (int j = 0; j < s.h; j++) {
            int rr = 0, gg = 0, bb = 0, row = j * s.w;
            for (int k = -r; k <= r; k++) {
                int c = s.p[row + Math.max(0, Math.min(s.w - 1, k))];
                rr += (c >> 16) & 255; gg += (c >> 8) & 255; bb += c & 255;
            }
            for (int i = 0; i < s.w; i++) {
                o.p[row + i] = 0xFF000000 | ((rr / n) << 16) | ((gg / n) << 8) | (bb / n);
                int out = s.p[row + Math.max(0, i - r)], in = s.p[row + Math.min(s.w - 1, i + r + 1)];
                rr += ((in >> 16) & 255) - ((out >> 16) & 255); gg += ((in >> 8) & 255) - ((out >> 8) & 255); bb += (in & 255) - (out & 255);
            }
        }
        return o;
    }

    private static Img boxV(Img s, int r) {
        Img o = new Img(s.w, s.h);
        int n = 2 * r + 1;
        for (int i = 0; i < s.w; i++) {
            int rr = 0, gg = 0, bb = 0;
            for (int k = -r; k <= r; k++) {
                int c = s.p[Math.max(0, Math.min(s.h - 1, k)) * s.w + i];
                rr += (c >> 16) & 255; gg += (c >> 8) & 255; bb += c & 255;
            }
            for (int j = 0; j < s.h; j++) {
                o.p[j * s.w + i] = 0xFF000000 | ((rr / n) << 16) | ((gg / n) << 8) | (bb / n);
                int out = s.p[Math.max(0, j - r) * s.w + i], in = s.p[Math.min(s.h - 1, j + r + 1) * s.w + i];
                rr += ((in >> 16) & 255) - ((out >> 16) & 255); gg += ((in >> 8) & 255) - ((out >> 8) & 255); bb += (in & 255) - (out & 255);
            }
        }
        return o;
    }

    static void unsharp(Img s, Img blurred, float amt) {
        for (int k = 0; k < s.p.length; k++) {
            int c = s.p[k], b = blurred.p[k];
            int r = clamp((int) (((c >> 16) & 255) + amt * (((c >> 16) & 255) - ((b >> 16) & 255))));
            int g = clamp((int) (((c >> 8) & 255) + amt * (((c >> 8) & 255) - ((b >> 8) & 255))));
            int bl = clamp((int) ((c & 255) + amt * ((c & 255) - (b & 255))));
            s.p[k] = 0xFF000000 | (r << 16) | (g << 8) | bl;
        }
    }

    /** Saturation, contrast (around mid grey) and brightness. */
    static void grade(Img s, float sat, float contrast, float bright) {
        for (int k = 0; k < s.p.length; k++) {
            int c = s.p[k];
            float r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            float l = 0.3f * r + 0.59f * g + 0.11f * b;
            r = l + (r - l) * sat; g = l + (g - l) * sat; b = l + (b - l) * sat;
            r = ((r - 128) * contrast + 128) * bright; g = ((g - 128) * contrast + 128) * bright; b = ((b - 128) * contrast + 128) * bright;
            s.p[k] = 0xFF000000 | (clamp((int) r) << 16) | (clamp((int) g) << 8) | clamp((int) b);
        }
    }

    static void tint(Img s, int tr, int tg, int tb, float amt) {
        for (int k = 0; k < s.p.length; k++) {
            int c = s.p[k];
            int r = (int) (((c >> 16) & 255) * (1 - amt) + tr * amt), g = (int) (((c >> 8) & 255) * (1 - amt) + tg * amt), b = (int) ((c & 255) * (1 - amt) + tb * amt);
            s.p[k] = 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
        }
    }

    /** Cool shadows, warm highlights. */
    static void splitTone(Img s, int shadow, int light, float amt) {
        for (int k = 0; k < s.p.length; k++) {
            int c = s.p[k];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            float l = (0.3f * r + 0.59f * g + 0.11f * b) / 255f;
            int t = l < 0.5f ? shadow : light;
            float a = amt * Math.abs(l - 0.5f) * 2;
            r = (int) (r * (1 - a) + ((t >> 16) & 255) * a); g = (int) (g * (1 - a) + ((t >> 8) & 255) * a); b = (int) (b * (1 - a) + (t & 255) * a);
            s.p[k] = 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
        }
    }

    static void vignette(Img s, float amt) {
        float cx = s.w / 2f, cy = s.h / 2f, rr = cx * cx + cy * cy;
        for (int j = 0; j < s.h; j++)
            for (int i = 0; i < s.w; i++) {
                float d = ((i - cx) * (i - cx) + (j - cy) * (j - cy)) / rr;
                float f = 1 - amt * d * d * 1.6f;
                int k = j * s.w + i, c = s.p[k];
                s.p[k] = 0xFF000000 | (clamp((int) (((c >> 16) & 255) * f)) << 16) | (clamp((int) (((c >> 8) & 255) * f)) << 8) | clamp((int) ((c & 255) * f));
            }
    }

    /** Screen-blends a blurred copy on top: soft bloom. */
    static void glow(Img s, Img blurred, float amt) {
        for (int k = 0; k < s.p.length; k++) {
            int c = s.p[k], b = blurred.p[k];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
            int r2 = 255 - (255 - r) * (255 - ((b >> 16) & 255)) / 255, g2 = 255 - (255 - g) * (255 - ((b >> 8) & 255)) / 255, b2 = 255 - (255 - bl) * (255 - (b & 255)) / 255;
            s.p[k] = 0xFF000000 | (clamp((int) (r + (r2 - r) * amt)) << 16) | (clamp((int) (g + (g2 - g) * amt)) << 8) | clamp((int) (bl + (b2 - bl) * amt));
        }
    }

    static void grain(Img s, float amt, long seed, boolean chroma) {
        Random rnd = new Random(seed ^ 0x5DEECE66DL);
        for (int k = 0; k < s.p.length; k++) {
            int c = s.p[k];
            int n = (int) (rnd.nextGaussian() * amt * 255);
            int nr = chroma ? (int) (rnd.nextGaussian() * amt * 255) : n, nb = chroma ? (int) (rnd.nextGaussian() * amt * 255) : n;
            s.p[k] = 0xFF000000 | (clamp(((c >> 16) & 255) + nr) << 16) | (clamp(((c >> 8) & 255) + n) << 8) | clamp((c & 255) + nb);
        }
    }

    static void posterize(Img s, int levels) {
        float step = 255f / (levels - 1);
        for (int k = 0; k < s.p.length; k++) {
            int c = s.p[k];
            int r = Math.round(Math.round(((c >> 16) & 255) / step) * step), g = Math.round(Math.round(((c >> 8) & 255) / step) * step), b = Math.round(Math.round((c & 255) / step) * step);
            s.p[k] = 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
        }
    }

    /** Blends in the picture itself, shrunk and tiled with mirroring: repeated motifs. */
    static Img mixTiled(Img s, float amt) {
        Img o = new Img(s.w, s.h);
        int hw = s.w / 2, hh = s.h / 2;
        Img small = resize(s, hw, hh);
        for (int j = 0; j < s.h; j++)
            for (int i = 0; i < s.w; i++) {
                int ti = i % hw, tj = j % hh;
                if ((i / hw) % 2 == 1) ti = hw - 1 - ti;
                if ((j / hh) % 2 == 1) tj = hh - 1 - tj;
                int c = s.p[j * s.w + i], t = small.p[tj * hw + ti];
                int r = (int) (((c >> 16) & 255) * (1 - amt) + ((t >> 16) & 255) * amt);
                int g = (int) (((c >> 8) & 255) * (1 - amt) + ((t >> 8) & 255) * amt);
                int b = (int) ((c & 255) * (1 - amt) + (t & 255) * amt);
                o.p[j * s.w + i] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        return o;
    }

    static Img grid(Img[] tiles, int tile, int gap, int bg) {
        int n = 3, size = n * tile + (n + 1) * gap;
        Img o = new Img(size, size);
        java.util.Arrays.fill(o.p, bg);
        for (int k = 0; k < tiles.length; k++) {
            int ox = gap + (k % n) * (tile + gap), oy = gap + (k / n) * (tile + gap);
            Img t = tiles[k];
            for (int j = 0; j < tile; j++) System.arraycopy(t.p, j * t.w, o.p, (oy + j) * size + ox, tile);
        }
        return o;
    }
}
