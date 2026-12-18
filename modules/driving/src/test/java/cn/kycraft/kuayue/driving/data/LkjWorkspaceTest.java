package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.storage.*;

import net.minecraft.network.chat.contents.TranslatableContents;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

class LkjWorkspaceTest {
    @TempDir Path root;

    private final class Host implements LkjWorkspaceHost {
        final WorkVolume volume = new PathWorkVolume(UUID.randomUUID(), root);
        final WorkFiles card = new WorkFiles();
        boolean valid = true;

        public WorkVolume volume() {
            return volume;
        }

        public List<SurveyDocument> survey() {
            throw new LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable("test.survey_missing"));
        }

        public void validateCard() {
            if (!valid)
                throw new LkjWorkspace.Failure(
                        net.minecraft.network.chat.Component.translatable("test.card_replaced"));
        }

        public List<WorkFiles.Entry> cardFiles() {
            validateCard();
            return card.list();
        }

        public Optional<WorkFiles.Entry> readCard(String name) {
            validateCard();
            return card.read(name);
        }

        public void writeCard(WorkFiles.Entry file) {
            validateCard();
            card.put(file);
        }

        public void deleteCard(String name) {
            validateCard();
            card.delete(name);
        }

        public void eraseCard() {
            validateCard();
            card.clear();
        }

        public long cardSize() {
            validateCard();
            return card.size();
        }
    }

    private static void act(
            LkjWorkspace workspace,
            long sequence,
            LkjWorkspace.Operation operation,
            String... values) {
        workspace.execute(new LkjWorkspace.Request(sequence, operation, null, List.of(values)));
    }

    @Test
    void requestsAreOrderedAndSessionsAreIndependent() {
        var host = new Host();
        var first = new LkjWorkspace(host, false);
        var second = new LkjWorkspace(host, false);
        act(first, 2, NEW, "A", "a/project.nbt");
        act(first, 1, NEW, "stale", "stale/project.nbt");
        assertEquals("A", first.snapshot().project().name());
        assertEquals(2, first.snapshot().sequence());
        assertEquals("", second.snapshot().project().name());
        assertNotEquals(first.snapshot().project().id(), second.snapshot().project().id());
    }

    @Test
    void saveAndOpenRetainTheExistingProjectFormat() throws Exception {
        var host = new Host();
        var first = new LkjWorkspace(host, false);
        act(first, 1, NEW, "Saved", "saved/project.nbt");
        act(first, 2, SAVE);
        assertEquals(
                first.snapshot().project(),
                LkjDataCodec.decodeProject(host.volume.read("saved/project.nbt")));
        var second = new LkjWorkspace(host, false);
        act(second, 1, OPEN, "saved/project.nbt");
        assertEquals(first.snapshot().project(), second.snapshot().project());
    }

    @Test
    void cancellingKeepsCompletedFilesAndDropsPendingFiles() throws Exception {
        var host = new Host();
        host.volume.write("lkj/default/output/a.dat", new byte[] {1});
        host.volume.write("lkj/default/output/b.dat", new byte[] {2});
        var workspace = new LkjWorkspace(host, true);
        act(workspace, 1, WRITE_CARD, "a.dat", "b.dat");
        workspace.step();
        act(workspace, 2, CANCEL);
        workspace.step();
        assertFalse(workspace.busy());
        assertEquals(
                List.of("a.dat"), host.card.list().stream().map(WorkFiles.Entry::name).toList());
        assertEquals(1, workspace.snapshot().completed());
        assertEquals(2, workspace.snapshot().total());
        assertEquals(
                "workspace.kuayue.cancelled",
                ((TranslatableContents) workspace.snapshot().status().getContents()).getKey());
    }

    @Test
    void replacingBoundCardStopsFurtherWrites() throws Exception {
        var host = new Host();
        host.volume.write("lkj/default/output/a.dat", new byte[] {1});
        host.volume.write("lkj/default/output/b.dat", new byte[] {2});
        var workspace = new LkjWorkspace(host, true);
        act(workspace, 1, WRITE_CARD, "a.dat", "b.dat");
        workspace.step();
        host.valid = false;
        workspace.step();
        assertFalse(workspace.busy());
        assertTrue(workspace.snapshot().failed());
        assertEquals(1, host.card.list().size());
        assertEquals(1, workspace.snapshot().completed());
    }

    @Test
    void failedImportIsStructuredAndDoesNotChangeProject() {
        var workspace = new LkjWorkspace(new Host(), false);
        var project = workspace.snapshot().project();
        act(workspace, 1, IMPORT_OPTIONS);
        assertTrue(workspace.snapshot().failed());
        assertEquals(IMPORT_OPTIONS, workspace.snapshot().operation());
        assertEquals(project, workspace.snapshot().project());
        assertEquals(
                "test.survey_missing",
                ((TranslatableContents) workspace.snapshot().status().getContents()).getKey());
    }

    @Test
    void busyWorkspaceRejectsEditsUntilCancelled() throws Exception {
        var host = new Host();
        host.volume.write("lkj/default/output/a.dat", new byte[] {1});
        var workspace = new LkjWorkspace(host, true);
        act(workspace, 1, WRITE_CARD, "a.dat");
        act(workspace, 2, NEW, "rejected", "bad/project.nbt");
        assertTrue(workspace.snapshot().failed());
        assertEquals("", workspace.snapshot().project().name());
        act(workspace, 3, CANCEL);
        assertFalse(workspace.snapshot().failed());
        assertFalse(workspace.busy());
    }

    @Test
    void invalidFileBatchDoesNotLeaveAPartialQueue() {
        var host = new Host();
        var workspace = new LkjWorkspace(host, true);
        act(workspace, 1, WRITE_CARD, "valid.dat", "../invalid.dat");
        assertTrue(workspace.snapshot().failed());
        assertFalse(workspace.busy());
        assertTrue(host.card.list().isEmpty());
    }

    @Test
    void invalidDirectoryDoesNotReplaceTheCurrentDirectory() {
        var workspace = new LkjWorkspace(new Host(), true);
        act(workspace, 1, DISK, "../outside");
        assertTrue(workspace.snapshot().failed());
        assertEquals("lkj/default/output", workspace.snapshot().directory());
    }
    @Test
    void namedEditCommandsExecuteAndRejectMalformedDraftsWithoutChangingTheProject() throws Exception {
        var host = new Host();
        var project = LkjFilePipelineTest.project();
        new LkjProjectService(host.volume).save("named/project.nbt", project);
        var workspace = new LkjWorkspace(host, false);
        act(workspace, 1, OPEN, "named/project.nbt");
        var route = project.routes().getFirst().id();
        var fields = new LinkedHashMap<String, String>();
        fields.put("kmh", "45"); fields.put("to", "450"); fields.put("from", "0");
        workspace.execute(new LkjWorkspace.Request(2, EDIT, route,
                LkjRecordSchema.encode(LkjProjectEdits.Kind.LIMIT, 0, fields)));
        assertFalse(workspace.snapshot().failed());
        assertEquals(45, workspace.snapshot().project().routes().getFirst().limits().getFirst().kmh());
        var accepted = workspace.snapshot().project();
        fields.put("kmh", "NaN");
        workspace.execute(new LkjWorkspace.Request(3, EDIT, route,
                LkjRecordSchema.encode(LkjProjectEdits.Kind.LIMIT, 0, fields)));
        assertTrue(workspace.snapshot().failed());
        assertEquals(accepted, workspace.snapshot().project());
        var text = (TranslatableContents) workspace.snapshot().status().getContents();
        assertEquals("workspace.kuayue.error.field_value", text.getKey());
    }
}
