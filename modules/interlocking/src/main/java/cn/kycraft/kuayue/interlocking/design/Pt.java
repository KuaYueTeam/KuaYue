package cn.kycraft.kuayue.interlocking.design;

record Pt(double x, double y) {
    Pt add(double dx,double dy) { return new Pt(x+dx,y+dy); }
    double dist(Pt b) { return Math.hypot(x-b.x,y-b.y); }
    Pt mix(Pt b,double t) { return add((b.x-x)*t,(b.y-y)*t); }
}
