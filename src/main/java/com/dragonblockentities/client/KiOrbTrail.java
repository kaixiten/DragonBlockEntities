// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

/**
 * Small world-space history, oldest points overwritten first. Rendering the same tick
 * again only moves the interpolated tip. No camera positions or entity references kept.
 */
final class KiOrbTrail {
    private static final int N = 16;
    private final double[] x = new double[N], y = new double[N], z = new double[N];
    private int newest, count, lastTick = Integer.MIN_VALUE;
    private boolean held;
    private int release = Integer.MIN_VALUE;
    private float speed;

    void observe(int tick, boolean charging, double px, double py, double pz) {
        if (charging) {
            held = true;
            count = 0;
            release = Integer.MIN_VALUE;
            lastTick = tick;
            return;
        }
        if (held) {
            if (tick - lastTick <= 2) release = tick;
            held = false;
        }
        if (tick == lastTick && count > 0) return;
        if ((long) tick - lastTick != 1 || !Double.isFinite(px + py + pz)) count = 0;
        lastTick = tick;
        if (!Double.isFinite(px + py + pz)) return;
        speed = 0;
        if (count > 0) {
            double dx = px - x[newest], dy = py - y[newest], dz = pz - z[newest];
            speed = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            // Never bridge a teleport or keep drawing a stationary projectile's last tail.
            if (speed > 12 || speed < .002F) count = 0;
        }
        newest = (newest + 1) % N;
        count = Math.min(N, count + 1);
        x[newest] = px;
        y[newest] = py;
        z[newest] = pz;
    }

    float releaseAge(float age) {
        return release == Integer.MIN_VALUE ? Float.POSITIVE_INFINITY : Math.max(0, age - release);
    }

    /** Walk backward to clip the oldest segment, then emit the surviving points tail first. */
    void append(KiStream stream, double hx, double hy, double hz, float radius) {
        append(stream, hx, hy, hz, radius, false);
    }

    void append(KiStream stream, double hx, double hy, double hz, float radius, boolean rain) {
        double limit = rain ? Math.min(10, 4.5 * speed) : radius * Math.min(4, 3 * speed);
        if (count < 2 || limit < .75 * radius) return;
        double px = hx, py = hy, pz = hz;
        int oldest = newest;
        for (int i = 1; i < count; i++) {
            int j = (newest - i + N) % N;
            double dx = x[j] - px, dy = y[j] - py, dz = z[j] - pz;
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (length > 12) return;
            if (length >= limit) {
                double t = limit / length;
                stream.add(px - hx + t * dx, py - hy + t * dy, pz - hz + t * dz, 1);
                break;
            }
            oldest = j;
            px = x[j];
            py = y[j];
            pz = z[j];
            limit -= length;
        }
        for (int j = oldest; j != newest; j = (j + 1) % N) {
            stream.add(x[j] - hx, y[j] - hy, z[j] - hz, 1);
        }
        stream.add(0, 0, 0, 1);
    }
}
