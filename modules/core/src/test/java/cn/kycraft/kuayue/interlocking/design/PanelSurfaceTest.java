package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.Td5Layout;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

class PanelSurfaceTest {
    @Test
    void qingheSizeAndMargins() {
        var b = layout(40, 15);
        var unit = stand(b, Direction.SOUTH);
        assertEquals(4, unit.width());
        assertEquals(1, unit.height());
        var surface = PanelSurface.of(unit, b);
        assertEquals(.32, surface.left(), 1e-8);
        assertEquals(.02, surface.top(), 1e-8);
        assertEquals(3.36, surface.x(40) - surface.x(0), 1e-8);
        assertEquals(.96, surface.y(15) - surface.y(0), 1e-8);
        assertEquals(2, PanelSurface.height(layout(40, 16)));
        assertEquals(5, PanelSurface.width(layout(48, 15)));
    }

    @Test
    void rowsExtendDownAndButtonHitsFollowPlayerFacing() {
        var b = layout(40, 30);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var unit = stand(b, facing);
            var panel = PanelSurface.of(unit, b);
            var right = facing.getCounterClockWise();
            for (int x = 0; x < unit.width(); x++) {
                for (int y = 0; y < unit.height(); y++) {
                    var cell = unit.origin().relative(right, x).below(y);
                    assertEquals(cell, unit.at(x, y));
                    assertEquals(x, unit.col(cell));
                    assertEquals(y, unit.row(cell));
                }
            }
            var center =
                    unit.origin()
                            .getCenter()
                            .add(0, .5, 0)
                            .add(
                                    Vec3.atLowerCornerOf(facing.getNormal())
                                            .scale(PanelSurface.FRONT - .5));
            var across = Vec3.atLowerCornerOf(right.getNormal());
            for (var f : b.fixtures()) {
                double x = panel.x(f.pos().x()), y = panel.y(f.pos().y());
                var hit = center.add(across.scale(x - .5)).add(0, -y, 0);
                assertEquals(x, unit.x(hit), 1e-8);
                assertEquals(y, unit.y(hit), 1e-8);
                assertSame(f, panel.button(b, unit.x(hit), unit.y(hit)));
                var local = panel.tile((int) x, (int) y);
                assertEquals(x - (int) x, local.x(f.pos().x()), 1e-8);
                assertEquals(y - (int) y, local.y(f.pos().y()), 1e-8);
            }
            assertNull(panel.button(b, 0, 0));
        }
    }

    private static RelayPlant.Unit stand(Td5Layout b, Direction front) {
        return new RelayPlant.Unit(
                UUID.randomUUID(),
                RelayPlant.Kind.DESK,
                0,
                new BlockPos(-13, 161, 7),
                front,
                PanelSurface.width(b),
                PanelSurface.height(b));
    }

    private static Td5Layout layout(int columns, int rows) {
        var a = new Td5Layout.Element("A", Td5Layout.Role.BUTTON, "");
        var b = new Td5Layout.Element("B", Td5Layout.Role.BUTTON, "");
        return new Td5Layout(
                "test",
                columns,
                rows,
                Map.of("A", a, "B", b),
                List.of(),
                List.of(
                        new Td5Layout.Fixture(
                                "A", new Td5Layout.XY(.5, .5), Td5Layout.Hue.GREEN, 6),
                        new Td5Layout.Fixture(
                                "B",
                                new Td5Layout.XY(columns - .5, rows - .5),
                                Td5Layout.Hue.RED,
                                6)),
                List.of(),
                List.of(),
                List.of());
    }
}
