package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Shared plan geometry for the LDLib view and SVG. TB/T 1122—2019, tables 3–6 and 10. */
final class PaperSymbols {
    enum Kind {
        SIGNAL,
        ELECTRICAL_JOINT, DIVISION
    }

    record Point(double x, double y) {}

    record Line(Point a, Point b) {}

    record Circle(Point centre, double radius, boolean filled) {}

    record Glyph(List<Line> lines, List<Circle> circles, Point caption) {}

    record Marker(
            Vec3 point, Vec3 tangent, Kind kind, String label, SignalConfiguration configuration) {
        Marker(Vec3 point, Vec3 tangent, Kind kind, String label) {
            this(point, tangent, kind, label, null);
        }

        Glyph project(PaperDiagram.View view, double left, double top, double zoom) {
            return project(view, left, top, zoom, 1);
        }

        Glyph project(PaperDiagram.View view, double left, double top, double zoom, double size) {
            double dx = tangent.x * view.scaleX(), dy = tangent.z * view.scaleZ();
            double length = Math.hypot(dx, dy);
            var pen =
                    new Pen(
                            left + zoom * view.x(point),
                            top + zoom * view.y(point),
                            length < 1e-9 ? size : size * dx / length,
                            length < 1e-9 ? 0 : size * dy / length,
                            size);
            if (kind == Kind.DIVISION) {
                for (int mark = -11; mark <= 8; mark += 5) pen.line(0, mark, 0, mark + 3);
                return pen.glyph(0, 18);
            }
            if (kind == Kind.ELECTRICAL_JOINT) {
                pen.circle(0, 3.6, 2, true);
                pen.circle(0, -3.6, 2, true);
                return pen.glyph(0, 0);
            }
            if (configuration == null) {
                // A third-party TEP has no lamp inventory. Use the general signal symbol.
                pen.line(0, 10, 0, 16);
                pen.line(0, 13, 5, 13);
                pen.circle(9, 13, 4, false);
                return pen.glyph(6, 25);
            }
            if (configuration.division()) {
                for (int mark = -11; mark <= 8; mark += 5) pen.line(0, mark, 0, mark + 3);
            }
            int count = configuration.columns().size();
            double mast = configuration.highPost() ? 9 : 0;
            int longest = 0;
            for (var column : configuration.columns()) longest = Math.max(longest, span(column));
            for (int c = 0; c < count; c++) {
                var column = configuration.columns().get(c);
                // Rotate the front view into the plan. The left column lies farther from the rail.
                double side = 14 + (count - 1 - c) * 8;
                double bottom = mast + (configuration.alignTop() ? longest - span(column) : 0);
                if (bottom > 0) pen.line(0, side, bottom, side);
                pen.line(0, side - 4, 0, side + 4);
                double a = bottom + 4;
                for (int i = column.lamps().size() - 1; i >= 0; i--) {
                    pen.lamp(a, side, column.lamps().get(i).color());
                    a += 8;
                    if (i > 0 && gap(column, i)) {
                        pen.line(a - 4, side, a, side);
                        a += 4;
                    }
                }
            }
            return pen.glyph((longest + mast) / 2, 26 + (count - 1) * 8);
        }

        // In table 6 the two double housings touch. A separate single lower head
        // (e.g. the entry calling-on lamp) gets a short length of exposed mast.
        private boolean gap(SignalConfiguration.Column column, int row) {
            return configuration.highPost()
                    && column.breaks().contains(row)
                    && (row == column.lamps().size() - 1 || column.breaks().contains(row + 1));
        }

        private int span(SignalConfiguration.Column column) {
            int width = column.lamps().size() * 8;
            for (int i : column.breaks()) if (gap(column, i)) width += 4;
            return width;
        }
    }

    // The base is on the surveyed cross-section. Positive x follows travel, positive y is left.
    private static final class Pen {
        final double x, y, ux, uy, size;
        final List<Line> lines = new ArrayList<>();
        final List<Circle> circles = new ArrayList<>();

        Pen(double x, double y, double ux, double uy, double size) {
            this.x = x;
            this.y = y;
            this.ux = ux;
            this.uy = uy;
            this.size = size;
        }

        Point at(double along, double side) {
            return new Point(x + ux * along + uy * side, y + uy * along - ux * side);
        }

        void line(double ax, double ay, double bx, double by) {
            lines.add(new Line(at(ax, ay), at(bx, by)));
        }

        void circle(double x, double y, double radius, boolean filled) {
            circles.add(new Circle(at(x, y), radius * size, filled));
        }

        void lamp(double a, double side, SignalConfiguration.Color color) {
            circle(a, side, 4, color == SignalConfiguration.Color.H);
            switch (color) {
                case A -> circle(a, side, 2.3, true);
                case B -> circle(a, side, 2.3, false);
                case Z -> {
                    line(a - 1.6, side + 2, a + 1.6, side + 2);
                    line(a + 1.6, side + 2, a - 1.6, side - 2);
                    line(a - 1.6, side - 2, a + 1.6, side - 2);
                }
                case K -> {
                    line(a - 2.8, side - 2.8, a + 2.8, side + 2.8);
                    line(a - 2.8, side + 2.8, a + 2.8, side - 2.8);
                }
                case U -> {
                    for (int k = -3; k <= 3; k += 3) {
                        double half = Math.sqrt((16 - k * k / 2d) / 2);
                        line(
                                a + k / 2d - half,
                                side - k / 2d - half,
                                a + k / 2d + half,
                                side - k / 2d + half);
                    }
                }
                default -> {}
            }
        }

        Glyph glyph(double a, double side) {
            return new Glyph(lines, circles, at(a, side));
        }
    }

    private PaperSymbols() {}
}
