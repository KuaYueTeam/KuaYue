package cn.kycraft.kuayue.overhead_line.block.support;

import java.util.List;

/** SI units. Small-sag parabola with distributed vertical load per horizontal metre. */
public final class Tension {
    public static final double G = 9.80665;
    public record Wire(double kgM, double target, double min, double max, double ea, double alpha) {
        public Wire {
            if (!(kgM > 0 && kgM < 100 && min > 0 && min <= target && target <= max
                    && max < 1e7 && ea > max && ea < 1e12 && alpha >= 0 && alpha < .01))
                throw new IllegalArgumentException("wire");
        }
    }
    public record Equipment(double stone, double iron, double thickness, double diameter,
                            double rod, double tray, double mount, double ratio, double travel,
                            int capacity, double rating, double insulator, double radius,
                            Wire contact, Wire messenger) {
        public Equipment {
            for (double v : new double[]{stone,iron,thickness,diameter,rod,tray,mount,ratio,travel,rating,insulator,radius})
                if (!(v > 0 && v < 1e7)) throw new IllegalArgumentException("equipment");
            if (capacity < 1 || capacity > 64 || thickness*capacity > 1.125 || diameter > .7
                    || ratio > 10 || travel > 64 || contact == null || messenger == null)
                throw new IllegalArgumentException("limits");
        }
        public double mass(boolean steel, int n) { return rod + tray + n * (steel ? iron : stone); }
        public double ideal(boolean steel, int n) { return mass(steel,n)*G*ratio; }
        public int recommend(Wire wire, boolean steel) {
            int best = -1;
            double error = Double.POSITIVE_INFINITY;
            for (int i=0; i<=capacity; i++) {
                double t = ideal(steel,i);
                if (t < wire.min || t > Math.min(wire.max,Math.min(rating,insulator))) continue;
                double e = Math.abs(t-wire.target);
                if (e < error) { best=i; error=e; }
            }
            return best;
        }
    }
    public record Span(double run, double rise) {}
    public record Result(double horizontal, double length, double sag, double mass) {}
    public static Result solve(List<Span> spans, double pull, double kgM, double spacing) {
        if (spans.isEmpty() || !(pull > 0 && Double.isFinite(pull))) return null;
        if (!(spacing>0 && kgM>0)) return null;
        double h=pull, length=0, sag=0;
        for (int i=0;i<32;i++) {
            Span first=spans.getFirst();
            double slope=first.rise/first.run-kgM*G*Math.min(first.run,spacing)/(2*h);
            double next=pull/Math.hypot(1,slope);
            if (!(next > 1e-4)) return null;
            if (Math.abs(next-h)<1e-6) { h=next; break; }
            if (i==31) return null;
            h=next;
        }
        for (Span span:spans) {
            if (!(span.run>.001 && Double.isFinite(span.run) && Double.isFinite(span.rise))) return null;
            double l=span.run/Math.max(1,Math.ceil(span.run/spacing));
            double drop=kgM*G*l*l/(8*h);
            if (!(drop < .15*l)) return null;
            sag=Math.max(sag,drop);
            double slope=span.rise/span.run;
            length+=Math.hypot(span.run,span.rise)+span.run*8*drop*drop/(3*l*l*Math.pow(1+slope*slope,1.5));
        }
        return new Result(h,length,sag,length*kgM);
    }
    static boolean refreshable(double pull) {
        return Double.isFinite(pull) && pull >= 1e-5;
    }

    // Invert elastic stretch for one independent cable using the same small-sag
    // approximation as solve(). The section total must never be used for one span.
    static double restLength(Span span, double horizontal, double kgM, double ea) {
        if (!(horizontal > 0 && span.run > .001)) return Double.NaN;
        double chord = Math.hypot(span.run, span.rise);
        double slopeFactor = chord / span.run;
        double sag = kgM * G * span.run * span.run / (8 * horizontal);
        if (!(sag < .15 * span.run)) return Double.NaN;
        double arc = chord + 8 * sag * sag / (3 * span.run * Math.pow(slopeFactor, 3));
        return arc / (1 + horizontal * slopeFactor / ea);
    }

    public static double height(double initial,double ratio,double reference,double length,
                                double tension, Wire wire,double deltaTemperature) {
        return initial-ratio*(reference*(1+tension/wire.ea+wire.alpha*deltaTemperature)-length);
    }
}
