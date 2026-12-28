package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.storage.WorkFiles;

import org.junit.jupiter.api.Test;

import java.util.List;

class LkjMaintenanceTest {
    private static List<WorkFiles.Entry> files() {
        return List.of(
                new WorkFiles.Entry("A.DAT", new byte[] {1}, 1000),
                new WorkFiles.Entry("B.XLB", new byte[] {2, 3}, 2000));
    }

    @Test
    void hostFilesOpenAndCloseWithoutACardButDownloadsRequireOne() {
        var area = new WorkFiles();
        var menu = new LkjMaintenance();
        menu.open(null, area);
        assertEquals("", menu.view().message());
        menu.action("2", 0, null, area, () -> fail(), () -> fail());
        assertTrue(menu.view().message().contains("请插入"));
        menu.action("confirm", 0, null, area, () -> fail(), () -> fail());
        menu.action("cancel", 0, null, area, () -> fail(), () -> fail());
        assertFalse(menu.active());
    }

    @Test
    void physicalDeviceFaultRejectsConfirmedMutationsButAllowsNavigation() throws Exception {
        var menu = new LkjMaintenance();
        var area = new WorkFiles();
        for (var entry : files()) area.put(entry);
        menu.open(null, area); // Card lookup is irrelevant to rejected operations.
        menu.operationError(() -> "控制台方向错误");
        var changed = new java.util.concurrent.atomic.AtomicBoolean();
        var reloaded = new java.util.concurrent.atomic.AtomicBoolean();
        for (String operation : List.of("delete", "erase", "reload")) {
            menu.source(false, files());
            menu.navigate("4", 0);
            menu.ask(operation);
            menu.action("confirm_choice", 1, null, area,
                    () -> changed.set(true), () -> reloaded.set(true));
            assertTrue(menu.view().message().contains("控制台方向错误"));
            assertEquals(2, area.list().size());
            assertFalse(changed.get());
            assertFalse(reloaded.get());
        }
        assertTrue(menu.navigate("row", 0), "Read-only navigation remains available");
    }

    @Test
    void asynchronousTransferRechecksPhysicalDeviceFaultBeforeEachWrite() throws Exception {
        var menu = new LkjMaintenance();
        var area = new WorkFiles();
        for (var entry : files()) area.put(entry);
        // Model an already queued transfer when the shared physical device becomes invalid.
        for (var value : java.util.Map.<String, Object>of(
                "running", true, "queue", List.of("A.DAT"), "download", true).entrySet()) {
            var field = LkjMaintenance.class.getDeclaredField(value.getKey());
            field.setAccessible(true);
            field.set(menu, value.getValue());
        }
        menu.operationError(() -> "控制台方向错误");
        var changed = new java.util.concurrent.atomic.AtomicBoolean();
        menu.tick(null, 1, area, () -> changed.set(true));
        assertFalse(menu.view().running());
        assertTrue(menu.view().message().contains("控制台方向错误"));
        assertFalse(changed.get());
        assertArrayEquals(new byte[] {1}, area.read("A.DAT").orElseThrow().bytes());
    }

    @Test
    void cursorSelectionAndSelectAllFocusAreSeparateSharedState() {
        var menu = new LkjMaintenance();
        menu.source(false, files());
        assertEquals(0, menu.view().focus());
        menu.navigate("3", 0);
        assertTrue(menu.view().choosingFiles());
        assertTrue(menu.view().rows().stream().noneMatch(LkjMaintenance.Row::selected));
        menu.navigate("confirm", 0);
        assertTrue(menu.view().rows().getFirst().selected());
        assertFalse(menu.view().rows().getLast().selected());
        assertEquals(1, menu.view().cursor());
        menu.navigate("4", 0);
        assertEquals(6, menu.view().focus());
        assertFalse(menu.view().choosingFiles());
        assertTrue(menu.view().rows().stream().allMatch(LkjMaintenance.Row::selected));
        menu.navigate("5", 0);
        assertEquals(4, menu.view().focus());
        assertTrue(menu.view().rows().stream().noneMatch(LkjMaintenance.Row::selected));
    }

    @Test
    void switchingFileSourceDoesNotReuseSelectionOrCursor() {
        var menu = new LkjMaintenance();
        menu.source(false, files());
        menu.navigate("row", 0);
        menu.source(true, files());
        assertTrue(menu.view().download());
        assertEquals(1, menu.view().focus());
        assertEquals(0, menu.view().cursor());
        assertFalse(menu.view().choosingFiles());
        assertTrue(menu.view().rows().stream().noneMatch(LkjMaintenance.Row::selected));
    }

    @Test
    void eraseAndRestartDefaultToCancelAndRequireExplicitConfirmationChoice() {
        var menu = new LkjMaintenance();
        for (String operation : List.of("erase", "reload")) {
            menu.ask(operation);
            assertTrue(menu.view().confirmation());
            assertFalse(menu.view().confirmAccept());
            assertEquals(Boolean.FALSE, menu.confirmationDecision("confirm", 0));
            assertNull(menu.confirmationDecision("right", 0));
            assertTrue(menu.view().confirmAccept());
            assertEquals(Boolean.TRUE, menu.confirmationDecision("confirm", 0));
            assertEquals(Boolean.FALSE, menu.confirmationDecision("confirm_choice", 0));
            assertEquals(Boolean.TRUE, menu.confirmationDecision("confirm_choice", 1));
        }
    }

    @Test
    void sharedMenuFocusAndConfirmationChoiceSurviveActualViewCodec() {
        var menu = new LkjMaintenance();
        menu.source(true, files());
        menu.navigate("4", 0);
        menu.ask("erase");
        menu.confirmationDecision("right", 0);
        var view = menu.view();
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            view.write(buffer);
            assertEquals(view, LkjMaintenance.View.read(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }
}
