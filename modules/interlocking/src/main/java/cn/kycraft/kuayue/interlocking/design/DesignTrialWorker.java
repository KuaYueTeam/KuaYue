package cn.kycraft.kuayue.interlocking.design;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs {@link DesignTrial#advance} on a dedicated daemon thread so editor trial simulation never
 * blocks the client render/tick thread. UI mutations call {@link #awaitIdle()} before modifying the
 * active trial or project.
 */
final class DesignTrialWorker {
    record Completed(
            DesignTrial trial,
            InterlockingProject project,
            String pageId,
            DesignTrial.Step step,
            DesignTrial.Snapshot snapshot,
            LogicGraph.Preview preview,
            Throwable error) {}

    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor(
                    r -> {
                        var t = new Thread(r, "kuayue-design-trial");
                        t.setDaemon(true);
                        return t;
                    });

    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicReference<Completed> completed = new AtomicReference<>();
    private volatile Future<?> inFlight;

    boolean isRunning() {
        return running.get();
    }

    boolean submit(
            DesignTrial trial,
            InterlockingProject project,
            String pageId,
            LogicGraph graphSnapshot) {
        if (trial == null || project == null) return false;
        if (!running.compareAndSet(false, true)) return false;
        inFlight =
                EXECUTOR.submit(
                        () -> {
                            try {
                                var step = trial.advance(project, pageId, graphSnapshot);
                                var snapshot = trial.snapshot();
                                LogicGraph.Preview preview =
                                        graphSnapshot != null
                                                        && pageId != null
                                                        && !pageId.isEmpty()
                                                ? snapshot.preview(project, pageId, graphSnapshot)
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
                                completed.set(
                                        new Completed(trial, project, pageId, null, null, null, t));
                            } finally {
                                running.set(false);
                            }
                        });
        return true;
    }

    Completed poll() {
        return completed.getAndSet(null);
    }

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
        inFlight = null;
    }

    void clearPending() {
        completed.set(null);
    }
}
