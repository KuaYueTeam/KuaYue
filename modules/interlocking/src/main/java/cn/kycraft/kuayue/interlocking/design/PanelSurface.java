package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.Td5Layout;

/** TD5 positions start at the upper left. One in-game block represents 500 mm on the fascia. */
record PanelSurface(double left, double top) {
    static final int MM = 500;
    static final double DX = (double) Td5Layout.WIDTH / MM;
    static final double DY = (double) Td5Layout.HEIGHT / MM;
    static final double FRONT = 13d / 16;

    static int width(Td5Layout layout) {
        return Math.ceilDiv(layout.columns() * Td5Layout.WIDTH, MM);
    }

    static int height(Td5Layout layout) {
        return Math.ceilDiv(layout.rows() * Td5Layout.HEIGHT, MM);
    }

    static PanelSurface of(RelayPlant.Unit unit, Td5Layout layout) {
        return new PanelSurface(
                (unit.width() - layout.columns() * DX) / 2,
                (unit.height() - layout.rows() * DY) / 2);
    }

    PanelSurface tile(int column, int row) {
        return new PanelSurface(left - column, top - row);
    }

    double x(double column) {
        return left + column * DX;
    }

    double y(double row) {
        return top + row * DY;
    }

    Td5Layout.Fixture button(Td5Layout layout, double x, double y) {
        Td5Layout.Fixture closest = null;
        double best = Double.POSITIVE_INFINITY;
        for (var f : layout.fixtures()) {
            if (layout.elements().get(f.element()).role() != Td5Layout.Role.BUTTON) continue;
            double distance = MM * Math.hypot(x - x(f.pos().x()), y - y(f.pos().y()));
            // Include the rim of small buttons. Overlapping margins always select the nearest one.
            if (distance < best && distance <= Math.max(8, f.radius() + 2)) {
                best = distance;
                closest = f;
            }
        }
        return closest;
    }
}
