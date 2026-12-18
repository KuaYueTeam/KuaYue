package cn.kycraft.kuayue.interlocking.signal.turnout;

import java.util.function.DoubleUnaryOperator;

/** Dimensions along the stem. The rail centres approach, cross, then separate. */
record BladeJoints(double toe, double heel, double joint, double travel) {

    // Transverse section, measured outwards from the track axis. Adjacent
    // heads can touch but must never occupy the same strip of metal.
    record Head(double centre, double width) {
        double inside() {
            return centre - width * .5;
        }

        Head seat(double desired, double nextWidth) {
            return new Head(Math.min(desired, inside() - .5 * nextWidth), nextWidth);
        }
    }

    record Frog(double throat, double nose, double fork) {
        private static final double START = 2.75;
        private static final double FLANGEWAY = .25;

        static Frog fit(double width, double length, DoubleUnaryOperator atSpacing) {
            double throat = atSpacing.applyAsDouble(width * START);
            // The common, blunt nose begins at the centreline intersection.
            // Both wings continue alongside it until the two full rails separate.
            double nose = atSpacing.applyAsDouble(0);
            double fork = atSpacing.applyAsDouble(-width);
            if (!(throat > 0 && throat < nose && nose < fork && fork < length)) return null;
            return new Frog(throat, nose, fork);
        }

        // Each wing leaves its approach and runs beside the opposite exit. A
        // quadratic fillet between these two tangents never enters the flangeway.
        // All distances are measured in mean projected head widths.
        record Wing(double shift, double blend) {}

        // Two close crossings can share part of the approach. The preceding
        // nose still owns its full length. Start the following wing flush at
        // that joint, with zero extra slope, and recover its full clearance
        // at the new nose.
        Wing approach(double u, double previousFork, double spacing, double otherWidth) {
            var bend = wing(spacing, otherWidth);
            if (previousFork <= throat || u >= nose) return bend;
            double t = Math.clamp((u - previousFork) / (nose - previousFork), 0, 1);
            double blend = t * t * (3 - 2 * t);
            return new Wing(blend * bend.shift, blend * bend.blend);
        }

        static Wing wing(double spacing, double otherWidth) {
            double offset = (1 + FLANGEWAY) * otherWidth;
            double radius = Math.min(START - offset, 1 + offset);
            double d = offset - spacing;
            if (d <= -radius) return new Wing(0, 0);
            if (d >= radius) return new Wing(d, 1);
            double blend = (d + radius) / (2 * radius);
            return new Wing(.5 * (d + radius) * blend, blend);
        }

        static double projectedWidth(double head, double cosine) {
            return head / Math.max(.45, Math.abs(cosine));
        }

        static double share(double spacing) {
            return Math.clamp((1 - spacing) * .5, .5, 1);
        }
    }

    // Outward clearance is measured on the same wheel side of adjacent paths.
    // No drive can move a toe through the opposite stack of switch rails.
    private static final double THROW = 1.12;

    static double joint(double width) {
        return width * .035;
    }

    static BladeJoints fit(double half, double width, double room, double heel) {
        double joint = joint(width);
        if (width <= 0 || half <= width || room <= width * Frog.FLANGEWAY || heel <= joint)
            return null;
        return new BladeJoints(
                -half * .86, heel, joint, Math.min(width * THROW, room - width * Frog.FLANGEWAY));
    }

    static double clearance(double width) {
        return width * (1 + Frog.FLANGEWAY + THROW);
    }

    private static final double TIP_WIDTH = .24;

    // The tip is thin where the stock rails are still parallel. Widen only
    // as they diverge, so machining the head never displaces the blade.
    static double bladeWidth(double t) {
        double ramp = t * t * (2 - t * t);
        return TIP_WIDTH + (1 - TIP_WIDTH) * ramp;
    }

    static double seatedCentre(double t, double tip, double finish, double slope) {
        double delta = finish - tip;
        if (delta == 0) return tip;
        // Limit the end tangent to the monotone Hermite range. An unrestricted
        // tangent makes a short blade double back before reaching the heel.
        double m = Math.clamp(slope / delta, 0, 3);
        double fraction = t * t * ((3 - 2 * t) - (1 - t) * m);
        if (delta > 0 && slope == 0) fraction = t * t * (2 - t * t);
        return tip + delta * fraction;
    }

    double opening(double u) {
        // The two toes share a bar. Throw falls linearly to zero at the heel.
        return travel * Math.clamp((heel - u) / (heel - toe), 0, 1);
    }

    // A shallow groove leaves the web continuous below the running surface.
    double groove(double u, double localHeel) {
        return Math.max(0, joint - Math.abs(u - localHeel)) * .5;
    }
}
