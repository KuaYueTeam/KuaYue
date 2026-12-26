package cn.kycraft.kuayue.driving.editor;

import cn.kycraft.kuayue.driving.data.*;

import java.util.*;
import java.util.function.Consumer;

/** Display mirror belonging to one menu. The menu supplies LDLib's UI event sender. */
public final class LkjWorkspaceClient {
    public LkjWorkspace.Snapshot view;
    public LkjData.Project project = LkjData.Project.empty("");
    private final Consumer<LkjWorkspace.Request> sender;
    private long sequence;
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
                        sequence + 1, view.revision(), operation, route, values, null, null);
        sequence = request.sequence();
        sender.accept(request);
        return sequence;
    }

    /** Submit both numbers against the same project revision that opened the dialog. */
    public long renumber(UUID normal, long revision, String number, String reverse) {
        if (view == null) return -1;
        var request = new LkjWorkspace.Request(++sequence, revision, LkjWorkspace.Operation.RENUMBER,
                normal, List.of(number, reverse), null, null);
        sender.accept(request);
        return sequence;
    }

    /** Refresh the pair selected when the user opened the survey dialog. */
    public long refreshSurvey(UUID normal, long revision, String up, String down) {
        if (view == null) return -1;
        var request = new LkjWorkspace.Request(++sequence, revision, LkjWorkspace.Operation.IMPORT,
                normal, List.of(up, down, ""), null, null);
        sender.accept(request);
        return sequence;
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
                        sequence + 1,
                        target.revision(),
                        operation,
                        target.route(),
                        List.of(),
                        new LkjWorkspace.RecordChange(target.kind(), target.identity(), fields),
                        null);
        sequence = request.sequence();
        sender.accept(request);
        return sequence;
    }

    public long branch(UUID route, long revision, LkjWorkspace.BranchChange change) {
        if (view == null) return -1;
        var request =
                new LkjWorkspace.Request(
                        sequence + 1,
                        revision,
                        LkjWorkspace.Operation.BRANCH,
                        route,
                        List.of(),
                        null,
                        change);
        sequence = request.sequence();
        sender.accept(request);
        return sequence;
    }

    public void accept(LkjWorkspace.Snapshot snapshot) {
        if (view != null && snapshot.sequence() < view.sequence()) return;
        view = snapshot;
        project = snapshot.project();
        sequence = Math.max(sequence, snapshot.sequence());
        changed.run();
    }
}
