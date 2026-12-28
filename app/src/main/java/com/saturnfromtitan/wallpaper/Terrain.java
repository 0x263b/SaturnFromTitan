package com.saturnfromtitan.wallpaper;

/**
 * Sculpts the mountains: height map, water erosion, shadows, then a rendered picture of each layer.
 * Pure number crunching with no Android classes. The browser preview runs a mechanical translation
 * of this file, so it sticks to simple static methods, primitive types and the helpers at the end.
 *
 * Layers: 0 far range, 1 main mountains and frozen lake, 2 near ledge.
 * Output pixels, low byte first: light, snow potential, coverage (255 land, 178 ice, 0 sky), rock shade.
 */
final class Terrain {
    static final float CAM = 1.6f, FOV = 0.9f, HALF = 1.12f, BOTTOM = -0.75f, TOP = 0.79f;

    // ---- world size of each layer
    static float halfX(int layer) { return layer == 0 ? 27f : layer == 1 ? 15.5f : 4.3f; }
    static float z0(int layer) { return layer == 0 ? 13f : layer == 1 ? 2.15f : 0.85f; }
    static float z1(int layer) { return layer == 0 ? 26.8f : layer == 1 ? 15.6f : 4.2f; }
    static int rows(int layer, int nx) { return fl((z1(layer) - z0(layer)) * nx / (2f * halfX(layer))) + 2; }

    // ---- noise
    static float clamp(float x, float a, float b) { return x < a ? a : x > b ? b : x; }
    static float step01(float a, float b, float x) {
        float t = clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
    static int hash(int x, int y, int s) {
        int h = add(add(imul(x, 374761393), imul(y, 668265263)), imul(s, 2147483647));
        h = imul(h ^ (h >>> 13), 1274126177);
        return h ^ (h >>> 16);
    }
    static float noise(float x, float y, int s) {
        int i = fl(x);
        int j = fl(y);
        float f = x - i;
        float g = y - j;
        float u = f * f * f * (f * (f * 6f - 15f) + 10f);
        float v = g * g * g * (g * (g * 6f - 15f) + 10f);
        int h0 = hash(i, j, s) & 1023;
        int h1 = hash(i + 1, j, s) & 1023;
        int h2 = hash(i, j + 1, s) & 1023;
        int h3 = hash(i + 1, j + 1, s) & 1023;
        float a = COS[h0] * f + SIN[h0] * g;
        float b = COS[h1] * (f - 1f) + SIN[h1] * g;
        float c = COS[h2] * f + SIN[h2] * (g - 1f);
        float d = COS[h3] * (f - 1f) + SIN[h3] * (g - 1f);
        return 1.5f * (a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v);
    }
    static float fbm(float x, float y, int oct, int s) {
        float r = 0f;
        float a = 0.5f;
        for (int o = 0; o < oct; o++) {
            r += a * noise(x, y, s + o);
            float t = x * 1.6f + y * 1.2f;
            y = -x * 1.2f + y * 1.6f;
            x = t;
            a *= 0.5f;
        }
        return r;
    }
    static float ridged(float x, float y, int oct, int s, float gain) {
        float r = 0f;
        float a = 0.5f;
        float w = 1f;
        float q = 0f;
        for (int o = 0; o < oct; o++) {
            float n = 1f - abs(noise(x, y, s + o));
            n = n * n * w;
            w = clamp(n * 1.7f, 0f, 1f);
            r += a * n;
            q += a;
            float t = x * 1.64f + y * 1.23f;
            y = -x * 1.23f + y * 1.64f;
            x = t;
            a *= gain;
        }
        return r / q;
    }
    static float bump(float x, float c, float w) {
        float t = (x - c) / w;
        return exp(-t * t);
    }

    // ---- where the mountains stand. Seed 0 is the hand-placed original.
    static float rnd(int seed, int k, float a, float b) {
        return a + (b - a) * ((hash(k, 7919, seed) >>> 8) & 65535) / 65535f;
    }
    /** Peaks as x, z, height, width, depth, lean, sharpness. */
    static float[] peaks(int layer, int seed) {
        if (seed == 0) {
            if (layer == 0) return new float[]{
                    -7f, 20f, 1.1f, 4f, 3.6f, 0f, 1f, 3f, 20f, 2.0f, 3.5f, 3.6f, 0f, 1f,
                    -17f, 20f, 2.8f, 5f, 3.6f, 0f, 1f, 16f, 20f, 2.6f, 6f, 3.6f, 0f, 1f};
            return new float[]{
                    2.9f, 10.6f, 4.55f, 2.7f, 2.6f, 0.15f, 0.8f, -5.2f, 11.8f, 2.3f, 2.0f, 2.0f, 0f, 1f,
                    -11.5f, 11f, 4.6f, 3.0f, 2.6f, 0f, 1f, 11f, 10.5f, 4.4f, 3.2f, 2.8f, 0f, 1f};
        }
        int n = 6;
        float[] p = new float[n * 7];
        float side = rnd(seed, 1, 0f, 1f) < 0.5f ? -1f : 1f;
        for (int i = 0; i < n; i++) {
            int k = 20 + layer * 100 + i * 10;
            int o = i * 7;
            p[o + 5] = rnd(seed, k + 5, -0.25f, 0.25f);
            p[o + 6] = rnd(seed, k + 6, 0.7f, 1.2f);
            if (layer == 0) {
                p[o] = -20f + i * 8f + rnd(seed, k, -3.5f, 3.5f);
                p[o + 1] = rnd(seed, k + 1, 18.5f, 21f);
                p[o + 2] = rnd(seed, k + 2, 0.2f, 3.6f);
                p[o + 3] = rnd(seed, k + 3, 2.2f, 6f);
                p[o + 4] = 3.6f;
            } else {
                // 0 is the main massif, 1 its rival across the lake, 2 a small outcrop, 3-5 the wings
                float x = i == 0 ? side * rnd(seed, k, 0.2f, 4.2f) : i == 1 ? -side * rnd(seed, k, 2.2f, 6.5f)
                        : i == 2 ? rnd(seed, k, -4.5f, 4.5f) : i == 3 ? rnd(seed, k, -13f, -8.5f)
                        : i == 4 ? rnd(seed, k, 8.5f, 13f) : side * rnd(seed, k, 5f, 8f);
                p[o] = x;
                p[o + 1] = i == 2 ? rnd(seed, k + 1, 7.4f, 9.5f) : rnd(seed, k + 1, 9.4f, 12.4f);
                p[o + 2] = i == 0 ? rnd(seed, k + 2, 2.9f, 5.3f) : i == 1 ? rnd(seed, k + 2, 1.2f, 4.2f)
                        : i == 2 ? rnd(seed, k + 2, 0f, 1.5f) : rnd(seed, k + 2, 1.5f, 5f);
                p[o + 3] = i == 0 ? rnd(seed, k + 3, 1.5f, 3.6f) : i == 2 ? rnd(seed, k + 3, 0.7f, 1.6f)
                        : rnd(seed, k + 3, 1.4f, 3.2f);
                p[o + 4] = i == 2 ? 1.0f : rnd(seed, k + 4, 1.7f, 2.8f);
            }
        }
        return p;
    }
    /** Near ledge: base, left amount, left start, left end, right amount, start, end, dip, dip x, dip width. */
    static float[] ledge(int seed) {
        if (seed == 0) return new float[]{0.50f, 0.62f, -0.2f, -3.2f, 0.65f, 1.0f, 3.6f, 0.10f, 0.5f, 0.9f};
        float c = rnd(seed, 301, -0.7f, 0.7f);
        return new float[]{rnd(seed, 302, 0.36f, 0.62f), rnd(seed, 303, 0f, 1.15f), c - 0.2f, c - rnd(seed, 304, 1.2f, 3f),
                rnd(seed, 305, 0f, 1.15f), c + 0.2f, c + rnd(seed, 306, 1.2f, 3f), rnd(seed, 307, 0f, 0.3f), c, rnd(seed, 308, 0.5f, 1.2f)};
    }

    /**
     * p: 0 mountain height, 1 ruggedness, 2 foreground height, 3 lake size; each 0..1 with 0.5 the original.
     */
    static float scale(float v, float lo, float hi) { return v < 0.5f ? lo + (1f - lo) * v * 2f : 1f + (hi - 1f) * (v - 0.5f) * 2f; }

    // ---- 1. rough shape on a coarse grid, in units of one grid cell
    static void base(float[] g, int nx, int nz, int layer, int seed, float[] p, float[] pk, int j0, int j1) {
        float dx = 2f * halfX(layer) / nx;
        float gain = 0.34f + 0.32f * p[1];
        float jag = scale(p[1], 0.35f, 1.35f);
        float tall = scale(p[0], 0.30f, 1.65f);
        float near = scale(p[2], 0.15f, 1.75f);
        float lake = p[3] < 0.5f ? 0.12f - 1.08f * p[3] : -0.42f - 1.5f * (p[3] - 0.5f);
        int sd = seed * 31;
        for (int j = j0; j < j1; j++) {
            float z = z0(layer) + j * dx;
            for (int i = 0; i < nx; i++) {
                float x = -halfX(layer) + i * dx;
                float wx = x + 0.35f * fbm(x * 0.7f, z * 0.7f, 3, 50 + sd);
                float wz = z + 0.35f * fbm(x * 0.7f + 9f, z * 0.7f, 3, 60 + sd);
                float h = 0f;
                if (layer < 2) {
                    float e = layer == 0 ? 1.7f * bump(z, 20f, 3.6f) : 0f;
                    for (int k = 0; k < pk.length; k += 7) {
                        float b = bump(x - pk[k + 5] * (z - 10f * (2 - layer)), pk[k], pk[k + 3]);
                        if (b > 0.0005f) e += pk[k + 2] * pow(b, pk[k + 6]) * bump(z, pk[k + 1], pk[k + 4]);
                    }
                    e *= layer == 0 ? 0.5f + 0.5f * tall : tall;
                    if (layer == 0) h = e * (0.25f + 0.60f * (1f - jag) + 1.35f * jag * ridged(wx * 0.22f + 3f, wz * 0.22f, 7, 100 + sd, gain)) - 0.35f;
                    else h = e * (0.42f + 0.42f * (1f - jag) + 0.95f * jag * ridged(wx * 0.36f + 1.7f, wz * 0.36f + 4.2f, 8, 200 + sd, gain))
                            + lake + 0.10f * fbm(x * 0.8f, z * 0.8f, 4, 70 + sd);
                } else {
                    float e = pk[0] + pk[1] * step01(pk[2], pk[3], x) + pk[4] * step01(pk[5], pk[6], x) - pk[7] * bump(x, pk[8], pk[9]);
                    float r = ridged(wx * 0.9f + 8.1f, wz * 0.9f + 2.4f, 8, 300 + sd, gain);
                    h = e * near * (0.35f + 0.45f * (1f - jag) + jag * r) * step01(4.2f, 2.8f, z) * (0.72f + 0.28f * step01(1f, 2.6f, z))
                            + 0.12f * fbm(x * 2f, z * 2f, 4, 80 + sd) - 0.9f * step01(2.9f, 4.2f, z);
                }
                g[j * nx + i] = h / dx;
            }
        }
    }

    // ---- 2. rain: droplets run downhill, cutting gullies and dropping silt
    static void erode(float[] g, int nx, int nz, int drops, float amount) {
        int rad = 2;
        int bn = 0;
        float sum = 0f;
        float[] bw = new float[25];
        int[] bo = new int[25];
        for (int j = -rad; j <= rad; j++) for (int i = -rad; i <= rad; i++) {
            float d = rad + 0.3f - sqrt(i * i + j * j);
            if (d > 0f) { bw[bn] = d; bo[bn] = j * nx + i; bn++; sum += d; }
        }
        for (int i = 0; i < bn; i++) bw[i] /= sum;
        int s = 12345;
        for (int k = 0; k < drops; k++) {
            s = add(imul(s, 1664525), 1013904223);
            float x = 5f + ((s >>> 8) / 16777216f) * (nx - 11);
            s = add(imul(s, 1664525), 1013904223);
            float y = 5f + ((s >>> 8) / 16777216f) * (nz - 11);
            float vx = 0f;
            float vy = 0f;
            float v = 1f;
            float w = 1f;
            float sed = 0f;
            for (int l = 0; l < 48; l++) {
                int i = fl(x);
                int j = fl(y);
                float f = x - i;
                float h = y - j;
                int o = j * nx + i;
                float a = g[o];
                float b = g[o + 1];
                float c = g[o + nx];
                float d = g[o + nx + 1];
                float gx = (b - a) * (1f - h) + (d - c) * h;
                float gy = (c - a) * (1f - f) + (d - b) * f;
                float old = (a * (1f - f) + b * f) * (1f - h) + (c * (1f - f) + d * f) * h;
                vx = vx * 0.05f - gx * 0.95f;
                vy = vy * 0.05f - gy * 0.95f;
                float n = sqrt(vx * vx + vy * vy);
                if (n < 0.000001f) break;
                vx /= n;
                vy /= n;
                x += vx;
                y += vy;
                if (x < 4f || y < 4f || x > nx - 5 || y > nz - 5) break;
                float dh = bilinear(g, nx, nz, x, y) - old;
                float cap = max(-dh, 0.01f) * v * w * 3f;
                if (sed > cap || dh > 0f) {
                    float q = dh > 0f ? min(dh, sed) : (sed - cap) * 0.3f;
                    sed -= q;
                    g[o] += q * (1f - f) * (1f - h);
                    g[o + 1] += q * f * (1f - h);
                    g[o + nx] += q * (1f - f) * h;
                    g[o + nx + 1] += q * f * h;
                } else {
                    float q = min((cap - sed) * 0.3f, -dh) * amount;
                    for (int m = 0; m < bn; m++) g[o + bo[m]] -= q * bw[m];
                    sed += q;
                }
                v = min(4f, sqrt(max(0f, v * v - dh * 0.25f)));
                w *= 0.98f;
            }
        }
    }
    static float bilinear(float[] g, int nx, int nz, float x, float z) {
        x = clamp(x, 0f, nx - 1.01f);
        z = clamp(z, 0f, nz - 1.01f);
        int i = fl(x);
        int j = fl(z);
        float f = x - i;
        float h = z - j;
        int o = j * nx + i;
        return (g[o] * (1f - f) + g[o + 1] * f) * (1f - h) + (g[o + nx] * (1f - f) + g[o + nx + 1] * f) * h;
    }

    // ---- 3. full-size grid in world units, with fractured rock added to the steep faces
    static void detail(float[] G, int NX, int NZ, float[] g, int nx, int nz, int layer, int seed, float[] p, int j0, int j1) {
        float DX = 2f * halfX(layer) / NX;
        float cell = 2f * halfX(layer) / nx;
        float r = NX > nx ? nx / (NX * 1f) : 1f;
        float amp = (layer == 0 ? 0.10f : layer == 1 ? 0.085f : 0.060f) * scale(p[1], 0.12f, 1.8f);
        float frq = layer == 0 ? 1.3f : layer == 1 ? 2.2f : 4.5f;
        int sd = 400 + seed * 31;
        for (int j = j0; j < j1; j++) for (int i = 0; i < NX; i++) {
            float x = -halfX(layer) + i * DX;
            float z = z0(layer) + j * DX;
            float gx = i * r;
            float gz = j * r;
            float h = bilinear(g, nx, nz, gx, gz) * cell;
            if (layer == 1 && h < -0.12f) { G[j * NX + i] = 0f; continue; }
            float a = (bilinear(g, nx, nz, gx + 1.5f, gz) - bilinear(g, nx, nz, gx - 1.5f, gz)) / 3f;
            float b = (bilinear(g, nx, nz, gx, gz + 1.5f) - bilinear(g, nx, nz, gx, gz - 1.5f)) / 3f;
            float steep = step01(0.35f, 1.3f, sqrt(a * a + b * b));
            h += amp * (ridged(x * frq + h * 0.9f, z * frq - h * 0.5f, 6, sd, 0.5f) - 0.45f) * (0.18f + steep);
            if (layer == 1) {
                float q = h - 0.05f - 0.02f * noise(x * 3f, z * 3f, 90);
                h = q < 0f ? 0f : q * step01(0f, 0.10f, q);
            }
            G[j * NX + i] = h;
        }
    }

    // ---- 4. shadow height: how high the shade reaches above each point, swept away from the sun
    static void shadow(float[] S, float[] G, int NX, int NZ, float DX) {
        float drop = 0.50f * DX;
        for (int i = 0; i < NX; i++) S[i] = G[i];
        for (int j = 1; j < NZ; j++) {
            int o = j * NX;
            S[o] = G[o];
            for (int i = 1; i < NX; i++) {
                float s = S[o + i - 1] * 0.45f + S[o - NX + i - 1] * 0.55f - drop;
                float h = G[o + i];
                S[o + i] = s > h ? s : h;
            }
        }
    }
    /** Quarter-size average of G, then blurred; used to tell hollows from ridges. */
    static void shrink(float[] q, int qx, int qz, float[] G, int NX) {
        for (int j = 0; j < qz; j++) for (int i = 0; i < qx; i++) {
            float s = 0f;
            for (int b = 0; b < 4; b++) for (int a = 0; a < 4; a++) s += G[(j * 4 + b) * NX + i * 4 + a];
            q[j * qx + i] = s / 16f;
        }
    }
    static void blur(float[] d, float[] s, int nx, int nz, int r) {
        float[] t = new float[nx * nz];
        float k = 1f / (2 * r + 1);
        for (int j = 0; j < nz; j++) {
            float a = 0f;
            int o = j * nx;
            for (int i = -r; i <= r; i++) a += s[o + clampi(i, nx)];
            for (int i = 0; i < nx; i++) {
                t[o + i] = a * k;
                a += s[o + clampi(i + r + 1, nx)] - s[o + clampi(i - r, nx)];
            }
        }
        for (int i = 0; i < nx; i++) {
            float a = 0f;
            for (int j = -r; j <= r; j++) a += t[clampi(j, nz) * nx + i];
            for (int j = 0; j < nz; j++) {
                d[j * nx + i] = a * k;
                a += t[clampi(j + r + 1, nz) * nx + i] - t[clampi(j - r, nz) * nx + i];
            }
        }
    }
    static int clampi(int i, int n) { return i < 0 ? 0 : i >= n ? n - 1 : i; }

    // ---- 5. picture: walk each column of the view front to back, painting what rises into sight
    static void render(int[] out, int W, int H, int ss, float[] G, float[] S, int NX, int NZ,
                       float[] B1, float[] B2, int qx, int qz, int layer, int seed, int x0, int x1) {
        float DX = 2f * halfX(layer) / NX;
        float inv = 1f / DX;
        float r1 = layer == 0 ? 0.13f : layer == 1 ? 0.075f : 0.026f;
        float r2 = r1 * 4.8f;
        float frq = layer == 0 ? 1.3f : layer == 1 ? 2.2f : 4.5f;
        float sf = layer == 2 ? 3.5f : 1.3f;
        float za = z0(layer);
        float zb = z1(layer) - 0.02f;
        int sd = seed * 31;
        float vs = H * ss / (TOP - BOTTOM);
        float[] acc = new float[H * 4];
        int[] cnt = new int[H];
        for (int px = x0; px < x1; px++) {
            for (int i = 0; i < H * 4; i++) acc[i] = 0f;
            for (int i = 0; i < H; i++) cnt[i] = 0;
            for (int sx = 0; sx < ss; sx++) {
                float rx = ((px + (sx + 0.5f) / ss) / W - 0.5f) * 2f * HALF * FOV;
                int done = 0; // sub-rows painted so far, counted from the bottom
                float t = za + 0.01f;
                float py = 0f;
                float pt = t;
                boolean first = true;
                while (t < zb && done < H * ss) {
                    float h = bilinear(G, NX, NZ, (rx * t + halfX(layer)) * inv, (t - za) * inv);
                    float y = ((h - CAM) / (FOV * t) - BOTTOM) * vs;
                    if (y > done + 0.5f) {
                        int end = min(H * ss, fl(y + 0.5f));
                        for (int row = done; row < end; row++) {
                            float m = first ? 1f : clamp((row + 0.5f - py) / max(y - py, 0.001f), 0f, 1f);
                            float tt = pt + (t - pt) * m;
                            int cell = H - 1 - idiv(row, ss);
                            // --- shade this point
                            float x = rx * tt;
                            float fx = (x + halfX(layer)) * inv;
                            float fz = (tt - za) * inv;
                            float hh = bilinear(G, NX, NZ, fx, fz);
                            float a = (bilinear(G, NX, NZ, fx + 1f, fz) - bilinear(G, NX, NZ, fx - 1f, fz)) * 0.5f * inv;
                            float b = (bilinear(G, NX, NZ, fx, fz + 1f) - bilinear(G, NX, NZ, fx, fz - 1f)) * 0.5f * inv;
                            float n = 1f / sqrt(1f + a * a + b * b);
                            float a2 = (bilinear(G, NX, NZ, fx + 4f, fz) - bilinear(G, NX, NZ, fx - 4f, fz)) * 0.125f * inv;
                            float b2 = (bilinear(G, NX, NZ, fx, fz + 4f) - bilinear(G, NX, NZ, fx, fz - 4f)) * 0.125f * inv;
                            float n2 = 1f / sqrt(1f + a2 * a2 + b2 * b2);
                            float c1 = (hh - bilinear(B1, qx, qz, fx * 0.25f - 0.375f, fz * 0.25f - 0.375f)) / r1;
                            float c2 = (hh - bilinear(B2, qx, qz, fx * 0.25f - 0.375f, fz * 0.25f - 0.375f)) / r2;
                            boolean ice = layer == 1 && hh < 0.004f;
                            float shade = bilinear(S, NX, NZ, fx, fz) - hh;
                            float sun = clamp(1f - (shade - 0.3f * DX) / (0.0025f * tt + 1.5f * DX), 0f, 1f);
                            float snow = 0f;
                            if (ice) {
                                snow = 0.47f + 0.65f * fbm(x * 0.9f, tt * 2.2f, 4, 510 + sd);
                                a = 0f;
                                b = 0f;
                                n = 1f;
                            } else {
                                snow = n2 * 0.65f + n * 0.35f + 0.16f * fbm(x * sf, tt * sf, 4, 500 + sd) - c1 * 0.35f
                                        + (layer == 2 ? -0.06f : hh * 0.040f);
                            }
                            float lit = clamp((a * 0.803f + 0.401f + b * 0.441f) * n, 0f, 1f) * sun;
                            float occ = clamp(0.62f + c1 * 0.55f + c2 * 0.35f, 0.12f, 1f) * (0.55f + 0.45f * n);
                            float rock = 0.62f + 0.55f * fbm(x * frq * 2f, hh * frq * 3f + tt * 2f, 3, 520) + 0.25f * noise(x * 0.5f, hh * 2.5f, 530);
                            int o = cell * 4;
                            acc[o] += 0.3f * clamp(occ, 0f, 1f) + 0.7f * clamp(lit * (0.75f + 0.25f * occ) * 1.15f, 0f, 1f);
                            acc[o + 1] += clamp(snow - 0.1f, 0f, 1f);
                            acc[o + 2] += ice ? 0.7f : 1f;
                            acc[o + 3] += clamp(rock, 0f, 1f);
                            cnt[cell]++;
                        }
                        done = end;
                    }
                    first = false;
                    py = y;
                    pt = t;
                    t += max(DX * 0.75f, 0.0009f * t);
                }
            }
            int last = 0;
            int gap = 0;
            for (int row = H - 1; row >= 0; row--) {
                int c = cnt[row];
                int o = row * 4;
                int v = 0;
                if (c > 0) {
                    float k = 255f / c;
                    v = fl(acc[o] * k + 0.5f) | (fl(acc[o + 1] * k + 0.5f) << 8)
                            | (fl(acc[o + 2] * 255f / (ss * ss) + 0.5f) << 16) | (fl(acc[o + 3] * k + 0.5f) << 24);
                    last = v;
                    gap = 0;
                } else if (gap < 3) { // carry the colour a little past the skyline so edges don't darken
                    v = last & ~0xFF0000;
                    gap++;
                }
                out[row * W + px] = v;
            }
        }
    }

    // ---- platform helpers (the preview has its own versions of everything below this line)
    static final float[] COS = new float[1024], SIN = new float[1024];
    static {
        for (int i = 0; i < 1024; i++) {
            COS[i] = (float) Math.cos(i * 2 * Math.PI / 1024);
            SIN[i] = (float) Math.sin(i * 2 * Math.PI / 1024);
        }
    }
    static int fl(float x) { int i = (int) x; return x < i ? i - 1 : i; }
    static int idiv(int a, int b) { return a / b; }
    static int imul(int a, int b) { return a * b; }
    static int add(int a, int b) { return a + b; }
    static int min(int a, int b) { return a < b ? a : b; }
    static float min(float a, float b) { return a < b ? a : b; }
    static float max(float a, float b) { return a > b ? a : b; }
    static float abs(float a) { return a < 0 ? -a : a; }
    static float sqrt(float a) { return (float) Math.sqrt(a); }
    static float exp(float a) { return a < -20f ? 0f : (float) Math.exp(a); }
    static float pow(float a, float b) { return b == 1f ? a : (float) Math.pow(a, b); }

    private Terrain() {}
}
