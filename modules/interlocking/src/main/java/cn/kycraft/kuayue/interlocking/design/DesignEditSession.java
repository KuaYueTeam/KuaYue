package cn.kycraft.kuayue.interlocking.design;

import com.google.gson.Gson;
import com.google.gson.JsonElement;

import java.util.*;
import java.util.function.Consumer;

/** In-memory authoring session. File encoding and UI widgets are outside this API. */
public final class DesignEditSession {
    private static final Gson COPY = new Gson();

    private record Snapshot(
            List<cn.kycraft.kuayue.interlocking.survey.SurveyDocument> sheets, JsonElement edits) {}

    private final Deque<Snapshot> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private InterlockingProject project;
    private boolean modified;

    public InterlockingProject project() {
        return project;
    }

    public boolean modified() {
        return modified;
    }

    public void modified(boolean value) {
        modified = value;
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
        this.modified = modified;
    }

    private Snapshot snapshot() {
        return new Snapshot(project.sheets, COPY.toJsonTree(project.edits));
    }

    private void restore(Snapshot snapshot) {
        project =
                new InterlockingProject(
                        snapshot.sheets,
                        COPY.fromJson(snapshot.edits, InterlockingProject.Edits.class));
    }

    public void edit(Consumer<InterlockingProject> operation) {
        apply(operation, true);
    }

    public void editGraph(Consumer<InterlockingProject> operation) {
        apply(operation, false);
    }

    private void apply(Consumer<InterlockingProject> operation, boolean rebuild) {
        Objects.requireNonNull(project, "Open a document first");
        Snapshot before = snapshot();
        boolean wasModified = modified;
        try {
            operation.accept(project);
            if (rebuild) project.normalize();
        } catch (RuntimeException failure) {
            restore(before);
            modified = wasModified;
            throw failure;
        }
        undo.addLast(before);
        while (undo.size() > 24) undo.removeFirst();
        redo.clear();
        modified = true;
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
        modified = true;
        return true;
    }
}
