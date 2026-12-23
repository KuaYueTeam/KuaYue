package cn.kycraft.kuayue.coupling.client;

import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.kycraft.kuayue.coupling.attachment.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

class HoseGeometryTest {
    private static CarriagePorts end(String block, boolean leading) {
        var ports = new CarriagePorts();
        ports.installSockets(
                BlockPos.ZERO,
                leading,
                EndLayout.get(ResourceLocation.parse("kuayue:" + block)),
                null,
                true);
        return ports;
    }

    private static double sag(
            CarriagePorts a, CarriagePorts b, TrainLine line, Direction dirA, Direction dirB) {
        var left = a.all().stream().filter(p -> p.port().line() == line).findFirst().orElseThrow();
        var right = b.all().stream().filter(p -> p.port().line() == line).findFirst().orElseThrow();
        return HoseGeometry.drop(left, a.mechanical(false), dirA, right, b.mechanical(true), dirB);
    }

    @Test
    void opposedTwinHosesDoNotShareACasting() {
        var a = end("new_coupler_25k_1", false);
        var b = end("new_coupler_25k_2", true);
        for (var dirA : Direction.Plane.HORIZONTAL) {
            for (var dirB : Direction.Plane.HORIZONTAL) {
                double brake = sag(a, b, TrainLine.BRAKE, dirA, dirB);
                double reservoir = sag(a, b, TrainLine.RESERVOIR, dirA, dirB);
                assertTrue(reservoir - brake > 2.0 / 16);
            }
        }
    }

    @Test
    void outletAboveTheHookStillCrossesBelowIt() {
        var a = end("22_coupler", false);
        var b = end("22_coupler", true);
        var dir = Direction.NORTH;
        double portY =
                a.all().stream()
                        .filter(p -> p.port().line() == TrainLine.BRAKE)
                        .findFirst()
                        .orElseThrow()
                        .outlet(dir)
                        .y;
        assertTrue(
                portY - sag(a, b, TrainLine.BRAKE, dir, dir)
                        < a.mechanical(false).outlet(dir).y - 4.0 / 16);
    }
}
