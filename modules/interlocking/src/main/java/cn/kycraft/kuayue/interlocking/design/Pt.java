package cn.kycraft.kuayue.interlocking.design;

record Pt(double x, double y) {
    Pt add(double dx,double dy) { return new Pt(x+dx,y+dy); }
    double dist(Pt b) { return Math.hypot(x-b.x,y-b.y); }
    double projection(Pt a, Pt b) {
        double dx = b.x - a.x, dy = b.y - a.y;
        return Math.clamp(((x - a.x) * dx + (y - a.y) * dy) / Math.max(1.e-9, dx * dx + dy * dy), 0, 1);
    }
    double distanceToSegment(Pt a, Pt b) {
        return dist(a.mix(b, projection(a, b)));
    }
    Pt mix(Pt b,double t) { return add((b.x-x)*t,(b.y-y)*t); }
}
