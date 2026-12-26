package cn.kycraft.kuayue.interlocking.design;

import java.util.ArrayDeque;
import java.util.Deque;

/** Hands completed steps back to the editor at tick boundaries without blocking the render thread. */
final class DesignTrials {
    // Each document has its own trial. A replacement project invalidates work even in the same document.
    record Owner(DesignTrial trial, InterlockingProject project) {
        boolean accepts(DesignTrialWorker.Completed result) {
            return result.trial() == trial && result.project() == project;
        }
    }

    private record Deferred(Owner owner, Runnable action) {}

    private final DesignLayout ui;
    private final DesignTrialWorker worker = new DesignTrialWorker();
    private final Deque<Deferred> deferred = new ArrayDeque<>();

    DesignTrials(DesignLayout ui) {
        this.ui = ui;
    }

    boolean occupied() {
        return worker.occupied();
    }

    private Owner owner() {
        return new Owner(ui.trial, ui.project);
    }

    boolean afterStep(Runnable action) {
        if (!occupied()) return false;
        deferred.addLast(new Deferred(owner(), action));
        return true;
    }

    void advance() {
        if (ui.project == null || occupied() || ui.trial.failed()) return;
        String pageId = ui.page == null ? "" : ui.page.id();
        if (worker.submit(ui.trial, ui.project, ui.session().revision(), pageId, ui.graph))
            ui.trialPanel.controls();
    }

    void resume() {
        if (ui.testing && ui.library.running && !ui.busy()) advance();
    }

    void drain() {
        var done = worker.poll();
        if (done != null && owner().accepts(done)) accept(done);
        ui.trialPanel.controls();
        while (!occupied() && !deferred.isEmpty()) {
            var next = deferred.removeFirst();
            if (next.owner().equals(owner())) ui.attempt(next.action());
        }
    }

    private void accept(DesignTrialWorker.Completed done) {
        ui.dirtyInspector = true;
        if (done.error() != null) {
            ui.library.running = false;
            ui.status("试算失败，请重置试算 · " + done.error().getMessage());
            return;
        }
        ui.status(ui.trialPanel.record(done.step()));
        var preview = previewFor(done, ui.page);
        if (preview != null) ui.preview = preview;
        else ui.evaluate();
    }

    static LogicGraph.Preview previewFor(DesignTrialWorker.Completed done, InterlockingProject.Page page) {
        return page != null && page.id().equals(done.pageId()) ? done.preview() : null;
    }
}
