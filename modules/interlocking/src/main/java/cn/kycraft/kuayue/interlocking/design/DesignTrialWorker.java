package cn.kycraft.kuayue.interlocking.design;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs {@link DesignTrial#advance} on a dedicated daemon thread so editor trial simulation never
 * blocks the client render/tick thread. A slot remains reserved until the UI consumes its result.
 */
final class DesignTrialWorker {
    record Completed(
            DesignTrial trial,
            InterlockingProject project,
            String pageId,
            DesignTrial.Step step,
            DesignTrial.Snapshot snapshot,
            LogicGraph.Preview preview,
            Throwable error) {
        boolean belongsTo(DesignTrial session, InterlockingProject document) {
            return trial == session && project == document;
        }

        LogicGraph.Preview previewFor(InterlockingProject.Page page) {
            return page != null && page.id().equals(pageId) ? preview : null;
        }
    }

    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor(
                    r -> {
                        var t = new Thread(r, "kuayue-design-trial");
                        t.setDaemon(true);
                        return t;
                    });

    private final AtomicReference<Completed> completed = new AtomicReference<>();
    private volatile Future<?> inFlight;

    boolean isRunning() {
        var job = inFlight;
        return job != null && !job.isDone();
    }

    boolean occupied() {
        return inFlight != null;
    }

    // Copy authoring state on its owner thread. Only the worker constructs and evaluates
    // the private project, including lazy graph, template, bus and departure caches.
    private static final class Program {
        private final java.util.List<cn.kycraft.kuayue.interlocking.survey.SurveyDocument> sheets;
        private final InterlockingProject.Edits edits;
        private InterlockingProject compiled;

        Program(InterlockingProject source) {
            sheets = source.available.stream().map(sheet -> sheet.copy()).toList();
            edits = source.edits.copy();
        }

        InterlockingProject project() {
            if (compiled == null) compiled = new InterlockingProject(sheets, edits);
            return compiled;
        }
    }

    private Object revision;
    private Program program;

    boolean submit(DesignTrial trial, InterlockingProject project, String pageId, LogicGraph graph) {
        return submit(trial, project, null, pageId, graph);
    }

    synchronized boolean submit(DesignTrial trial, InterlockingProject project, Object documentRevision,
            String pageId, LogicGraph graph) {
        if (trial == null || project == null || occupied() || trial.failed()) return false;
        if (documentRevision == null || revision != documentRevision) {
            program = new Program(project);
            revision = documentRevision;
        }
        var input = program;
        var graphSnapshot = graph == null ? null : graph.copy();
        inFlight =
                EXECUTOR.submit(
                        () -> {
                            try {
                                var compiled = input.project();
                                trial.useProgram(compiled);
                                var step = trial.advance(compiled, pageId, graphSnapshot);
                                var snapshot = trial.snapshot();
                                LogicGraph.Preview preview =
                                        graphSnapshot != null
                                                        && pageId != null
                                                        && !pageId.isEmpty()
                                                ? snapshot.preview(compiled, pageId, graphSnapshot)
                                                : null;
                                completed.set(
                                        new Completed(
                                                trial,
                                                project,
                                                pageId,
                                                step,
                                                snapshot,
                                                preview,
                                                null));
                            } catch (Throwable t) {
                                trial.failStep();
                                completed.set(
                                        new Completed(trial, project, pageId, null, null, null, t));
                            }
                        });
        return true;
    }

    synchronized Completed poll() {
        if (isRunning()) return null;
        var result = completed.getAndSet(null);
        if (result != null) inFlight = null;
        return result;
    }

    // Headless tests only. Waiting or interruption never transfers ownership.
    void awaitIdle() {
        var f = inFlight;
        if (f != null && !f.isDone()) {
            try {
                f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException ignored) {
                // Exception is delivered via poll() / completed reference.
            }
        }
    }
}
