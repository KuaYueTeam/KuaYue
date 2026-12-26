package cn.kycraft.kuayue.driving.workspace;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport.ImportOption;

import net.minecraft.network.chat.Component;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjWorkspaceCodecTest {
    static LkjWorkspace.Snapshot snapshot(long sequence) {
        return new LkjWorkspace.Snapshot(
                sequence,
                12,
                false,
                LkjWorkspace.Operation.IMPORT_OPTIONS,
                false,
                LkjData.Project.empty("Example"),
                "lkj/example/project.nbt",
                "lkj/example/output",
                List.of(new LkjWorkspace.FileInfo("2KDATA.DAT", 12, 100)),
                List.of(),
                Component.translatable("workspace.kuayue.progress", "2KDATA.DAT", 1, 3),
                1,
                3,
                "2KDATA.DAT",
                true,
                42,
                List.of(
                        new ImportOption(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                "Line",
                                LkjData.LineDirection.UP,
                                UUID.randomUUID(),
                                "Origin",
                                UUID.randomUUID(),
                                "Destination",
                                "Route",
                                1234)));
    }

    @Test
    void requestsRoundTripThroughLdlibValues() {
        var request =
                new LkjWorkspace.Request(
                        7,
                        12,
                        LkjWorkspace.Operation.EDIT,
                        UUID.randomUUID(),
                        List.of(),
                        new LkjWorkspace.RecordChange(
                                LkjProjectEdits.Kind.GRADE,
                                UUID.randomUUID().toString(),
                                Map.of("from", "1", "to", "2", "perMille", "3")),
                        null);
        assertEquals(
                request, LkjWorkspaceCodec.readRequest(LkjWorkspaceCodec.writeRequest(request)));
    }

    @Test
    void malformedOperationsAndOversizedArgumentsAreRejected() {
        var tag =
                LkjWorkspaceCodec.writeRequest(
                        new LkjWorkspace.Request(
                                1, 0, LkjWorkspace.Operation.SAVE, null, List.of(), null, null));
        tag.putString("operation", "unknown");
        assertThrows(IllegalArgumentException.class, () -> LkjWorkspaceCodec.readRequest(tag));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new LkjWorkspace.Request(
                                1,
                                0,
                                LkjWorkspace.Operation.SAVE,
                                null,
                                List.of("a".repeat(2049)),
                                null,
                                null));
    }

    @Test
    void clientMirrorsBelongToTheirMenu() {
        var sent = new ArrayList<LkjWorkspace.Request>();
        var first = new LkjWorkspaceClient(sent::add);
        var second = new LkjWorkspaceClient(request -> fail("Second menu must remain untouched"));
        first.accept(snapshot(7));
        long key = first.action(LkjWorkspace.Operation.SAVE, null);
        assertTrue(key >= 0);
        assertNull(second.view);
        assertEquals(key, sent.getFirst().requestId());
        assertEquals(-1, second.action(LkjWorkspace.Operation.SAVE, null));
    }

    @Test
    void branchCommandsCarryNamedFieldsAndRejectMixedPositionalPayloads() {
        var branch =
                new LkjWorkspace.BranchChange(
                        LkjWorkspace.BranchAction.UPDATE,
                        List.of(UUID.randomUUID()),
                        UUID.randomUUID(),
                        new LkjBranchEdits.Draft("3", "10", "UP", UUID.randomUUID()));
        var request =
                new LkjWorkspace.Request(
                        8,
                        12,
                        LkjWorkspace.Operation.BRANCH,
                        UUID.randomUUID(),
                        List.of(),
                        null,
                        branch);
        assertEquals(
                request, LkjWorkspaceCodec.readRequest(LkjWorkspaceCodec.writeRequest(request)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new LkjWorkspace.Request(
                                9,
                                12,
                                LkjWorkspace.Operation.BRANCH,
                                request.route(),
                                List.of("update"),
                                null,
                                branch));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new LkjWorkspace.BranchChange(
                                LkjWorkspace.BranchAction.DELETE, branch.tracks(), null, null));
    }
}
