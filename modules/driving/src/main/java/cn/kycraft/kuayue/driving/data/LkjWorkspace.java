package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;
import cn.kycraft.kuayue.storage.WorkFiles;
import cn.kycraft.kuayue.storage.WorkVolume;

import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.*;

/** Editing and transfer state owned by one host session. */
public final class LkjWorkspace {
    public static final int MAX_TEXT_LENGTH = 2048;

    public enum Operation {
        NEW,
        OPEN,
        SAVE,
        CHECK,
        COMPILE,
        IMPORT_OPTIONS,
        IMPORT,
        JOIN,
        OUTPUT,
        EDIT,
        BRANCH,
        DELETE,
        UNDO,
        DISK,
        WRITE_CARD,
        READ_CARD,
        DELETE_CARD,
        DELETE_DISK,
        ERASE_CARD,
        CANCEL
    }

    public record RecordChange(
            LkjProjectEdits.Kind kind, String identity, Map<String, String> fields) {
        public RecordChange {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(identity);
            fields = Map.copyOf(fields);
            if (identity.length() > 64
                    || fields.size() > 64
                    || fields.entrySet().stream()
                            .anyMatch(
                                    e ->
                                            e.getKey().length() > 64
                                                    || e.getValue().length() > MAX_TEXT_LENGTH))
                throw new IllegalArgumentException("Invalid record fields");
        }
    }

    public enum BranchAction {
        APPLY,
        UPDATE,
        DELETE
    }

    public record BranchChange(
            BranchAction action, List<UUID> tracks, UUID choice, LkjBranchEdits.Draft draft) {
        public BranchChange {
            Objects.requireNonNull(action);
            tracks = List.copyOf(tracks);
            if (tracks.isEmpty()
                    || tracks.size() > 1024
                    || new HashSet<>(tracks).size() != tracks.size())
                throw new IllegalArgumentException("Invalid branch selection");
            if (action != BranchAction.APPLY && (tracks.size() != 1 || choice == null))
                throw new IllegalArgumentException("Invalid branch target");
            if (action != BranchAction.DELETE) {
                Objects.requireNonNull(draft);
                if (draft.number().length() > 64
                        || draft.journey().length() > 64
                        || draft.direction().length() > 64)
                    throw new IllegalArgumentException("Invalid branch fields");
            }
        }
    }

    public record Request(
            long sequence,
            long revision,
            Operation operation,
            UUID route,
            List<String> values,
            RecordChange record,
            BranchChange branch) {
        public Request {
            Objects.requireNonNull(operation);
            values = List.copyOf(values);
            boolean editsRecord = operation == Operation.EDIT || operation == Operation.DELETE;
            if (editsRecord != (record != null) || editsRecord && !values.isEmpty())
                throw new IllegalArgumentException("Invalid typed record command");
            if ((operation == Operation.BRANCH) != (branch != null)
                    || branch != null && !values.isEmpty())
                throw new IllegalArgumentException("Invalid typed branch command");
            if (values.size() > 1024
                    || values.stream().anyMatch(v -> v.length() > MAX_TEXT_LENGTH))
                throw new IllegalArgumentException("Invalid workspace arguments");
        }
    }

    public record FileInfo(String name, int size, long modified) {}

    public record Snapshot(
            long sequence,
            long revision,
            boolean conflict,
            Operation operation,
            boolean failed,
            LkjData.Project project,
            String projectPath,
            String directory,
            List<FileInfo> disk,
            List<FileInfo> files,
            Component status,
            int completed,
            int total,
            String current,
            boolean busy,
            long cardContainerBytes,
            List<LkjSurveyImport.ImportOption> importOptions) {}

    public static final class Failure extends IllegalArgumentException {
        private final Component text;

        public Failure(Component text) {
            super(text.getString());
            this.text = text;
        }

        public Component text() {
            return text;
        }
    }

    public static Component failureText(Exception failure) {
        return failure instanceof Failure f
                ? f.text()
                : Component.translatable(
                        "workspace.kuayue.operation_error",
                        Objects.toString(failure.getMessage(), failure.getClass().getSimpleName()));
    }

    public boolean busy() {
        return !queue.isEmpty();
    }

    public void execute(Request request) {
        if (request.sequence() <= sequence) return;
        sequence = request.sequence();
        operation = request.operation();
        failed = false;
        conflict = false;
        try {
            if (changesProject(request.operation()) && request.revision() != revision) {
                conflict = true;
                throw new IllegalArgumentException("文档已更新，请核对最新内容后重试");
            }
            act(request);
        } catch (Exception failure) {
            failed = true;
            status = failureText(failure);
        }
    }

    public Snapshot snapshot() {
        List<FileInfo> disk = List.of(), files = List.of();
        long bytes = 0;
        var message = status.copy();
        if (card) {
            try {
                if (diskDirty) {
                    cachedDisk = infoMeta(volume.listMeta(directory));
                    diskDirty = false;
                }
                disk = cachedDisk;
            } catch (Exception failure) {
                diskDirty = true;
                message.append("\n")
                        .append(
                                Component.translatable(
                                        "workspace.kuayue.disk_error", failureText(failure)));
            }
            try {
                if (cardDirty) {
                    cachedCardFiles = info(host.cardFiles());
                    cachedCardSize = host.cardSize();
                    cardDirty = false;
                }
                files = cachedCardFiles;
                bytes = cachedCardSize;
            } catch (Exception failure) {
                cardDirty = true;
                message.append("\n")
                        .append(
                                Component.translatable(
                                        "workspace.kuayue.card_error", failureText(failure)));
            }
        }
        return new Snapshot(
                sequence,
                revision,
                conflict,
                operation,
                failed,
                project,
                projectPath,
                directory,
                disk,
                files,
                message,
                completed,
                total,
                current,
                busy(),
                bytes,
                importOptions);
    }

    private static List<FileInfo> info(List<WorkFiles.Entry> files) {
        return files.stream().map(f -> new FileInfo(f.name(), f.size(), f.modified())).toList();
    }

    private static List<FileInfo> infoMeta(List<WorkFiles.Meta> files) {
        return files.stream()
                .map(
                        f ->
                                new FileInfo(
                                        f.name(),
                                        (int) Math.min(Integer.MAX_VALUE, f.size()),
                                        f.modified()))
                .toList();
    }

    private static Component issues(List<LkjData.Issue> issues) {
        if (issues.isEmpty()) return Component.translatable("workspace.kuayue.check_passed");
        var message = Component.empty();
        for (var issue : issues.stream().limit(50).toList()) {
            if (!message.getSiblings().isEmpty()) message.append("\n");
            message.append(
                    Component.translatable(
                            issue.severity() == LkjData.Severity.ERROR
                                    ? "workspace.kuayue.issue_error"
                                    : "workspace.kuayue.issue_hint",
                            issue.location().replaceAll("\\([0-9a-f-]{36}\\)", ""),
                            issue.message()));
        }
        return message;
    }

    final boolean card;
    final WorkVolume volume;
    final LkjProjectService projects;
    final LkjWorkspaceHost host;
    LkjData.Project project = LkjData.Project.empty("");
    String projectPath = "lkj/default/project.nbt", directory = "lkj/default/output";
    Component status = Component.empty();
    long sequence, revision;
    boolean conflict;
    Operation operation;
    boolean failed;
    int completed, total;
    String current = "";
    boolean writing;
    List<cn.kycraft.kuayue.interlocking.survey.SurveyDocument> surveySnapshot = List.of();
    List<LkjSurveyImport.ImportOption> importOptions = List.of();
    final Deque<String> queue = new ArrayDeque<>();
    final Deque<LkjData.Project> undo = new ArrayDeque<>();
    private List<FileInfo> cachedDisk = List.of();
    private List<FileInfo> cachedCardFiles = List.of();
    private long cachedCardSize;
    private boolean diskDirty = true;
    private boolean cardDirty = true;

    public LkjWorkspace(LkjWorkspaceHost host, boolean card) {
        this.host = Objects.requireNonNull(host);
        this.card = card;
        volume = host.volume();
        projects = new LkjProjectService(volume);
        project =
                new LkjData.Project(
                        project.id(),
                        project.name(),
                        directory,
                        project.stations(),
                        project.routes(),
                        project.journeys());
    }

    void act(Request q) throws IOException {
        if (!queue.isEmpty() && q.operation() != Operation.CANCEL)
            throw new Failure(Component.translatable("workspace.kuayue.error.transfer_busy"));
        var v = q.values();
        var previousProject = project;
        switch (q.operation()) {
            case NEW -> {
                project = LkjData.Project.empty(v.get(0));
                projectPath = v.get(1);
                project =
                        new LkjData.Project(
                                project.id(),
                                project.name(),
                                directory,
                                project.stations(),
                                project.routes(),
                                project.journeys());
                status = Component.translatable("workspace.kuayue.created");
            }
            case OPEN -> {
                project = projects.open(v.get(0));
                projectPath = v.get(0);
                directory = project.outputDirectory();
                diskDirty = true;
                status = Component.translatable("workspace.kuayue.opened");
            }
            case SAVE -> {
                var target = v.isEmpty() ? projectPath : v.get(0);
                projects.save(target, project);
                projectPath = target;
                diskDirty = true;
                status = Component.translatable("workspace.kuayue.saved");
            }
            case CHECK -> {
                var issues = LkjValidator.check(LkjCompileScope.prepare(project));
                failed =
                        issues.stream()
                                .anyMatch(issue -> issue.severity() == LkjData.Severity.ERROR);
                status = issues(issues);
            }
            case COMPILE -> {
                var result = projects.compile(projectPath, project);
                failed = !result.published();
                status =
                        Component.translatable(
                                        result.published()
                                                ? "workspace.kuayue.compiled"
                                                : "workspace.kuayue.compile_failed")
                                .append("\n")
                                .append(issues(result.issues()));
                directory = project.outputDirectory();
                diskDirty = true;
            }
            case IMPORT_OPTIONS -> {
                surveySnapshot = host.survey().stream().map(d -> d.copy()).toList();
                importOptions = LkjSurveyImport.options(surveySnapshot);
                status =
                        Component.translatable(
                                importOptions.isEmpty()
                                        ? "workspace.kuayue.no_import_options"
                                        : "workspace.kuayue.choose_import");
            }
            case IMPORT -> {
                if (v.size() != 3 || surveySnapshot.isEmpty())
                    throw new Failure(
                            Component.translatable(
                                    "workspace.kuayue.error.import_options_required"));
                host.survey(); // The original item slot must still be bound.
                project =
                        LkjSurveyImport.append(
                                project,
                                surveySnapshot,
                                UUID.fromString(v.get(0)),
                                UUID.fromString(v.get(1)),
                                v.get(2));
                status = Component.translatable("workspace.kuayue.imported");
            }
            case JOIN ->
                    throw new Failure(
                            Component.translatable("workspace.kuayue.error.join_unsupported"));
            case OUTPUT -> {
                directory = v.get(0);
                diskDirty = true;
                project =
                        new LkjData.Project(
                                project.id(),
                                project.name(),
                                directory,
                                project.stations(),
                                project.routes(),
                                project.journeys());
                status = Component.translatable("workspace.kuayue.output_set");
            }
            case EDIT -> {
                var change = Objects.requireNonNull(q.record(), "Missing typed record command");
                int index =
                        LkjRecordIdentity.resolve(
                                project, q.route(), change.kind(), change.identity());
                project =
                        LkjProjectEdits.edit(
                                project, q.route(), change.kind(), index, change.fields());
                status = Component.translatable("workspace.kuayue.edited");
            }
            case BRANCH -> {
                var change = Objects.requireNonNull(q.branch());
                var result =
                        switch (change.action()) {
                            case APPLY ->
                                    LkjBranchEdits.apply(
                                            project, q.route(), change.tracks(), change.draft());
                            case UPDATE ->
                                    LkjBranchEdits.update(
                                            project,
                                            q.route(),
                                            change.tracks().getFirst(),
                                            change.choice(),
                                            change.draft());
                            case DELETE ->
                                    LkjBranchEdits.delete(
                                            project,
                                            q.route(),
                                            change.tracks().getFirst(),
                                            change.choice());
                        };
                if (!result.accepted()) throw new IllegalArgumentException(result.problem());
                project = result.project();
                status = Component.translatable("workspace.kuayue.branch_edited");
            }
            case DELETE -> {
                var change = Objects.requireNonNull(q.record(), "Missing typed record command");
                if (change.identity().isEmpty())
                    throw new IllegalArgumentException("Missing record identity");
                project =
                        LkjProjectEdits.delete(
                                project,
                                q.route(),
                                change.kind(),
                                LkjRecordIdentity.resolve(
                                        project, q.route(), change.kind(), change.identity()));
                status = Component.translatable("workspace.kuayue.deleted");
            }
            case UNDO -> {
                if (undo.isEmpty())
                    throw new Failure(
                            Component.translatable("workspace.kuayue.error.nothing_to_undo"));
                project = undo.pop();
                status = Component.translatable("workspace.kuayue.undone");
            }
            case DISK -> {
                volume.listMeta(v.get(0));
                directory = v.get(0);
                diskDirty = true;
                cardDirty = true;
                status = Component.translatable("workspace.kuayue.disk_loaded");
            }
            case WRITE_CARD, READ_CARD -> {
                if (!card)
                    throw new Failure(
                            Component.translatable("workspace.kuayue.error.card_manager_required"));
                host.validateCard();
                for (var name : v) WorkFiles.validName(name);
                if (v.isEmpty())
                    throw new Failure(
                            Component.translatable("workspace.kuayue.error.files_required"));
                queue.addAll(v);
                writing = q.operation() == Operation.WRITE_CARD;
                completed = 0;
                total = queue.size();
                current = queue.peek();
                status =
                        Component.translatable(
                                writing ? "workspace.kuayue.writing" : "workspace.kuayue.reading");
            }
            case DELETE_CARD -> {
                for (var name : v) host.deleteCard(name);
                cardDirty = true;
                status = Component.translatable("workspace.kuayue.card_deleted");
            }
            case DELETE_DISK -> {
                for (var name : v) {
                    WorkFiles.validName(name);
                    volume.delete(directory + "/" + name);
                }
                diskDirty = true;
                status = Component.translatable("workspace.kuayue.disk_deleted");
            }
            case ERASE_CARD -> {
                host.eraseCard();
                cardDirty = true;
                status = Component.translatable("workspace.kuayue.card_erased");
            }
            case CANCEL -> {
                queue.clear();
                cardDirty = true;
                diskDirty = true;
                status = Component.translatable("workspace.kuayue.cancelled", completed, total);
            }
            default ->
                    throw new Failure(
                            Component.translatable("workspace.kuayue.error.unsupported_operation"));
        }
        if (project != previousProject) revision++;
        if (q.operation() == Operation.NEW || q.operation() == Operation.OPEN) undo.clear();
        else if (project != previousProject && q.operation() != Operation.UNDO) {
            undo.push(previousProject);
            while (undo.size() > 50) undo.removeLast();
        }
    }

    private static boolean changesProject(Operation operation) {
        return switch (operation) {
            case NEW, OPEN, SAVE, COMPILE, IMPORT, OUTPUT, EDIT, BRANCH, DELETE, UNDO -> true;
            default -> false;
        };
    }

    public void mediaChanged() {
        cardDirty = true;
        cachedCardFiles = List.of();
        cachedCardSize = 0;
    }

    public void step() {
        if (queue.isEmpty()) return;
        current = queue.peek();
        try {
            host.validateCard();
            if (writing) {
                var bytes = volume.read(directory + "/" + current);
                host.writeCard(new WorkFiles.Entry(current, bytes, System.currentTimeMillis()));
            } else {
                var file =
                        host.readCard(current)
                                .orElseThrow(
                                        () ->
                                                new Failure(
                                                        Component.translatable(
                                                                "workspace.kuayue.error.missing_card_file")));
                volume.write(directory + "/" + current, file.bytes());
            }
            completed++;
            queue.removeFirst();
            if (queue.isEmpty()) {
                if (writing) cardDirty = true;
                else diskDirty = true;
            }
            status =
                    queue.isEmpty()
                            ? Component.translatable("workspace.kuayue.complete", completed, total)
                            : Component.translatable(
                                    "workspace.kuayue.progress", current, completed, total);
        } catch (Exception failure) {
            queue.clear();
            cardDirty = true;
            diskDirty = true;
            failed = true;
            status =
                    Component.translatable(
                            "workspace.kuayue.transfer_failed",
                            completed,
                            total,
                            current,
                            failureText(failure));
        }
    }
}
