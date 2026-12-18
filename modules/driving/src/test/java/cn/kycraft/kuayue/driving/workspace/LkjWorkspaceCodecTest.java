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
                        LkjWorkspace.Operation.EDIT,
                        UUID.randomUUID(),
                        LkjRecordSchema.encode(LkjProjectEdits.Kind.GRADE, 0, Map.of("from", "1", "to", "2", "perMille", "3")));
        assertEquals(
                request, LkjWorkspaceCodec.readRequest(LkjWorkspaceCodec.writeRequest(request)));
    }

    @Test
    void malformedOperationsAndOversizedArgumentsAreRejected() {
        var tag =
                LkjWorkspaceCodec.writeRequest(
                        new LkjWorkspace.Request(1, LkjWorkspace.Operation.SAVE, null, List.of()));
        tag.putString("operation", "unknown");
        assertThrows(IllegalArgumentException.class, () -> LkjWorkspaceCodec.readRequest(tag));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new LkjWorkspace.Request(
                                1, LkjWorkspace.Operation.SAVE, null, List.of("a".repeat(2049))));
    }

    @Test
    void clientMirrorsBelongToTheirMenu() {
        var sent = new ArrayList<LkjWorkspace.Request>();
        var first = new LkjWorkspaceClient(sent::add);
        var second = new LkjWorkspaceClient(request -> fail("Second menu must remain untouched"));
        first.accept(snapshot(7));
        assertEquals(8, first.action(LkjWorkspace.Operation.SAVE, null));
        assertNull(second.view);
        assertEquals(8, sent.getFirst().sequence());
        assertEquals(-1, second.action(LkjWorkspace.Operation.SAVE, null));
    }
}
