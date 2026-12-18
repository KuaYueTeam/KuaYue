package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DeviceMenusTest {
    @Test
    void queriesReachTheirPagesWithoutEngagingTheCab() {
        var state = new CabState();
        var pages =
                new LkjPanels.Page[] {
                    LkjPanels.Page.CURRENT_NOTICE,
                    LkjPanels.Page.CONDITIONS,
                    LkjPanels.Page.NOTICES,
                    LkjPanels.Page.STATUS,
                    LkjPanels.Page.MAINTENANCE_QUERY,
                    LkjPanels.Page.SETTINGS_QUERY,
                    LkjPanels.Page.TESTS
                };
        for (int i = 0; i < pages.length; i++) {
            var s = new LkjSession();
            s.key("query", state);
            s.key("" + (i + 1), state);
            assertEquals(pages[i], s.panels.view().page());
            assertFalse(state.engaged);
            s.key("cancel", state);
            assertFalse(s.panels.active());
        }
    }

    @Test
    void clockRejectsImpossibleDatesAndCancelKeepsPreviousDraft() {
        var p = new LkjPanels();
        p.open(LkjPanels.Page.CLOCK);
        String[] invalid = {"2026", "2", "30", "12", "0", "0"};
        for (int i = 0; i < 6; i++) {
            p.focus(i);
            for (char c : invalid[i].toCharArray()) p.key("" + c, 0);
        }
        p.key("confirm", 0);
        assertFalse(p.view().message().isEmpty());
        p.key("confirm", 0);
        p.key("cancel", 0);
        p.open(LkjPanels.Page.CLOCK);
        assertTrue(p.view().values().stream().allMatch(String::isEmpty));
        String[] valid = {"2024", "2", "29", "23", "59", "59"};
        for (int i = 0; i < 6; i++) {
            p.focus(i);
            for (char c : valid[i].toCharArray()) p.key("" + c, 0);
        }
        p.key("confirm", 0);
        assertFalse(p.active());
        p.open(LkjPanels.Page.CLOCK);
        assertEquals("2024", p.view().values().getFirst());
    }

    @Test
    void testsAreStationaryAndKeyboardTracksOnlyReceivedKeys() {
        var p = new LkjPanels();
        p.open(LkjPanels.Page.TESTS);
        p.key("6", 1);
        assertEquals(LkjPanels.Page.TESTS, p.view().page());
        assertFalse(p.view().message().isEmpty());
        p.key("confirm", 0);
        p.key("6", 0);
        assertEquals(LkjPanels.Page.KEYBOARD, p.view().page());
        p.key("query", 0);
        assertEquals(1 << LkjPanels.KEY_NAMES.indexOf("query"), p.view().flags());
        p.key("confirm", 0);
        assertEquals(LkjPanels.Page.TESTS, p.view().page());
    }

    @Test
    void cirMenusDoNotChangeLkjDraftAndVolumeIsBounded() {
        var s = new LkjSession();
        var state = new CabState();
        s.key("settings", state);
        var cir = new CirSession();
        cir.key("settings");
        cir.key("4");
        for (int i = 0; i < 30; i++) cir.key("right");
        assertEquals("7", cir.view().values().get(4));
        for (int i = 0; i < 30; i++) cir.key("left");
        assertEquals("0", cir.view().values().get(4));
        assertEquals(LkjSession.Page.SETTINGS, s.page);
        assertFalse(state.engaged);
        cir.key("cancel");
        cir.key("cancel");
        assertEquals(CirSession.Page.MAIN, cir.view().page());
    }

    @Test
    void unknownPasswordsDoNotClaimAuthenticationOrRegistration() {
        var s = new CirSession();
        s.key("settings");
        s.key("7");
        s.key("confirm");
        assertEquals(CirSession.Page.MAINTENANCE, s.view().page());
        assertTrue(s.view().message().contains("界面预览"));
        s.key("confirm");
        s.key("cancel");
        s.key("1");
        s.key("1");
        s.key("2");
        s.key("confirm");
        assertTrue(s.view().message().contains("未进行网络注册"));
    }

    @Test
    void maintenancePagingResetsFocusAndReturnsToTheActualParent() {
        var c = new CirSession();
        c.key("settings");
        c.key("7");
        c.key("confirm");
        c.key("confirm");
        c.focus(9);
        c.key("right");
        assertEquals(CirSession.Page.MAINTENANCE_2, c.view().page());
        assertEquals(0, c.view().focus());
        c.key("4");
        assertEquals(CirSession.Page.VERSION, c.view().page());
        c.key("cancel");
        assertEquals(CirSession.Page.MAINTENANCE_2, c.view().page());
        c.key("right");
        c.key("right");
        assertEquals(CirSession.Page.MAINTENANCE_3, c.view().page());
        c.key("9"); // There are only four entries on the final page.
        assertEquals(CirSession.Page.MAINTENANCE_3, c.view().page());
        c.key("3");
        assertEquals(CirSession.Page.END_NUMBER, c.view().page());
        c.key("3");
        assertEquals("2", c.view().values().get(15));
        c.key("cancel");
        assertEquals(CirSession.Page.MAINTENANCE_3, c.view().page());
        c.key("2");
        c.key("confirm");
        assertTrue(c.view().message().contains("未读取或下发配置"));
        c.key("cancel");
        c.key("cancel");
        c.key("left");
        c.key("left");
        c.key("left");
        assertEquals(CirSession.Page.MAINTENANCE, c.view().page());
    }

    @Test
    void tailIdentityIsLocalAndDoesNotRegisterATrain() {
        var c = new CirSession();
        c.key("settings");
        c.key("6");
        assertEquals(CirSession.Page.TAIL_ID, c.view().page());
        c.key("1");
        c.key("2");
        c.key("confirm");
        assertEquals("12", c.view().values().get(7));
        assertEquals("0", c.view().values().get(15));
        assertEquals("", c.view().values().get(1));
        assertTrue(c.view().message().contains("未进行网络注册"));
    }

    @Test
    void snapshotsAreImmutableAndLongInputIsBounded() {
        var c = new CirSession();
        c.key("settings");
        c.key("1");
        for (int i = 0; i < 100; i++) c.key("9");
        var before = c.view();
        assertEquals(16, before.values().getFirst().length());
        c.key("backspace");
        assertEquals(16, before.values().getFirst().length());
        assertThrows(UnsupportedOperationException.class, () -> before.values().set(0, "1"));
        var p = new LkjPanels();
        p.open(LkjPanels.Page.ROUTE);
        for (int i = 0; i < 100; i++) p.key("9", 0);
        assertEquals("999", p.view().values().getFirst());
    }

    @Test
    void snapshotRoundTripKeepsIndependentDevices() {
        var session = new LkjSession();
        session.panels.openRoute(true, false);
        session.panels.key("7", 0);
        var cir = new CirSession();
        cir.key("settings");
        cir.key("0");
        cir.key("1");
        for (String part : new String[] {"192", "168", "0", "1"}) {
            for (char c : part.toCharArray()) cir.key("" + c);
            cir.key("right");
        }
        var packet =
                new CabPackets.Snapshot(
                        12,
                        CabPackets.View.of(new CabState(), session, cir, false, 0)
                                .withCircuit(
                                        new CircuitPanelState(
                                                true,
                                                false,
                                                true,
                                                false,
                                                "原始牵引",
                                                java.util.List.of(
                                                        new CircuitPanelState.Device(
                                                                java.util.UUID.randomUUID(),
                                                                "本端驾驶台",
                                                                false,
                                                                true,
                                                                false,
                                                                false),
                                                        new CircuitPanelState.Device(
                                                                java.util.UUID.randomUUID(),
                                                                "主机",
                                                                true,
                                                                false,
                                                                false,
                                                                false),
                                                        new CircuitPanelState.Device(
                                                                java.util.UUID.randomUUID(),
                                                                "采集箱",
                                                                false,
                                                                false,
                                                                true,
                                                                true)))),
                        new LkjCurveSync.Sender());
        var buffer =
                new net.minecraft.network.RegistryFriendlyByteBuf(
                        io.netty.buffer.Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
        try {
            CabPackets.write(buffer, packet);
            assertEquals(packet, CabPackets.read(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
        cir.key("confirm");
        assertEquals(CirSession.Page.DEPOT_RESULT, cir.view().page());
        assertTrue(cir.view().message().isEmpty());
    }

    @Test
    void routeLayoutsRespectAvailableRouteContext() {
        var p = new LkjPanels();
        p.openRoute(false, false);
        assertFalse(p.active());
        p.openRoute(true, false);
        assertEquals(1, p.view().values().size());
        assertEquals(1, p.view().flags());
        p.openRoute(false, true);
        assertEquals(2, p.view().flags());
        p.openRoute(true, true);
        assertEquals(2, p.view().values().size());
        assertEquals(3, p.view().flags());
    }

    @Test
    void depotAddressRejectsInvalidOctetsWithoutStartingATest() {
        var c = new CirSession();
        c.key("settings");
        c.key("0");
        c.key("1");
        c.key("9");
        c.key("9");
        c.key("9");
        c.key("confirm");
        assertEquals(CirSession.Page.DEPOT_ADDRESS, c.view().page());
        assertFalse(c.view().message().isEmpty());
        c.key("confirm");
        c.key("right");
        c.key("1");
        c.key("2");
        c.key("3");
        c.key("left");
        assertEquals(0, c.view().focus());
        assertEquals("123", c.view().values().get(11));
        assertEquals("999", c.view().values().get(10));
        c.key("backspace");
        assertEquals("99", c.view().values().get(10));
    }

    @Test
    void genericMessageDismissalDoesNotLeaveAnInvisibleModal() {
        var s = new LkjSession();
        var state = new CabState();
        s.key("up", state);
        s.key("4", state);
        assertTrue(s.panels.active());
        s.key("confirm", state);
        assertFalse(s.panels.active());
        s.key("query", state);
        assertEquals(LkjSession.Page.QUERY, s.page);
        assertFalse(state.engaged);
    }
}
