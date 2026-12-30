package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class DesignRequestsTest {
    private final DesignRequests requests = new DesignRequests();
    private final DesignEditSession home = new DesignEditSession();
    private final DesignEditSession template = new DesignEditSession();
    private final List<DesignApplication.Snapshot> accepted = new ArrayList<>();

    private static DesignMenu.Frame frame(long revision, boolean saved, boolean error) {
        var snapshot = new DesignApplication.Snapshot("工程", "", List.of(), null, false, error,
                false, saved, false, false, null, false);
        return new DesignMenu.Frame(revision, false, snapshot, null, "", new byte[0], 1L, "");
    }

    @Test
    void anotherEditorsMirrorWaitsForSaveAndCannotAcknowledgeIt() {
        home.modified(true);
        template.modified(true);
        requests.save(SAVE, home, () -> {}, accepted::add);
        var mirror = frame(3, false, false);
        assertNull(requests.receive(null, mirror));
        assertTrue(requests.waiting());
        var reply = frame(2, true, false);
        var direct = requests.receive(reply, mirror);
        assertFalse(direct.remote());
        assertSame(home, direct.request().owner());
        direct.request().complete(reply.result());
        assertFalse(home.modified());
        assertTrue(template.modified());
        var next = requests.receive(reply, mirror);
        assertTrue(next.remote());
        assertNull(next.request());
        assertEquals(3, requests.revision());
        assertNull(requests.receive(reply, mirror));
        assertEquals(List.of(reply.result()), accepted);
    }

    @Test
    void failedOrSupersededSaveCannotClearChanges() {
        home.modified(true);
        requests.save(SAVE, home, () -> {}, accepted::add);
        var failure = frame(1, false, true);
        requests.receive(failure, null).request().complete(failure.result());
        assertTrue(home.modified());
        requests.save(SAVE, home, () -> {}, accepted::add);
        home.modified(true);
        var success = frame(2, true, false);
        requests.receive(success, null).request().complete(success.result());
        assertTrue(home.modified());
        assertTrue(accepted.isEmpty());
    }

    @Test
    void retryDoesNotReuseFailedPickerOrAcceptASelectionFromAnotherDocumentOrRevision() {
        requests.send(PICK, home, () -> {}, ignored -> fail("stale picker"));
        assertThrows(IllegalArgumentException.class, () -> requests.send(PICK, template, () -> {}, null));
        assertTrue(requests.failed(2));
        requests.send(PICK, template, () -> {}, accepted::add);
        assertFalse(requests.failed(2));
        assertTrue(requests.waiting());
        var files = frame(5, false, false);
        requests.receive(files, null).request().complete(files.result());
        assertEquals(List.of(files.result()), accepted);
        var selection = new DesignRequests.Selection(template, requests.revision());
        assertThrows(IllegalArgumentException.class, () -> selection.check(home, 5));
        requests.receive(files, frame(6, false, false));
        assertThrows(IllegalArgumentException.class, () -> selection.check(template, requests.revision()));
        new DesignRequests.Selection(template, 6).check(template, requests.revision());
    }

    @Test
    void storingLibraryEntriesDoesNotSaveTheCurrentTemplate() {
        var stored = new DesignApplication.Snapshot("", "", List.of(), null, false, false,
                false, false, false, false, null, true);
        template.modified(true);
        requests.send(STORE_TEMPLATE, template, () -> {}, null);
        requests.receive(frame(1, false, false), null).request().complete(stored);
        assertTrue(template.modified());
        requests.save(STORE_TEMPLATE, template, () -> {}, accepted::add);
        requests.receive(frame(2, false, false), null).request().complete(stored);
        assertFalse(template.modified());
        assertEquals(List.of(stored), accepted);
    }

    @Test
    void failedTransmissionLeavesNoRequest() {
        assertThrows(IllegalArgumentException.class,
                () -> requests.send(IMPORT, home, () -> { throw new IllegalArgumentException(); }, accepted::add));
        assertFalse(requests.waiting());
        assertNull(requests.receive(frame(1, false, false), null).request());
    }
}
