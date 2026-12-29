package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient;
import cn.kycraft.kuayue.driving.workspace.LkjWorkspaceCodec;
import cn.kycraft.kuayue.interlocking.survey.LkjSurveyImportTest;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.interlocking.survey.SurveyFixtures;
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
        int deletes;

        public void deleteCardFiles(Set<String> names) {
            validateCard();
            deletes++;
            names.forEach(card::delete);
        }
        List<SurveyDocument> drawings = List.of();

        public WorkVolume volume() {
            return volume;
        }

        public List<SurveyDocument> survey() {
            if (!drawings.isEmpty()) return drawings;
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
        workspace.execute(
                new LkjWorkspace.Request(
                        sequence,
                        workspace.snapshot().revision(),
                        operation,
                        null,
                        List.of(values),
                        null,
                        null));
    }

    private static LkjWorkspace.Request choices(LkjWorkspace.Snapshot review,
            List<LkjSurveyUpdate.Decision> decisions) {
        var sent = new ArrayList<LkjWorkspace.Request>();
        var client = new LkjWorkspaceClient(sent::add);
        client.accept(review);
        client.applySurvey(review, decisions);
        return LkjWorkspaceCodec.readRequest(LkjWorkspaceCodec.writeRequest(sent.getFirst()));
    }

    private static void applyProposed(LkjWorkspace workspace) {
        var view = workspace.snapshot();
        workspace.execute(choices(view, view.surveyRows().stream().map(LkjSurveyUpdate.Row::proposed).toList()));
        assertFalse(workspace.snapshot().failed(), () -> workspace.snapshot().status().getString());
    }

    @Test
    void onlyTheSavedProjectCarriesDrawingsThroughWorkspaceEdits() throws Exception {
        var host = new Host();
        host.drawings = LkjSurveyImportTest.papers();
        var workspace = new LkjWorkspace(host, false);
        act(workspace, 10, SURVEY_PREVIEW);
        applyProposed(workspace);
        host.drawings = List.of();
        act(workspace, 1, IMPORT_OPTIONS);
        var options = workspace.snapshot().importOptions();
        var up = options.stream().filter(o -> o.direction() == LkjData.LineDirection.UP).findFirst().orElseThrow();
        var down = options.stream().filter(o -> o.direction() == LkjData.LineDirection.DOWN).findFirst().orElseThrow();
        act(workspace, 2, IMPORT, up.id().toString(), down.id().toString(), "甲乙");
        assertFalse(workspace.snapshot().failed());
        var imported = workspace.snapshot().project();
        assertEquals(1, imported.survey().snapshots().size());
        var wire = LkjDataCodec.writeTableView(imported);
        var client = LkjDataCodec.readProject(wire);
        assertEquals(imported.routes(), client.routes());
        assertEquals(imported.journeys(), client.journeys());
        assertEquals(LkjSurveyData.EMPTY, client.survey());

        host.drawings = List.of();
        act(workspace, 3, OUTPUT, "lkj/other");
        act(workspace, 4, SAVE, "lkj/project.nbt");
        assertFalse(workspace.snapshot().failed());
        var fresh = new LkjWorkspace(host, false);
        act(fresh, 1, OPEN, "lkj/project.nbt");
        assertEquals(imported.withOutputDirectory("lkj/other"), fresh.snapshot().project());
    }

    @Test
    void scanStationsThenIntervalAndBuildAJourneyOfflineFromTheReopenedLibrary() throws Exception {
        var docs = SurveyFixtures.papers(false);
        var host = new Host();
        var workspace = new LkjWorkspace(host, false);
        host.drawings = docs.subList(0, 2);
        act(workspace, 1, SURVEY_PREVIEW);
        assertTrue(workspace.snapshot().project().survey().library().isEmpty());
        applyProposed(workspace);
        assertEquals(1, workspace.snapshot().revision());
        act(workspace, 2, IMPORT_OPTIONS);
        assertTrue(workspace.snapshot().importOptions().isEmpty());
        assertEquals(2, workspace.snapshot().project().survey().library().size());

        host.drawings = List.of(docs.getLast());
        act(workspace, 3, SURVEY_PREVIEW);
        assertEquals(List.of(LkjSurveyUpdate.Change.RETAINED, LkjSurveyUpdate.Change.RETAINED,
                        LkjSurveyUpdate.Change.ADDED),
                workspace.snapshot().surveyRows().stream().map(LkjSurveyUpdate.Row::change).toList());
        assertFalse(workspace.snapshot().surveyRows().getLast().station());
        applyProposed(workspace);
        assertEquals(2, workspace.snapshot().revision());
        assertTrue(workspace.snapshot().project().journeys().isEmpty());
        act(workspace, 4, SAVE, "lkj/split.nbt");
        assertFalse(workspace.snapshot().failed());

        host.drawings = List.of();
        var reopened = new LkjWorkspace(host, false);
        act(reopened, 1, OPEN, "lkj/split.nbt");
        act(reopened, 2, SURVEY_LIBRARY);
        assertEquals(3, reopened.snapshot().surveyRows().size());
        act(reopened, 3, IMPORT_OPTIONS);
        var options = reopened.snapshot().importOptions();
        assertEquals(2, options.size());
        var up = options.stream().filter(o -> o.direction() == LkjData.LineDirection.UP).findFirst().orElseThrow();
        var down = options.stream().filter(o -> o.direction() == LkjData.LineDirection.DOWN).findFirst().orElseThrow();
        act(reopened, 4, IMPORT, up.id().toString(), down.id().toString(), "甲乙");
        var before = reopened.snapshot().project();
        assertEquals(1, before.journeys().size());
        assertEquals(3, before.survey().snapshots().getFirst().drawings().size());

        act(reopened, 5, SURVEY_LIBRARY);
        var review = reopened.snapshot();
        reopened.execute(choices(review, List.of(LkjSurveyUpdate.Decision.KEEP,
                LkjSurveyUpdate.Decision.KEEP, LkjSurveyUpdate.Decision.REMOVE)));
        var after = reopened.snapshot().project();
        assertEquals(2, after.survey().library().size());
        assertEquals(before.routes(), after.routes());
        assertEquals(before.journeys(), after.journeys());
        assertEquals(before.survey().snapshots(), after.survey().snapshots());
        act(reopened, 6, IMPORT_OPTIONS);
        assertTrue(reopened.snapshot().importOptions().isEmpty());
        act(reopened, 7, UNDO);
        assertEquals(before, reopened.snapshot().project());
    }

    @Test
    void atlasDecisionsStayInOrderAcrossRequestChunks() {
        var host = new Host();
        var workspace = new LkjWorkspace(host, false);
        var sheets = new ArrayList<SurveyDocument>();
        while (sheets.size() <= LkjWorkspace.MAX_TEXT_LENGTH) sheets.addAll(LkjSurveyImportTest.papers());
        host.drawings = sheets;
        act(workspace, 1, SURVEY_PREVIEW);
        var selected = new ArrayList<>(Collections.nCopies(sheets.size(), LkjSurveyUpdate.Decision.KEEP));
        selected.set(LkjWorkspace.MAX_TEXT_LENGTH - 1, LkjSurveyUpdate.Decision.USE_SCAN);
        selected.set(LkjWorkspace.MAX_TEXT_LENGTH, LkjSurveyUpdate.Decision.USE_SCAN);
        var request = choices(workspace.snapshot(), selected);
        assertEquals(3, request.values().size());
        workspace.execute(request);
        assertFalse(workspace.snapshot().failed());
        assertEquals(sheets.subList(LkjWorkspace.MAX_TEXT_LENGTH - 1, LkjWorkspace.MAX_TEXT_LENGTH + 1),
                workspace.snapshot().project().survey().documents());
    }

    @Test
    void previousReviewCannotApplyItsSelectionToAnotherScanOrAClosedList() {
        var host = new Host();
        var workspace = new LkjWorkspace(host, false);
        var papers = LkjSurveyImportTest.papers();
        host.drawings = List.of(papers.getFirst());
        act(workspace, 1, SURVEY_PREVIEW);
        var old = choices(workspace.snapshot(), List.of(LkjSurveyUpdate.Decision.USE_SCAN));
        host.drawings = List.of(papers.getLast());
        act(workspace, 2, SURVEY_PREVIEW);
        workspace.execute(old);
        assertTrue(workspace.snapshot().conflict());
        assertTrue(workspace.snapshot().project().survey().library().isEmpty());
        act(workspace, 3, SURVEY_PREVIEW);
        var pending = choices(workspace.snapshot(), List.of(LkjSurveyUpdate.Decision.USE_SCAN));
        assertTrue(workspace.dismiss(workspace.snapshot().sequence()));
        workspace.execute(pending);
        assertTrue(workspace.snapshot().conflict());
        assertEquals(0, workspace.snapshot().revision());
        assertTrue(workspace.snapshot().project().survey().library().isEmpty());
    }

    @Test
    void reviewedScanIsFrozenAndUnchangedSheetsDoNotAddUndoEntries() {
        var host = new Host();
        var workspace = new LkjWorkspace(host, false);
        var docs = LkjSurveyImportTest.papers();
        host.drawings = docs;
        act(workspace, 1, SURVEY_PREVIEW);
        host.drawings = List.of();
        applyProposed(workspace);
        assertEquals(docs, workspace.snapshot().project().survey().documents());
        host.drawings = docs;
        act(workspace, 2, SURVEY_PREVIEW);
        assertTrue(workspace.snapshot().surveyRows().stream()
                .allMatch(row -> row.change() == LkjSurveyUpdate.Change.UNCHANGED));
        applyProposed(workspace);
        assertEquals(1, workspace.snapshot().revision());
        act(workspace, 3, UNDO);
        assertTrue(workspace.snapshot().project().survey().library().isEmpty());
    }

    @Test
    void invalidSelectionsNeverPartiallyRemoveTheLibraryOrLeaveOldCandidates() {
        var host = new Host();
        var workspace = new LkjWorkspace(host, false);
        host.drawings = LkjSurveyImportTest.papers();
        act(workspace, 1, SURVEY_PREVIEW);
        applyProposed(workspace);
        var original = workspace.snapshot().project();
        act(workspace, 2, IMPORT_OPTIONS);
        assertEquals(2, workspace.snapshot().importOptions().size());
        act(workspace, 3, SURVEY_LIBRARY);
        assertTrue(workspace.snapshot().importOptions().isEmpty());
        workspace.execute(choices(workspace.snapshot(), List.of(
                LkjSurveyUpdate.Decision.REMOVE, LkjSurveyUpdate.Decision.USE_SCAN)));
        assertTrue(workspace.snapshot().failed());
        assertSame(original, workspace.snapshot().project());
        act(workspace, 4, SURVEY_LIBRARY);
        workspace.execute(choices(workspace.snapshot(), List.of(LkjSurveyUpdate.Decision.REMOVE)));
        assertTrue(workspace.snapshot().failed());
        assertSame(original, workspace.snapshot().project());
        act(workspace, 5, SURVEY_LIBRARY);
        act(workspace, 6, SURVEY_APPLY, Long.toString(workspace.snapshot().sequence()), "-?");
        assertTrue(workspace.snapshot().failed());
        assertSame(original, workspace.snapshot().project());
    }

    @Test
    void pairedNumberEditIsOneRevisionAndUndoRestoresBothNumbers() throws Exception {
        var host = new Host();
        var w = new LkjWorkspace(host, false);
        var p = cn.kycraft.kuayue.interlocking.survey.LkjReverseJourneyTest.fixture();
        w.project = p;
        var id = p.journeys().getFirst().id();
        w.execute(new LkjWorkspace.Request(1, 0, RENUMBER, id, List.of("20", "20"), null, null));
        assertTrue(w.snapshot().failed());
        assertEquals(p, w.snapshot().project());
        var cmd = new LkjWorkspace.Request(2, 0, RENUMBER, id, List.of("20", ""), null, null);
        var codec = cn.kycraft.kuayue.driving.workspace.LkjWorkspaceCodec.writeRequest(cmd);
        w.execute(cn.kycraft.kuayue.driving.workspace.LkjWorkspaceCodec.readRequest(codec));
        assertFalse(w.snapshot().failed());
        assertEquals(1, w.snapshot().revision());
        assertTrue(w.snapshot().project().reverseOf(id).orElseThrow().inactive());
        assertEquals(20, w.snapshot().project().journey(id).orElseThrow().number());
        w.execute(new LkjWorkspace.Request(3, 0, RENUMBER, id, List.of("31", "32"), null, null));
        assertTrue(w.snapshot().conflict());
        act(w, 4, UNDO);
        assertEquals(p, w.snapshot().project());
    }

    @Test
    void requestsAreOrderedAndSessionsAreIndependent() {
        var host = new Host();
        var first = new LkjWorkspace(host, false);
        var second = new LkjWorkspace(host, false);
        act(first, 2, NEW, "A", "a/project.nbt");
        act(first, 1, CHECK);
        act(first, 2, NEW, "stale", "stale/project.nbt");
        assertEquals("A", first.snapshot().project().name());
        assertEquals(2, first.snapshot().sequence());
        assertEquals("", second.snapshot().project().name());
        assertNotEquals(first.snapshot().project().id(), second.snapshot().project().id());
    }

    @Test
    void operatorsShareOneActionOrderAndOneResultDialog() {
        var workspace = new LkjWorkspace(new Host(), false);
        var a = new cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient(workspace::execute);
        var b = new cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient(workspace::execute);
        var initial = workspace.snapshot();
        a.accept(initial);
        b.accept(initial);
        // Both operators are looking at the same state when they click.
        a.action(CHECK, null);
        b.action(CHECK, null);
        assertEquals(2, workspace.snapshot().sequence());
        assertFalse(workspace.dismiss(1));
        assertFalse(workspace.dismissed());
        for (var viewer : List.of(a, b)) {
            viewer.onDismiss(workspace::dismiss);
            viewer.accept(workspace.snapshot(), workspace.lastRequest(), workspace.dismissed());
            assertEquals(2, viewer.view.sequence());
            assertEquals(CHECK, viewer.view.operation());
            assertFalse(viewer.dismissed());
        }
        b.dismiss();
        a.accept(workspace.snapshot(), workspace.lastRequest(), workspace.dismissed());
        assertTrue(a.dismissed());
        assertFalse(workspace.dismiss(2));
        a.action(CHECK, null);
        assertEquals(3, workspace.snapshot().sequence());
        assertFalse(workspace.dismissed());
    }

    @Test
    void saveAndOpenRoundTripTheCurrentProjectFormat() throws Exception {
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
    void swappingIdleReaderClearsOnlyTheCardDirectory() throws Exception {
        var host = new Host();
        host.volume.write("lkj/default/output/a.dat", new byte[] {1});
        host.card.put("old.dat", new byte[] {2});
        var workspace = new LkjWorkspace(host, true);
        var original = workspace.snapshot();
        assertEquals("old.dat", original.files().getFirst().name());
        host.valid = false;
        workspace.mediaChanged();
        var empty = workspace.snapshot();
        assertTrue(empty.files().isEmpty());
        assertEquals(0, empty.cardContainerBytes());
        assertEquals(original.disk(), empty.disk());
        host.card.clear();
        host.card.put("new.dat", new byte[] {3, 4});
        host.valid = true;
        workspace.mediaChanged();
        var next = workspace.snapshot();
        assertEquals("new.dat", next.files().getFirst().name());
        assertEquals(host.card.size(), next.cardContainerBytes());
        assertEquals(original.disk(), next.disk());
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
    void failedScanIsStructuredAndDoesNotChangeProject() {
        var workspace = new LkjWorkspace(new Host(), false);
        var project = workspace.snapshot().project();
        act(workspace, 1, SURVEY_PREVIEW);
        assertTrue(workspace.snapshot().failed());
        assertEquals(SURVEY_PREVIEW, workspace.snapshot().operation());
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
    void namedEditCommandsExecuteAndRejectMalformedDraftsWithoutChangingTheProject()
            throws Exception {
        var host = new Host();
        var project = LkjFilePipelineTest.project();
        new LkjProjectService(host.volume).save("named/project.nbt", project);
        var workspace = new LkjWorkspace(host, false);
        act(workspace, 1, OPEN, "named/project.nbt");
        var route = project.routes().getFirst().id();
        var fields = new LinkedHashMap<String, String>();
        fields.put("kmh", "45");
        fields.put("to", "450");
        fields.put("from", "0");
        var row =
                LkjProjectEdits.rows(project, route).stream()
                        .filter(it -> it.kind() == LkjProjectEdits.Kind.LIMIT)
                        .findFirst()
                        .orElseThrow();
        workspace.execute(
                new LkjWorkspace.Request(
                        2,
                        workspace.snapshot().revision(),
                        EDIT,
                        route,
                        List.of(),
                        new LkjWorkspace.RecordChange(
                                row.kind(), LkjRecordIdentity.of(project, route, row), fields),
                        null));
        assertFalse(workspace.snapshot().failed());
        assertEquals(
                45, workspace.snapshot().project().routes().getFirst().limits().getFirst().kmh());
        var accepted = workspace.snapshot().project();
        fields.put("kmh", "NaN");
        workspace.execute(
                new LkjWorkspace.Request(
                        3,
                        workspace.snapshot().revision(),
                        EDIT,
                        route,
                        List.of(),
                        new LkjWorkspace.RecordChange(
                                row.kind(),
                                LkjRecordIdentity.of(
                                        accepted,
                                        route,
                                        LkjProjectEdits.rows(accepted, route).stream()
                                                .filter(
                                                        it ->
                                                                it.kind() == row.kind()
                                                                        && it.index()
                                                                                == row.index())
                                                .findFirst()
                                                .orElseThrow()),
                                fields),
                        null));
        assertTrue(workspace.snapshot().failed());
        assertEquals(accepted, workspace.snapshot().project());
        var text = (TranslatableContents) workspace.snapshot().status().getContents();
        assertEquals("workspace.kuayue.error.field_value", text.getKey());
    }

    @Test
    void staleFormIsRejectedAndUndoAlwaysAdvancesRevision() throws Exception {
        var host = new Host();
        var original = LkjFilePipelineTest.project();
        new LkjProjectService(host.volume).save("revision/project.nbt", original);
        var workspace = new LkjWorkspace(host, false);
        var sent = new ArrayList<LkjWorkspace.Request>();
        var client = new cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient(sent::add);
        act(workspace, 1, OPEN, "revision/project.nbt");
        client.accept(workspace.snapshot());
        var route = original.routes().getFirst().id();
        var row =
                LkjProjectEdits.rows(original, route).stream()
                        .filter(r -> r.kind() == LkjProjectEdits.Kind.LIMIT)
                        .findFirst()
                        .orElseThrow();
        var target = client.target(route, row);
        long openedRevision = workspace.snapshot().revision();
        act(workspace, 2, OUTPUT, "revision/other");
        assertEquals(openedRevision + 1, workspace.snapshot().revision());
        var accepted = workspace.snapshot().project();
        client.accept(workspace.snapshot());
        client.change(EDIT, target, Map.of("from", "0", "to", "450", "kmh", "45"));
        var stale = sent.getFirst();
        assertEquals(openedRevision, stale.revision());
        assertTrue(stale.values().isEmpty());
        workspace.execute(stale);
        assertTrue(workspace.snapshot().failed());
        assertTrue(workspace.snapshot().conflict());
        assertEquals(accepted, workspace.snapshot().project());
        act(workspace, 4, UNDO);
        assertFalse(workspace.snapshot().failed());
        assertEquals(original, workspace.snapshot().project());
        assertEquals(openedRevision + 2, workspace.snapshot().revision());
        client.accept(workspace.snapshot());
        var current = client.target(route, row);
        client.change(EDIT, current, Map.of("from", "0", "to", "450", "kmh", "45"));
        workspace.execute(sent.getLast());
        assertFalse(workspace.snapshot().failed());
        assertFalse(workspace.snapshot().conflict());
        assertNotEquals(original, workspace.snapshot().project());
        assertEquals(openedRevision + 3, workspace.snapshot().revision());
    }

    @Test
    void stableIdentitiesSurviveReorderingAndNativeEditsAndRejectMissingTargets() {
        var project = LkjFilePipelineTest.project();
        var route = project.routes().getFirst().id();
        var rows = LkjProjectEdits.rows(project, route);
        var limit =
                rows.stream()
                        .filter(r -> r.kind() == LkjProjectEdits.Kind.LIMIT && r.index() == 2)
                        .findFirst()
                        .orElseThrow();
        var identity = LkjRecordIdentity.of(project, route, limit);
        var removed = LkjProjectEdits.delete(project, route, LkjProjectEdits.Kind.LIMIT, 0);
        assertEquals(1, LkjRecordIdentity.resolve(removed, route, limit.kind(), identity));
        var signal =
                rows.stream()
                        .filter(r -> r.kind() == LkjProjectEdits.Kind.SIGNAL)
                        .findFirst()
                        .orElseThrow();
        var signalId = LkjRecordIdentity.of(project, route, signal);
        var draft =
                new LinkedHashMap<>(LkjRecordSchema.displayFields(signal.kind(), signal.values()));
        draft.put("number", "Renamed");
        var edited = LkjProjectEdits.edit(project, route, signal.kind(), signal.index(), draft);
        assertEquals(0, LkjRecordIdentity.resolve(edited, route, signal.kind(), signalId));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        LkjRecordIdentity.resolve(
                                removed, route, limit.kind(), UUID.randomUUID().toString()));
    }

    @Test
    void unsupportedLkjProjectVersionIsRejected() {
        var file = LkjDataCodec.writeProject(LkjFilePipelineTest.project());
        file.putInt("SchemaVersion", 999);
        assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.readProject(file));
    }

    @Test
    void compiledFolderIsRememberedForDutyButCannotSupplyANoticeChart() throws Exception {
        var host = new Host();
        var project = LkjFilePipelineTest.project();
        String directory = project.outputDirectory();
        host.volume.publish(directory, LkjDataCodec.compile(project));
        host.volume.write("partial/2KDATA.DAT", new byte[] {1});
        var workspace = new LkjWorkspace(host, true);
        act(workspace, 1, DUTY_FOLDERS);
        assertEquals(List.of(directory), workspace.snapshot().dutyRows());
        act(workspace, 2, DUTY_CATALOG, directory, "remember");
        assertFalse(workspace.snapshot().failed());
        assertEquals(directory, new LkjWorkspace(host, true).snapshot().directory());
        var route = project.routes().getFirst();
        workspace.execute(
                new LkjWorkspace.Request(3, 0, NOTICE_CHART, route.id(), List.of(), null, null));
        var view = workspace.snapshot();
        assertTrue(view.failed());
        assertNull(view.chart());
        assertTrue(view.project().routes().isEmpty());
        act(workspace, 4, DUTY_CATALOG, "partial", "remember");
        assertTrue(workspace.snapshot().failed());
        assertNull(workspace.snapshot().chart());
        assertEquals(directory, new LkjWorkspace(host, true).snapshot().directory());
    }

    @Test
    void uncompiledSurveyOffersBothDirectionsAndRoundTripsPlanWithoutLineNumbers() {
        var host = new Host();
        host.drawings = cn.kycraft.kuayue.interlocking.survey.LkjSurveyImportTest.papers();
        var ws = new LkjWorkspace(host, true);
        act(ws, 1, NOTICE_PATHS);
        var options = ws.snapshot().dutyRows();
        assertEquals(2, options.size(), ws.snapshot().status().getString());
        String row = options.stream().filter(o -> o.contains("下行")).findFirst().orElseThrow();
        var id = UUID.fromString(row.split("\t")[0]);
        ws.execute(new LkjWorkspace.Request(2, 0, NOTICE_CHART, id, List.of(), null, null));
        assertFalse(ws.snapshot().failed(), ws.snapshot().status().getString());
        var tag =
                cn.kycraft.kuayue.driving.workspace.LkjWorkspaceCodec.writeChart(
                        ws.snapshot().chart());
        var chart = cn.kycraft.kuayue.driving.workspace.LkjWorkspaceCodec.readChart(tag);
        assertEquals(ws.snapshot().chart(), chart);
        assertEquals(200, chart.route().length());
        assertEquals(10.125, chart.route().kilometre(125), 1e-6);
        assertEquals(2, chart.stations().size());
        assertEquals(3, chart.path().size());
        assertEquals(4, chart.rails().size());
        assertTrue(ws.snapshot().project().routes().isEmpty());
        act(ws, 3, NOTICE_FILES);
        assertNull(ws.snapshot().chart());
        assertFalse(ws.snapshot().failed());
    }

    @Test
    void writingPinsTheBatchAcrossAConcurrentRecompileAndDeletesOnce() throws Exception {
        var host = new Host();
        var p = LkjFilePipelineTest.project();
        var service = new LkjProjectService(host.volume);
        String path = "lkj/test/draft.nbt", dir = p.outputDirectory();
        assertTrue(service.compile(path, p).published());
        var card = new LkjWorkspace(host, true);
        act(card, 1, OPEN, path);
        assertTrue(card.snapshot().failed());
        act(card, 2, COMPILE);
        assertTrue(card.snapshot().failed());
        act(card, 3, DISK, dir);
        var files = LkjDataCodec.FILES.toArray(String[]::new);
        var original = host.volume.read(dir + "/" + files[2]);
        act(card, 4, WRITE_CARD, files);
        assertTrue(card.busy());
        card.step();
        assertTrue(service.compile(path, p).published());
        assertFalse(Arrays.equals(original, host.volume.read(dir + "/" + files[2])));
        card.step();
        card.step();
        assertFalse(card.busy());
        assertFalse(card.snapshot().failed());
        assertTrue(LkjDataCodec.load(host.card).valid());
        assertArrayEquals(original, host.card.read(files[2]).orElseThrow().bytes());
        act(card, 5, DELETE_CARD, files[2], files[2], files[1]);
        assertEquals(1, host.deletes);
        assertEquals(1, host.card.list().size());
    }

    @Test
    void conflictingFileNamesDoNotTouchTheExistingOutput() throws Exception {
        var host = new Host();
        var service = new LkjProjectService(host.volume);
        var project = LkjFilePipelineTest.project();
        var directory = project.outputDirectory();
        assertTrue(service.compile(directory + "/工程.nbt", project).published());
        for (var name : LkjDataCodec.FILES) {
            var path = directory + "/" + name;
            var original = host.volume.read(path);
            assertThrows(java.io.IOException.class, () -> service.compile(path, project));
            assertArrayEquals(original, host.volume.read(path));
        }
        service.save("lkj/elsewhere/2KDATA.DAT", project);
    }

    @Test
    void rejectsWrongElementTypesAndUnknownBatchFormats() throws Exception {
        var files = LkjDataCodec.compile(LkjFilePipelineTest.project());
        var name = "2KDATA.DAT";
        var tag = LkjDataCodec.decompress(files.read(name).orElseThrow().bytes());
        var wrong = new net.minecraft.nbt.ListTag();
        wrong.add(net.minecraft.nbt.StringTag.valueOf("invalid"));
        var invalid = tag.copy();
        invalid.getList("routes", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).put("grades", wrong);
        files.put(name, LkjDataCodec.compress(invalid));
        assertFalse(LkjDataCodec.load(files).valid());
        tag.putInt("SchemaVersion", 999);
        files.put(name, LkjDataCodec.compress(tag));
        assertFalse(LkjDataCodec.load(files).valid());
        var area = LkjDataCodec.writeFileArea(files);
        area.put("files", wrong);
        assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.readFileArea(area));
        var duplicate = LkjDataCodec.writeFileArea(files);
        var rows = duplicate.getList("files", net.minecraft.nbt.Tag.TAG_COMPOUND);
        rows.add(rows.getFirst().copy());
        assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.readFileArea(duplicate));
    }
}
