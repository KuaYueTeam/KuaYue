package cn.kycraft.kuayue.interlocking.design;

import java.util.*;
import java.util.function.Consumer;

/** In-memory authoring session. File encoding and UI widgets are outside this API. */
public final class DesignEditSession {
    private record Snapshot(
            List<cn.kycraft.kuayue.interlocking.survey.SurveyDocument> sheets,
            InterlockingProject.Edits edits, Object survey, Object revision) {}

    private final Deque<Snapshot> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private InterlockingProject project;
    private Object survey = new Object();
    private Object revision = new Object();
    private Object saved = revision;

    public InterlockingProject project() {
        return project;
    }

    Object revision() { return revision; }

    public boolean modified() {
        return revision != saved;
    }

    public void modified(boolean value) {
        if (value) revision = new Object();
        else saved = revision;
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() {
        return !redo.isEmpty();
    }

    public void open(InterlockingProject value, boolean modified) {
        project = Objects.requireNonNull(value);
        undo.clear();
        redo.clear();
        survey = new Object();
        revision = new Object();
        saved = modified ? null : revision;
    }

    private Snapshot snapshot() {
        return new Snapshot(project.available, project.edits.copy(), survey, revision);
    }

    private void restore(Snapshot snapshot) {
        project = new InterlockingProject(snapshot.sheets, snapshot.edits.copy());
        survey = snapshot.survey;
        revision = snapshot.revision;
    }

    public void edit(Consumer<InterlockingProject> operation) {
        apply(operation, true);
    }

    public void editGraph(Consumer<InterlockingProject> operation) {
        apply(operation, false);
    }

    /** Atomically replaces the active project (for generated 6502 assemblies) with undo support. */
    public void replace(InterlockingProject next) {
        Objects.requireNonNull(next, "Replacement project cannot be null");
        if (project != null) {
            undo.addLast(snapshot());
            while (undo.size() > 24) undo.removeFirst();
        }
        project = next;
        redo.clear();
        revision = new Object();
    }

    void replaceSurvey(InterlockingProject next) {
        replace(next);
        survey = new Object();
    }

    boolean crossesSurvey(boolean forward) {
        var target = (forward ? redo : undo).peekLast();
        return target != null && survey != target.survey;
    }

    void acceptSurveyHistory(boolean forward, InterlockingProject accepted) {
        if (!crossesSurvey(forward)) throw new IllegalStateException("底图历史已变化");
        var from = forward ? redo : undo;
        var to = forward ? undo : redo;
        to.addLast(snapshot());
        var restored = from.removeLast();
        survey = restored.survey;
        revision = restored.revision;
        sync(accepted);
    }

    // Updating the working copy or acknowledging a save must not discard survey history.
    void sync(InterlockingProject value) {
        project = Objects.requireNonNull(value);
    }

    private void apply(Consumer<InterlockingProject> operation, boolean rebuild) {
        Objects.requireNonNull(project, "Open a document first");
        Snapshot before = snapshot();
        Object savePoint = saved;
        try {
            operation.accept(project);
            if (rebuild) project.normalize();
        } catch (RuntimeException failure) {
            restore(before);
            saved = savePoint;
            throw failure;
        }
        undo.addLast(before);
        while (undo.size() > 24) undo.removeFirst();
        redo.clear();
        revision = new Object();
    }

    public boolean undo() {
        return restore(undo, redo);
    }

    public boolean redo() {
        return restore(redo, undo);
    }

    private boolean restore(Deque<Snapshot> source, Deque<Snapshot> target) {
        if (source.isEmpty()) return false;
        Snapshot before = snapshot(), next = source.peekLast();
        restore(next);
        source.removeLast();
        target.addLast(before);
        return true;
    }
}
