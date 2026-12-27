package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.data.LkjData.ChoiceKind;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

class LkjStatusIndicatorsTest {
    @Test
    void markerUsesCabCodeWithoutInventingAnAspectOnCodeLoss() {
        assertEquals(0, LkjCabSignal.NONE.markerLower(0));
        assertEquals(0, LkjCabSignal.B.markerLower(0));
        assertEquals(LkjCabSignal.H.face(0), LkjCabSignal.HU.markerLower(0));
        assertEquals(0, LkjCabSignal.HU.markerUpper(0));
        assertEquals(LkjCabSignal.L.face(0), LkjCabSignal.LU.markerUpper(0));
        assertEquals(LkjCabSignal.U.face(0), LkjCabSignal.LU.markerLower(0));
        assertEquals(LkjCabSignal.U.face(0), LkjCabSignal.U2S.markerLower(0));
        assertEquals(0, LkjCabSignal.U2S.markerLower(10));
        assertEquals(LkjCabSignal.U.face(0), LkjCabSignal.UUS.markerUpper(0));
        assertEquals(0, LkjCabSignal.UUS.markerUpper(10));
        assertEquals(LkjCabSignal.U.face(0), LkjCabSignal.UUS.markerLower(10));
    }

    @Test
    void brakeIndicatorsRepresentThisHostsOutputsIndependentlyOfTheStatusText() {
        var display = UUID.randomUUID();
        for (var lamps : List.of(LkjBrakeLights.OFF, new LkjBrakeLights(true, false, false),
                new LkjBrakeLights(true, true, false), new LkjBrakeLights(true, false, true))) {
            var state = new LkjHostEvents.State(UUID.randomUUID(), display, false, true, true, 1,
                    0, LkjMonitorHost.Status.BRAKING, null, "", java.util.Map.of(), LkjCabSignal.NONE, lamps);
            var cells = LkjStatusIndicators.cells(LkjRouteProjection.of(state, display), new LkjSettings());
            assertEquals(lamps.emergency(), cells.get(2).palette() == LkjStatusIndicators.Palette.RED_YELLOW);
            assertEquals(lamps.service(), cells.get(3).palette() == LkjStatusIndicators.Palette.RED_YELLOW);
            assertEquals(lamps.unload(), cells.get(4).palette() == LkjStatusIndicators.Palette.YELLOW_BLUE);
        }
    }

    @Test
    void defaultSidingOneLightsWhenPermittedAndRetainedThreeIsDarkAfterPermissionCloses() {
        var settings = new LkjSettings();
        var before = permittedRoute(0, 1, ChoiceKind.SIDING);
        assertEquals(LkjStatusIndicators.Palette.RED_YELLOW,
                LkjStatusIndicators.cells(before, settings).get(13).palette());
        assertEquals("侧线\n01", LkjStatusIndicators.cells(before, settings).get(13).text());
        var after = permittedRoute(0, 3);
        assertFalse(after.sidingInputAllowed());
        assertEquals("侧线\n03", LkjStatusIndicators.cells(after, settings).get(13).text());
        assertEquals(LkjStatusIndicators.Palette.DARK,
                LkjStatusIndicators.cells(after, settings).get(13).palette());
        assertEquals(LkjStatusIndicators.Palette.DARK,
                LkjStatusIndicators.cells(permittedRoute(0, 1), settings).get(13).palette());
    }

    @Test
    void branchAndSidingInputPermissionsLightTheirOwnCellsIndependently() {
        var settings = new LkjSettings();
        var branch = LkjStatusIndicators.cells(permittedRoute(7, 3, ChoiceKind.BRANCH), settings);
        assertEquals(LkjStatusIndicators.Palette.RED_YELLOW, branch.get(12).palette());
        assertEquals(LkjStatusIndicators.Palette.DARK, branch.get(13).palette());
        var siding = LkjStatusIndicators.cells(permittedRoute(7, 3, ChoiceKind.SIDING), settings);
        assertEquals(LkjStatusIndicators.Palette.DARK, siding.get(12).palette());
        assertEquals(LkjStatusIndicators.Palette.RED_YELLOW, siding.get(13).palette());
        var both = LkjStatusIndicators.cells(permittedRoute(7, 3, ChoiceKind.BRANCH, ChoiceKind.SIDING), settings);
        assertEquals("支线\n007", both.get(12).text());
        assertEquals("侧线\n03", both.get(13).text());
        assertEquals(LkjStatusIndicators.Palette.RED_YELLOW, both.get(12).palette());
        assertEquals(LkjStatusIndicators.Palette.RED_YELLOW, both.get(13).palette());
    }

    @Test
    void conflictingPermissionWindowsDisableBothCellsLikeTheSharedRoutePage() {
        var settings = new LkjSettings();
        for (var permissions : List.of(
                new ChoiceKind[] {ChoiceKind.BRANCH, ChoiceKind.BRANCH, ChoiceKind.SIDING},
                new ChoiceKind[] {ChoiceKind.BRANCH, ChoiceKind.SIDING, ChoiceKind.SIDING})) {
            var view = permittedRoute(7, 3, permissions);
            assertFalse(view.branchInputAllowed());
            assertFalse(view.sidingInputAllowed());
            var cells = LkjStatusIndicators.cells(view, settings);
            assertEquals(LkjStatusIndicators.Palette.DARK, cells.get(12).palette());
            assertEquals(LkjStatusIndicators.Palette.DARK, cells.get(13).palette());
            assertEquals("支线\n007", cells.get(12).text());
            assertEquals("侧线\n03", cells.get(13).text());
        }
    }

    @Test
    void permissionFlagsSurviveDisplayTransportAndCorrectionWithoutChangingNumbers() {
        var view = permittedRoute(7, 3, ChoiceKind.BRANCH, ChoiceKind.SIDING).withCorrection(1);
        assertTrue(view.branchInputAllowed());
        assertTrue(view.sidingInputAllowed());
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            view.write(buffer);
            assertEquals(view, LkjRouteView.read(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    private static LkjRouteView permittedRoute(int branch, int siding, ChoiceKind... allowed) {
        var permissions = Arrays.stream(allowed).map(kind -> {
            int number = kind == ChoiceKind.BRANCH ? branch : siding;
            var choice = new LkjData.Choice(UUID.randomUUID(), number, "已编制选项", UUID.randomUUID(), 0,
                    LkjData.Direction.FORWARD);
            return new LkjRuntime.Permission(UUID.randomUUID(), kind, 0, 100, List.of(choice), number);
        }).toList();
        var runtime = new LkjRuntime.Snapshot(true, 50, 50, 10.05, null, branch, siding,
                permissions, List.of(), List.of(), 100, List.of());
        UUID display = UUID.randomUUID();
        return LkjRouteProjection.of(new LkjHostEvents.State(UUID.randomUUID(), display, false,
                true, true, 1, 0, LkjMonitorHost.Status.MONITORING, runtime), display);
    }

    @Test
    void hostUuidOwnershipDeterminesIndicatorRatherThanPermissionOrPosition() {
        UUID host = UUID.randomUUID(), owner = UUID.randomUUID(), observer = UUID.randomUUID();
        var settings = new LkjSettings();
        var degraded = projection(host, null, owner, false);
        assertTrue(degraded.authority(), "degraded displays may operate without owning the host");
        assertEquals(LkjRouteView.OperatingState.DEGRADED, degraded.operatingState());
        assertEquals(
                LkjStatusIndicators.Palette.YELLOW_BLUE,
                LkjStatusIndicators.cells(degraded, settings).get(1).palette());
        assertEquals("无权", LkjStatusIndicators.cells(degraded, settings).get(8).text());
        assertEquals(
                LkjStatusIndicators.Palette.RED_YELLOW,
                LkjStatusIndicators.cells(degraded, settings).get(8).palette());

        var owned = projection(host, owner, owner, false);
        var other = projection(host, owner, observer, false);
        assertEquals("有权", LkjStatusIndicators.cells(owned, settings).get(8).text());
        assertEquals(
                LkjStatusIndicators.Palette.GREEN_BLUE,
                LkjStatusIndicators.cells(owned, settings).get(8).palette());
        assertEquals(
                LkjStatusIndicators.Palette.DARK,
                LkjStatusIndicators.cells(owned, settings).get(1).palette());
        assertEquals("无权", LkjStatusIndicators.cells(other, settings).get(8).text());
        assertEquals(
                LkjStatusIndicators.Palette.RED_YELLOW,
                LkjStatusIndicators.cells(other, settings).get(8).palette());

        var shunting = projection(host, null, observer, true);
        assertTrue(shunting.authority());
        assertEquals(
                LkjStatusIndicators.Palette.GREEN_BLUE,
                LkjStatusIndicators.cells(shunting, settings).get(7).palette());
        assertEquals(
                LkjStatusIndicators.Palette.DARK,
                LkjStatusIndicators.cells(shunting, settings).get(1).palette());
        for (int index : new int[] {6, 11, 12, 13})
            assertEquals(
                    LkjStatusIndicators.Palette.DARK,
                    LkjStatusIndicators.cells(owned, settings).get(index).palette(),
                    "position, A/B, and branch/siding numbers cannot invent an active lamp");
    }

    @Test
    void missingHostLightsOnlyTheFaultUntilTheHostIsConnected() {
        var settings = new LkjSettings();
        var missing = LkjStatusIndicators.cells(LkjRouteView.empty(), settings);
        assertEquals(LkjStatusIndicators.Palette.RED_YELLOW, missing.getFirst().palette());
        assertTrue(missing.stream().skip(1).allMatch(c -> c.palette() == LkjStatusIndicators.Palette.DARK));
        var owner = UUID.randomUUID();
        var healthy = projection(UUID.randomUUID(), owner, owner, false);
        assertEquals(LkjStatusIndicators.Palette.DARK, LkjStatusIndicators.cells(healthy, settings).getFirst().palette());
    }

    private static LkjRouteView projection(UUID host, UUID owner, UUID display, boolean shunting) {
        return LkjRouteProjection.of(
                new LkjHostEvents.State(
                        host,
                        owner,
                        shunting,
                        true,
                        true,
                        1,
                        0,
                        LkjMonitorHost.Status.MONITORING,
                        null),
                display);
    }
}
