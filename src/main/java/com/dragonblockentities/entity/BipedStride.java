package com.dragonblockentities.entity;

/** Visual stride in leg lengths. No controller clock or velocity writes. */
final class BipedStride {
    static final String[] JOINTS = {"root", "waist", "right_arm", "left_arm", "right_forearm",
            "left_forearm", "right_leg", "left_leg", "right_knee", "left_knee"};

    static final double MAX_STEP = 5.4; // ordinary ground pursuit, in blocks per tick
    // The last two rows are local hip joint offsets for the rectangular boots.
    final double[][] pose = new double[JOINTS.length + 2][3];
    double phase;
    private double size = 1, split, shoe = 2;

    // Distances in model units. Small and very tall rigs often retain the
    // same display scale but have different pivots and boot dimensions.
    void fit(double thigh, double shin, double depth) {
        size = (thigh + shin) / 12;
        split = (thigh - shin) / (thigh + shin);
        shoe = .5 * depth / size;
    }

    double legLength(double modelScale) {
        return .75 * size * modelScale;
    }
    private double time = -100, x, y, z, run, airStart, touchdown = -100, vertical;
    private double cadence;
    private boolean jumping, reversing, hasSpeed;

    private static double clamp(double x) { return Math.max(0, Math.min(1, x)); }
    private static double smooth(double x) {
        x = clamp(x);
        return x * x * (3 - 2 * x);
    }

    boolean landing(double now) {
        return now >= time && now - time <= 4 && (jumping || now - touchdown < 3.5);
    }

    void reset() {
        time = touchdown = -100;
        jumping = false;
    }

    void sample(double now, double px, double py, double pz, double yaw, double leg,
            double verticalSpeed, boolean airborne, boolean running) {
        double dt = now - time;
        if (dt == 0) return; // Same entity in the colour, outline and shadow passes.
        double dx = px - x, dz = pz - z;
        double distance = Math.hypot(dx, dz);
        boolean cut = dt < 0 || dt > 4 || distance > MAX_STEP * dt + .15 || Math.abs(py - y) > 2.5 * dt + .2;
        if (cut) {
            jumping = reversing = hasSpeed = false;
            touchdown = -100;
            run = running ? 1 : 0;
            vertical = verticalSpeed;
        } else {
            run += ((running ? 1 : 0) - run) * (1 - Math.exp(-dt / 2));
            vertical += (verticalSpeed - vertical) * (1 - Math.exp(-dt));
        }
        double stride = 1.46 + run * 1.62;
        if (!cut && !airborne && !jumping) {
            double a = Math.toRadians(yaw);
            double forward = dz * Math.cos(a) - dx * Math.sin(a);
            if (distance > 1.e-6) reversing = forward < (reversing ? -.12 : -.48) * distance;
            double rate = Math.min(.24, distance / (dt * Math.max(.25, leg) * stride));
            if (reversing) rate = -rate;
            // Integrate the filtered cadence over the entire frame. Sampling a
            // constant-speed actor more often must not change its planted foot.
            if (!hasSpeed) cadence = rate;
            hasSpeed = true;
            double change = (rate - cadence) * (1 - Math.exp(-dt / 1.6));
            double advance = rate * dt - 1.6 * change;
            cadence += change;
            // Never spin the legs at the speed of a superhuman dash.
            phase += Math.copySign(Math.min(.118 * dt, Math.abs(advance)), advance);
            phase -= Math.floor(phase);
        } else {
            hasSpeed = false;
        }
        x = px;
        y = py;
        z = pz;
        time = now;
        if (airborne && !jumping) airStart = now;
        if (!airborne && jumping) touchdown = now;
        jumping = airborne;
        double age = now - touchdown;
        double load = airborne ? 0 : smooth(age / .95) * (1 - smooth((age - .95) / 2.55));
        gait(stride, load);
        double weight = airborne ? smooth((now - airStart + .3) / 2) : 1 - smooth(age / 1.55);
        if (weight > 0) jump(weight);
        pose[0][0] *= size;
        pose[0][1] *= size;
        pose[10][1] *= size;
        pose[11][1] *= size;
    }

    private void gait(double stride, double load) {
        double stance = .58 - .28 * run;
        double step = 2 * Math.PI * (phase - stance * .5);
        double swing = -Math.sin(step), shift = Math.cos(step);
        // The pelvis rises over the planted foot at a walk. Running adds
        // compression on contact and a short flight between the two plants.
        double wave = Math.cos(2 * step);
        double height = 11.8 + .19 * Math.cos(2 * step - .61) - run * (.21 + .36 * wave) - 2.25 * load;
        set(0, .18 * shift * (1 - .5 * run), height - 12, 0);
        set(1, 3 + run * 11 + load * 15 - (.52 + .56 * run) * wave, (5 + 5 * run) * swing, shift * (1.1 + run));
        for (int i = 0; i < 2; i++) {
            int side = i == 0 ? 1 : -1;
            double arm = side * (swing * .945 - shift * .327);
            set(2 + i, 9 + 12 * run + arm * (27 + run * 22) + load * 26,
                    -side * (4 + 4 * run), side * (7 + 6 * run + 14 * load));
            set(4 + i, -22 - 47 * run + arm * (8 + 8 * run), 0, 0);
            double cycle = phase + i * .5;
            leg(i, cycle >= 1 ? cycle - 1 : cycle, stride, stance, height, load);
        }
    }

    private void leg(int i, double t, double stride, double stance, double height, double load) {
        double u = clamp((t - stance) / (1 - stance));
        double forward = stride * (stance * .5 - t + smooth(u));
        double step = 2 * Math.PI * (t - stance * .5);
        double arc = 4 * u * (1 - u);
        // Flex through contact, then let the heel lead the recovery. Specify
        // bend directly so approaching a straight knee cannot snap the joint.
        double knee = 17 + 4 * Math.cos(step + .45) + run * (12 + 12 * Math.sin(step - .48));
        double curl = Math.sin(Math.PI * clamp(1 - (1 - t) / (.56 + .16 * run)));
        knee += (46 + 42 * run) * curl * curl;
        knee += load * Math.max(0, 84 - knee) * .81;
        double half = Math.toRadians(knee * .5);
        double along = Math.cos(half), bend = split * Math.sin(half);
        double span = Math.sqrt(along * along + bend * bend);
        double aim = Math.asin(Math.min(.98, Math.max(-.98, forward / span)));
        double lean = split == 0 ? aim : aim - Math.atan2(bend, along);
        set(6 + i, -Math.toDegrees(lean + half), 0, 0);
        set(8 + i, knee, 0, 0);
        // Let the boot roll from heel to toe under a smooth pelvis. Its
        // lowest corner belongs to this leg, never to the head or shoulders.
        double tilt = Math.sin(half - lean);
        double reach = 12 * span * Math.cos(aim) + shoe * Math.sqrt(tilt * tilt + .000025);
        double free = smooth(u * 4.5) * smooth((1 - u) * 2.85);
        double bias = reach - height;
        double lift = (.985 - .28 * run) * arc * arc;
        double gap = lift - bias;
        set(10 + i, 0, bias + .5 * free * (gap + Math.sqrt(gap * gap + .015)), 0);
    }

    private void set(int index, double x, double y, double z) {
        double[] joint = pose[index];
        joint[0] = x;
        joint[1] = y;
        joint[2] = z;
    }

    private void jump(double weight) {
        double rise = smooth(.5 + vertical * 1.55), tuck = 4 * rise * (1 - rise);
        blend(0, weight, 0, -.35 + tuck * .8, 0);
        blend(1, weight, 12 - 9 * rise, 7 * rise, -3);
        blend(2, weight, -17 - 53 * rise, 2, 42 - 19 * rise);
        blend(3, weight, 6 + 32 * rise, -3, -43 + 22 * rise);
        blend(4, weight, -35 - 22 * rise, 0, 0);
        blend(5, weight, -32 - 17 * rise, 0, 0);
        blend(6, weight, -8 + 22 * rise - 19 * tuck, 3, 8);
        blend(7, weight, -28 - 29 * rise - 26 * tuck, -3, -8);
        blend(8, weight, 25 + 32 * rise + 18 * tuck, 0, 0);
        blend(9, weight, 42 + 29 * rise + 31 * tuck, 0, 0);
        pose[10][1] *= 1 - weight;
        pose[11][1] *= 1 - weight;
    }

    private void blend(int i, double w, double x, double y, double z) {
        double[] a = pose[i];
        set(i, a[0] + (x - a[0]) * w, a[1] + (y - a[1]) * w, a[2] + (z - a[2]) * w);
    }
}
