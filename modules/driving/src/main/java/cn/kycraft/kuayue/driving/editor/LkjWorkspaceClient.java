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
        long submitted = ++sequence;
        sender.accept(new LkjWorkspace.Request(submitted, operation, route, values));
        return submitted;
    }

    public void accept(LkjWorkspace.Snapshot snapshot) {
        view = snapshot;
        project = snapshot.project();
        sequence = Math.max(sequence, snapshot.sequence());
        changed.run();
    }
}
