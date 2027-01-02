package cn.kycraft.kuayue.overhead_line.physics;

import net.minecraft.world.phys.Vec3;

/** Bounded small-deflection form finding used to seed the discrete solver. */
record StaticCableShape(Vec3 from, Vec3 to, Vec3 down, double sag) {
    static StaticCableShape find(Vec3 from, Vec3 to, double restLength, double axialStiffness, double weight) {
        Vec3 delta = to.subtract(from);
        double chord = delta.length();
        double horizontal = Math.hypot(delta.x, delta.z);
        // Project gravity onto the plane perpendicular to the chord. A shortened vertical
        // (or collapsed) span has no preferred buckling direction, so seed it along +X.
        Vec3 down = horizontal > 1.0e-9
                ? new Vec3(delta.x / horizontal * (delta.y / chord), -horizontal / chord,
                        delta.z / horizontal * (delta.y / chord))
                : new Vec3(1, 0, 0);
        if (horizontal <= 1.0e-9 && restLength <= chord) {
            return new StaticCableShape(from, to, down, 0);
        }

        // Find sag s with T*s = W_perpendicular*chord/8 and T = EA * axial strain.
        // The parabolic arc is used here only as a deterministic static approximation.
        double moment = weight * horizontal / 8;
        double low = 0;
        double high = restLength;
        for (int iteration = 0; iteration < 32; iteration++) {
            double mid = (low + high) * 0.5;
            double length = arcLength(chord, mid);
            if (length < restLength || axialStiffness * ((length - restLength) / restLength) * mid < moment) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return new StaticCableShape(from, to, down, (low + high) * 0.5);
    }

    Vec3 at(double station) {
        if (station == 0) return from;
        if (station == 1) return to;
        double t = parameterAtStation(station);
        return from.lerp(to, t).add(down.scale(4 * sag * t * (1 - t)));
    }

    private double parameterAtStation(double station) {
        if (sag == 0 || station == 0.5) return station;
        double chord = from.distanceTo(to);
        if (chord < 1.0e-9) {
            return 0.5 * (1 + Math.copySign(Math.sqrt(Math.abs(2 * station - 1)), station - 0.5));
        }
        double slope = 4 * sag / chord;
        if (slope < 1.0e-3) return station;
        // The material stations are distributed by arc length, so a seed for a shortened
        // span does not artificially overstretch the end links while leaving its centre loose.
        double target = arcIntegral(slope) * Math.abs(2 * station - 1);
        double low = 0;
        double high = slope;
        for (int i = 0; i < 24; i++) {
            double mid = (low + high) * 0.5;
            if (arcIntegral(mid) < target) low = mid;
            else high = mid;
        }
        return 0.5 * (1 + Math.copySign((low + high) / (2 * slope), station - 0.5));
    }

    private static double arcLength(double chord, double sag) {
        if (chord < 1.0e-9) return 2 * sag;
        double slope = 4 * sag / chord;
        if (slope < 1.0e-3) return chord * (1 + slope * slope / 6);
        return 0.5 * chord * arcIntegral(slope) / slope;
    }

    private static double arcIntegral(double slope) {
        double root = Math.hypot(1, slope);
        return slope * root + Math.log(slope + root);
    }
}
