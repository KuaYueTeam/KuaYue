package cn.kycraft.kuayue.driving.editor;

import cn.kycraft.kuayue.driving.data.*;

import java.util.*;
import java.util.function.Consumer;

/** Display mirror belonging to one menu. The menu supplies LDLib's UI event sender. */
public final class LkjWorkspaceClient {
    public LkjWorkspace.Snapshot view;
    public LkjData.Project project = LkjData.Project.empty("");
    private final Consumer<LkjWorkspace.Request> sender;
    private long completed = -1;
    private boolean dismissed;
    private java.util.function.LongConsumer close = ignored -> {};

    private static long key() {
        return cn.kycraft.lattice.core.ui.SharedAttachment.requestKey();
    }

    /** Retry key for the last operation, shared by all viewers. It has no ordering semantics. */
    public long completed() { return completed; }

    /** A result closed by one operator remains closed for everyone. */
    public boolean dismissed() { return dismissed; }

    /** Connect the shared result dialog to the current menu. */
    public void onDismiss(java.util.function.LongConsumer close) { this.close = close; }

    /** Close the displayed result once even if another operator is also closing it. */
    public void dismiss() {
        if (view != null && !dismissed) close.accept(view.sequence());
    }

    private Runnable changed = () -> {};

    public LkjWorkspaceClient(Consumer<LkjWorkspace.Request> sender) {
        this.sender = sender;
    }

    public void onChange(Runnable changed) {
        this.changed = changed;
    }

    public long action(LkjWorkspace.Operation operation, UUID route, String... values) {
        return action(operation, route, List.of(values));
    }

    public long action(LkjWorkspace.Operation operation, UUID route, List<String> values) {
        if (view == null) return -1;
        if (operation == LkjWorkspace.Operation.EDIT
                || operation == LkjWorkspace.Operation.DELETE
                || operation == LkjWorkspace.Operation.BRANCH)
            throw new IllegalArgumentException("Record operations require a captured target");
        var request =
                new LkjWorkspace.Request(
                        key(), view.revision(), operation, route, values, null, null);
        sender.accept(request);
        return request.requestId();
    }

    /** Submit both numbers against the same project revision that opened the dialog. */
    public long renumber(UUID normal, long revision, String number, String reverse) {
        if (view == null) return -1;
        var request = new LkjWorkspace.Request(key(), revision, LkjWorkspace.Operation.RENUMBER,
                normal, List.of(number, reverse), null, null);
        sender.accept(request);
        return request.requestId();
    }

    /** Only the server review that produced this exact row order may consume the choices. */
    public long applySurvey(LkjWorkspace.Snapshot reviewed, List<LkjSurveyUpdate.Decision> decisions) {
        return decisions(reviewed, LkjWorkspace.Operation.SURVEY_APPLY,
                decisions.stream().map(LkjSurveyUpdate.Decision::code).toList());
    }

    /** Confirm every device against the exact drawing and route review displayed. */
    public long resolveSignals(LkjWorkspace.Snapshot reviewed, List<Boolean> answers) {
        return decisions(reviewed, LkjWorkspace.Operation.RESOLVE_SIGNALS,
                answers.stream().map(b -> b ? 'Y' : 'N').toList());
    }

    private long decisions(LkjWorkspace.Snapshot reviewed, LkjWorkspace.Operation op, List<Character> decisions) {
        var values = new ArrayList<String>();
        values.add(Long.toString(reviewed.sequence()));
        var chunk = new StringBuilder();
        for (var decision : decisions) {
            chunk.append(decision);
            if (chunk.length() == LkjWorkspace.MAX_TEXT_LENGTH) {
                values.add(chunk.toString());
                chunk.setLength(0);
            }
        }
        if (!chunk.isEmpty()) values.add(chunk.toString());
        var request = new LkjWorkspace.Request(key(), reviewed.revision(), op,
                null, values, null, null);
        sender.accept(request);
        return request.requestId();
    }

    /** Bind the selected rows and edited branch numbers to this particular shared review. */
    public long confirmJourneys(LkjWorkspace.Snapshot review, Map<Integer, Integer> rows) {
        var values = new ArrayList<String>();
        values.add(Long.toString(review.sequence()));
        var chunk = new StringJoiner(",");
        for (var row : rows.entrySet()) {
            var item = row.getKey() + "=" + row.getValue();
            if (chunk.length() + item.length() + 1 > LkjWorkspace.MAX_TEXT_LENGTH) {
                values.add(chunk.toString());
                chunk = new StringJoiner(",");
            }
            chunk.add(item);
        }
        if (chunk.length() > 0) values.add(chunk.toString());
        var operation = review.plan().turns().isEmpty() ? LkjWorkspace.Operation.ADD_JOURNEYS
                : LkjWorkspace.Operation.ADD_TURNS;
        var request = new LkjWorkspace.Request(key(), review.revision(), operation, null, values, null, null);
        sender.accept(request);
        return request.requestId();
    }

    /** Create or replace exactly the journey selected in the network dialog. */
    public long importJourney(long revision, UUID normal, String up, String down, String name) {
        if (view == null) return -1;
        var request = new LkjWorkspace.Request(key(), revision, LkjWorkspace.Operation.IMPORT,
                normal, List.of(up, down, name), null, null);
        sender.accept(request);
        return request.requestId();
    }

    public record Target(UUID route, LkjProjectEdits.Kind kind, String identity, long revision) {}

    public Target target(UUID route, LkjProjectEdits.Row row) {
        if (view == null) throw new IllegalStateException("Workspace not loaded");
        return new Target(
                route, row.kind(), LkjRecordIdentity.of(project, route, row), view.revision());
    }

    public long change(
            LkjWorkspace.Operation operation, Target target, Map<String, String> fields) {
        if (view == null) return -1;
        if (operation != LkjWorkspace.Operation.EDIT && operation != LkjWorkspace.Operation.DELETE)
            throw new IllegalArgumentException("Invalid record operation");
        var request =
                new LkjWorkspace.Request(
                        key(),
                        target.revision(),
                        operation,
                        target.route(),
                        List.of(),
                        new LkjWorkspace.RecordChange(target.kind(), target.identity(), fields),
                        null);
        sender.accept(request);
        return request.requestId();
    }

    /** Bind both selected signals and the destination to the revision shown in the drawing. */
    public long link(UUID origin, long revision, UUID source, UUID destination, UUID target, int number) {
        if (view == null) return -1;
        var request = new LkjWorkspace.Request(key(), revision, LkjWorkspace.Operation.LINK_PATH, origin,
                List.of(source.toString(), destination.toString(), target.toString(), String.valueOf(number)), null, null);
        sender.accept(request);
        return request.requestId();
    }

    public long branch(UUID route, long revision, LkjWorkspace.BranchChange change) {
        if (view == null) return -1;
        var request =
                new LkjWorkspace.Request(
                        key(),
                        revision,
                        LkjWorkspace.Operation.BRANCH,
                        route,
                        List.of(),
                        null,
                        change);
        sender.accept(request);
        return request.requestId();
    }

    public void accept(LkjWorkspace.Snapshot snapshot) {
        accept(snapshot, -1, false);
    }

    /** Apply one server-ordered result, with identical contents on all connected screens. */
    public void accept(LkjWorkspace.Snapshot snapshot, long completed, boolean dismissed) {
        if (view != null && snapshot.sequence() < view.sequence()) return;
        this.completed = completed;
        this.dismissed = dismissed;
        view = snapshot;
        project = snapshot.project();
        changed.run();
    }
}
