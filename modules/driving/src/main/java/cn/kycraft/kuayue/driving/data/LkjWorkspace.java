package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;
import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan;
import cn.kycraft.kuayue.driving.survey.LkjLineMap;
import cn.kycraft.kuayue.driving.survey.NoticeSurvey;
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
        SURVEY_LIBRARY,
        SURVEY_PREVIEW,
        SURVEY_APPLY,
        LINE_MAP,
        LINK_PATH,
        FIND_JOURNEYS,
        ADD_JOURNEYS,
        ADD_TURNS,
        IMPORT_OPTIONS,
        IMPORT,
        RESOLVE_SIGNALS,
        JOIN,
        OUTPUT,
        EDIT,
        RENUMBER,
        BRANCH,
        DELETE,
        UNDO,
        DISK,
        WRITE_CARD,
        READ_CARD,
        DELETE_CARD,
        DELETE_DISK,
        ERASE_CARD,
        DUTY_FOLDERS,
        NOTICE_SHEETS,
        NOTICE_PATHS,
        NOTICE_FILES,
        NOTICE_CHART,
        DUTY_CATALOG,
        DUTY_SAVE,
        DUTY_DELETE,
        DUTY_WRITE,
        DUTY_READ,
        NOTICE_OPEN,
        NOTICE_SAVE,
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

    /** A request carries an opaque retry key. Only this machine assigns the shared operation number. */
    public record Request(
            long requestId,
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
            List<LkjSurveyImport.ImportOption> importOptions,
            List<LkjSurveyUpdate.Row> surveyRows,
            LkjJourneyPlan plan,
            List<String> dutyRows,
            NoticeSurvey.Chart chart) {
        public Snapshot(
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
                List<LkjSurveyImport.ImportOption> importOptions) {
            this(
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
                    status,
                    completed,
                    total,
                    current,
                    busy,
                    cardContainerBytes,
                    importOptions,
                    List.of(),
                    LkjJourneyPlan.EMPTY,
                    List.of(),
                    null);
        }
    }

    private NoticeSurvey.Chart chart;
    private NoticeSurvey noticeSurvey;
    private List<String> dutyRows = List.of();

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

    private final cn.kycraft.lattice.core.ui.SharedAttachment.RecentRequests recent =
            new cn.kycraft.lattice.core.ui.SharedAttachment.RecentRequests();
    private long lastRequest = -1;
    private boolean dismissed;

    /** The same result and dialog state are sent to every viewer, including late joiners. */
    public long lastRequest() { return lastRequest; }

    /** Whether the current operation's result has already been closed on the computer. */
    public boolean dismissed() { return dismissed; }

    /** Dismissing an old dialog must not close a newer one. */
    public boolean dismiss(long operationNumber) {
        if (card || operationNumber != sequence || dismissed) return false;
        dismissed = true;
        signalReview = null;
        surveyReview = null;
        importOptions = List.of();
        plan = LkjJourneyPlan.EMPTY;
        return true;
    }

    /** Order operations by arrival at this device. Duplicate deliveries do not reapply edits. */
    public void execute(Request request) {
        if (!recent.add(request.requestId())) return;
        lastRequest = request.requestId();
        sequence++;
        dismissed = false;
        operation = request.operation();
        if (operation != Operation.RESOLVE_SIGNALS) signalReview = null;
        if (operation != Operation.SURVEY_APPLY) surveyReview = null;
        if (operation != Operation.IMPORT) importOptions = List.of();
        if (operation != Operation.ADD_JOURNEYS && operation != Operation.ADD_TURNS) plan = LkjJourneyPlan.EMPTY;
        chart = null;
        dutyRows = List.of();
        failed = false;
        conflict = false;
        try {
            boolean editor = switch (request.operation()) {
                case NEW, OPEN, SAVE, CHECK, COMPILE, SURVEY_LIBRARY, SURVEY_PREVIEW, SURVEY_APPLY,
                        LINE_MAP, LINK_PATH, FIND_JOURNEYS, ADD_JOURNEYS, ADD_TURNS, IMPORT_OPTIONS, IMPORT, RESOLVE_SIGNALS, JOIN, OUTPUT, EDIT,
                        RENUMBER, BRANCH, DELETE, UNDO -> true;
                case DISK, WRITE_CARD, READ_CARD, DELETE_CARD, DELETE_DISK, ERASE_CARD,
                        DUTY_FOLDERS, NOTICE_SHEETS, NOTICE_PATHS, NOTICE_FILES, NOTICE_CHART,
                        DUTY_CATALOG, DUTY_SAVE, DUTY_DELETE, DUTY_WRITE, DUTY_READ, NOTICE_OPEN,
                        NOTICE_SAVE, CANCEL -> false;
            };
            if (editor == card) throw new IllegalArgumentException(editor
                    ? "请打开 DMKF2000 编制软件" : "请打开 IC 卡管理软件");
            if (changesProject(request.operation()) && request.revision() != revision) {
                conflict = true;
                throw new IllegalArgumentException("文档已更新，请核对最新内容后重试");
            }
            act(request);
        } catch (Exception failure) {
            failed = true;
            signalReview = null;
            surveyReview = null;
            importOptions = List.of();
            plan = LkjJourneyPlan.EMPTY;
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
                importOptions,
                surveyReview == null ? List.of() : surveyReview.rows(),
                plan,
                dutyRows,
                chart);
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
    private LkjSurveyUpdate surveyReview;
    private LkjSurveyRefresh signalReview;
    private LkjJourneyPlan plan = LkjJourneyPlan.EMPTY;
    List<LkjSurveyImport.ImportOption> importOptions = List.of();
    private final Deque<WorkFiles.Entry> queue = new ArrayDeque<>();
    private List<String> verifyFiles = List.of();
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
        if (card) {
            try {
                directory = new DutyDesk(volume).preferredDirectory(directory);
            } catch (IOException | IllegalArgumentException error) {
                status = failureText(error);
            }
        }
        project = project.withOutputDirectory(directory);
    }

    void act(Request q) throws IOException {
        if (!queue.isEmpty() && q.operation() != Operation.CANCEL)
            throw new Failure(Component.translatable("workspace.kuayue.error.transfer_busy"));
        var v = q.values();
        var previousProject = project;
        switch (q.operation()) {
            case NEW -> {
                LkjProjectService.checkPaths(v.get(1), directory);
                project = LkjData.Project.empty(v.get(0)).withOutputDirectory(directory);
                projectPath = v.get(1);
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
            case SURVEY_LIBRARY, SURVEY_PREVIEW -> {
                boolean scan = q.operation() == Operation.SURVEY_PREVIEW;
                surveyReview = new LkjSurveyUpdate(project.survey(), scan ? host.survey() : List.of());
                status = scan
                        ? Component.translatable("workspace.kuayue.survey_review", host.selectedScan())
                        : Component.translatable("workspace.kuayue.survey_library", surveyReview.rows().size());
            }
            case SURVEY_APPLY -> {
                var review = surveyReview;
                surveyReview = null;
                if (review == null || v.isEmpty() || !Long.toString(sequence - 1).equals(v.getFirst())) {
                    conflict = true;
                    throw new Failure(Component.translatable("workspace.kuayue.survey_expired"));
                }
                var decisions = v.stream().skip(1).flatMapToInt(String::chars)
                        .mapToObj(LkjSurveyUpdate.Decision::read).toList();
                var next = project.withLibrary(review.apply(decisions));
                surveyReview = new LkjSurveyUpdate(next.survey(), List.of());
                status = Component.translatable("workspace.kuayue.survey_applied", surveyReview.rows().size());
                if (previousProject != next) {
                    try {
                        plan = LkjJourneyPlan.review(LkjJourneyPlan.complete(next), List.of(), null);
                    } catch (IllegalArgumentException invalid) {
                        // Incomplete drawings can still be filed. Report why no pairs were offered.
                        status = status.copy().append("\n").append(failureText(invalid));
                    }
                }
                project = next;
            }
            case LINK_PATH -> {
                if (v.size() != 4) throw new IllegalArgumentException("请选择来源和目标信号机");
                project = LkjBranchEdits.link(project, q.route(), UUID.fromString(v.get(0)), UUID.fromString(v.get(1)),
                        UUID.fromString(v.get(2)), Integer.parseInt(v.get(3)));
                status = Component.translatable("workspace.kuayue.edited");
            }
            case LINE_MAP -> {
                plan = LkjLineMap.view(project, q.route());
                status = Component.translatable(plan.lines().isEmpty()
                        ? "screen.kuayue.compiler.no_line_map" : "screen.kuayue.compiler.line_map");
            }
            case FIND_JOURNEYS -> {
                plan = LkjJourneyPlan.review(LkjJourneyPlan.complete(project), List.of(), null);
                status = Component.translatable("workspace.kuayue.journeys_found", plan.proposals().size());
            }
            case ADD_JOURNEYS -> {
                var rows = selected(v, plan.proposals().size());
                var next = LkjJourneyPlan.append(project, rows.keySet().stream().map(plan.proposals()::get).toList());
                finishImport(next, null);
                status = Component.translatable("workspace.kuayue.imported");
            }
            case ADD_TURNS -> {
                var next = project;
                for (var row : selected(v, plan.turns().size()).entrySet()) {
                    var turn = plan.turns().get(row.getKey());
                    next = LkjBranchEdits.connect(next, turn.owner(), turn.exit(), turn.target(), row.getValue());
                }
                project = next;
                plan = LkjJourneyPlan.EMPTY;
                status = Component.translatable("workspace.kuayue.edited");
            }
            case IMPORT_OPTIONS -> {
                var network = LkjJourneyPlan.network(project, q.route());
                plan = network.plan();
                importOptions = network.options();
                status =
                        Component.translatable(
                                importOptions.isEmpty()
                                        ? "workspace.kuayue.no_import_options"
                                        : "workspace.kuayue.choose_import");
            }
            case IMPORT -> {
                if (v.size() != 3 || importOptions.isEmpty())
                    throw new Failure(
                            Component.translatable(
                                    "workspace.kuayue.error.import_options_required"));
                importOptions = List.of();
                var up = UUID.fromString(v.get(0));
                var down = UUID.fromString(v.get(1));
                if (q.route() == null) {
                    finishImport(LkjSurveyImport.append(project, up, down, v.get(2)), null);
                    status = Component.translatable("workspace.kuayue.imported");
                } else {
                    var review = LkjSurveyImport.review(project, up, down, q.route());
                    if (review.conflicts().isEmpty()) {
                        finishImport(review.apply(List.of()), review.normal());
                        status = Component.translatable("workspace.kuayue.journey_updated");
                    } else {
                        signalReview = review;
                        plan = LkjJourneyPlan.reviewSignals(review.conflicts());
                        status = Component.translatable("screen.kuayue.compiler.signal_review");
                    }
                }
            }
            case RESOLVE_SIGNALS -> {
                var review = signalReview;
                signalReview = null;
                if (review == null || v.size() < 2 || !Long.toString(sequence - 1).equals(v.getFirst())) {
                    conflict = true;
                    throw new Failure(Component.translatable("workspace.kuayue.survey_expired"));
                }
                var answers = new ArrayList<Boolean>();
                for (var chunk : v.subList(1, v.size())) {
                    for (int i = 0; i < chunk.length(); i++)
                        answers.add(switch (chunk.charAt(i)) {
                            case 'Y' -> true;
                            case 'N' -> false;
                            default -> throw new IllegalArgumentException("请核对信号机处理选择");
                        });
                }
                finishImport(review.apply(answers), review.normal());
                status = Component.translatable("workspace.kuayue.journey_updated");
            }
            case JOIN ->
                    throw new Failure(
                            Component.translatable("workspace.kuayue.error.join_unsupported"));
            case OUTPUT -> {
                LkjProjectService.checkPaths(projectPath, v.getFirst());
                directory = v.get(0);
                diskDirty = true;
                project = project.withOutputDirectory(directory);
                status = Component.translatable("workspace.kuayue.output_set");
            }
            case RENUMBER -> {
                if (q.route() == null || v.size() != 2)
                    throw new IllegalArgumentException("请选择交路并核对编号");
                project = LkjProjectEdits.renumber(project, q.route(), v.getFirst(), v.getLast());
                status = Component.translatable("workspace.kuayue.edited");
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
                writing = q.operation() == Operation.WRITE_CARD;
                var selected = new LinkedHashSet<>(v);
                var snapshot = new WorkFiles();
                var onCard = new WorkFiles();
                for (var file : host.cardFiles()) onCard.put(file);
                long size = 0;
                for (var name : selected) {
                    var file = writing
                            ? new WorkFiles.Entry(name, volume.read(directory + "/" + name), RailwayClock.millis())
                            : onCard.read(name).orElseThrow(() -> new IOException("卡内文件已改变：" + name));
                    size += file.size();
                    if (size > LkjCardFile.MAX_CARD_BYTES) throw new IOException("所选文件超过卡容量");
                    snapshot.put(file);
                    if (writing) onCard.put(file);
                }
                if (writing && onCard.size() > LkjCardFile.MAX_CARD_BYTES) throw new IOException("IC 卡容量不足");
                verifyFiles = selected.containsAll(LkjDataCodec.OUTPUT_FILES) ? LkjDataCodec.OUTPUT_FILES
                        : selected.containsAll(LkjDataCodec.FILES) ? LkjDataCodec.FILES : List.of();
                if (!verifyFiles.isEmpty()) verifySet(snapshot);
                queue.addAll(snapshot.list());
                completed = 0;
                total = queue.size();
                current = queue.getFirst().name();
                status =
                        Component.translatable(
                                writing ? "workspace.kuayue.writing" : "workspace.kuayue.reading");
            }
            case DELETE_CARD -> {
                var selection = new LinkedHashSet<>(v);
                selection.forEach(WorkFiles::validName);
                if (!selection.isEmpty()) host.deleteCardFiles(selection);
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
            case DUTY_FOLDERS,
                    NOTICE_SHEETS,
                    NOTICE_PATHS,
                    NOTICE_FILES,
                    NOTICE_CHART,
                    DUTY_CATALOG,
                    DUTY_SAVE,
                    DUTY_DELETE,
                    DUTY_WRITE,
                    DUTY_READ,
                    NOTICE_OPEN,
                    NOTICE_SAVE -> {
                if (!card) throw new IllegalArgumentException("请打开 IC 卡管理软件");
                var desk = new DutyDesk(volume);
                switch (q.operation()) {
                    case DUTY_FOLDERS -> dutyRows = desk.dataFolders();
                    case NOTICE_FILES -> dutyRows = desk.noticeFiles();
                    case NOTICE_SHEETS -> {
                        var rows = new ArrayList<String>();
                        rows.add(host.selectedScan());
                        rows.addAll(host.scans());
                        dutyRows = List.copyOf(rows);
                    }
                    case NOTICE_PATHS -> {
                        noticeSurvey = null;
                        if (!v.isEmpty()) host.selectScan(v.getFirst());
                        noticeSurvey = new NoticeSurvey(host.survey());
                        dutyRows = noticeSurvey.options();
                    }
                    case NOTICE_CHART -> {
                        if (noticeSurvey == null) throw new IllegalArgumentException("请先选择测绘图");
                        chart = noticeSurvey.chart(q.route());
                        noticeSurvey = null;
                    }
                    case DUTY_CATALOG, DUTY_SAVE, DUTY_DELETE -> {
                        String dir =
                                q.operation() == Operation.DUTY_CATALOG && !v.isEmpty()
                                        ? v.getFirst()
                                        : directory;
                        var duty =
                                q.operation() == Operation.DUTY_CATALOG
                                        ? null
                                        : DutyCard.Duty.decode(v.getFirst());
                        dutyRows =
                                desk.catalog(
                                        dir,
                                        duty,
                                        q.operation() == Operation.DUTY_DELETE,
                                        q.operation() == Operation.DUTY_CATALOG
                                                && v.size() > 1
                                                && v.get(1).equals("remember"));
                        directory = dir;
                        diskDirty = true;
                        status =
                                Component.literal(
                                        duty == null
                                                ? "已读取交路"
                                                : q.operation() == Operation.DUTY_SAVE
                                                        ? "已保存出勤信息"
                                                        : "已删除出勤信息");
                    }
                    case NOTICE_OPEN -> {
                        dutyRows = desk.open(v.getFirst());
                        status = Component.literal("揭示文件已读入");
                    }
                    case DUTY_READ -> {
                        var issue = host.readDuty();
                        if (issue == null) throw new IllegalArgumentException("卡内没有出勤信息");
                        var rows = new ArrayList<String>();
                        rows.add(issue.duty().encode());
                        issue.notices().forEach(n -> rows.add(n.notice().encode()));
                        dutyRows = List.copyOf(rows);
                        status = Component.literal("读卡检查完成");
                    }
                    case DUTY_WRITE, NOTICE_SAVE -> {
                        if (v.size() > DutyCard.MAX_NOTICES + 1)
                            throw new IllegalArgumentException("揭示超过 512 条");
                        var notices = v.stream().skip(1).map(IckglNotice::decode).toList();
                        if (q.operation() == Operation.NOTICE_SAVE) {
                            desk.save(v.getFirst(), notices);
                            status = Component.literal("揭示文件已保存");
                        } else {
                            host.validateCard();
                            var issue =
                                    desk.issue(
                                            directory, DutyCard.Duty.decode(v.getFirst()), notices);
                            host.writeDuty(issue);
                            cardDirty = true;
                            status =
                                    Component.literal(
                                            "写卡成功，写入 "
                                                    + issue.notices().size()
                                                    + " 条揭示，按线路和行别排除 "
                                                    + (notices.size() - issue.notices().size())
                                                    + " 条");
                        }
                    }
                    default -> throw new AssertionError();
                }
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

    private void finishImport(LkjData.Project next, UUID updated) {
        var changed = new LinkedHashSet<UUID>();
        if (updated != null) changed.add(updated);
        else for (var j : next.journeys())
            if (!j.reverse() && project.journey(j.id()).isEmpty()) changed.add(j.id());
        var review = LkjBranchDiscovery.review(next, changed, updated == null);
        plan = LkjJourneyPlan.review(List.of(), review.turns(), changed.getLast());
        project = review.project();
    }

    private Map<Integer, Integer> selected(List<String> values, int size) {
        if (size == 0 || values.size() < 2 || !Long.toString(sequence - 1).equals(values.getFirst())) {
            conflict = true;
            throw new Failure(Component.translatable("workspace.kuayue.survey_expired"));
        }
        var rows = new LinkedHashMap<Integer, Integer>();
        for (var chunk : values.subList(1, values.size())) {
            for (var item : chunk.split(",", -1)) {
                int split = item.indexOf('=');
                if (split < 1) throw new IllegalArgumentException("请核对所选行和支线号");
                int index = Integer.parseInt(item.substring(0, split));
                int number = Integer.parseInt(item.substring(split + 1));
                if (index < 0 || index >= size || number < 1 || rows.put(index, number) != null)
                    throw new IllegalArgumentException("请核对所选行和支线号");
            }
        }
        return rows;
    }

    private static boolean changesProject(Operation operation) {
        return switch (operation) {
            case NEW, OPEN, SAVE, COMPILE, LINK_PATH, SURVEY_APPLY, ADD_JOURNEYS, ADD_TURNS, IMPORT, RESOLVE_SIGNALS, OUTPUT, EDIT, RENUMBER, BRANCH, DELETE, UNDO -> true;
            default -> false;
        };
    }

    public void mediaChanged() {
        chart = null;
        dutyRows = List.of();
        operation = null;
        cardDirty = true;
        cachedCardFiles = List.of();
        cachedCardSize = 0;
    }

    private void verifySet(WorkFiles files) throws IOException {
        var loaded = LkjDataCodec.load(files);
        if (!loaded.valid()) throw new IOException("线路文件不能装载：" + loaded.issues().getFirst().message());
        if (verifyFiles.contains(LkjDataCodec.GPS_FILE)) {
            try {
                if (LkjDataCodec.loadGps(files, loaded.data()).isEmpty()) throw new IOException("定位文件丢失");
            } catch (IOException | RuntimeException invalid) {
                throw new IOException(LkjDataCodec.GPS_FILE + " 校验失败：" + invalid.getMessage(), invalid);
            }
        }
    }

    public void step() {
        if (queue.isEmpty()) return;
        var file = queue.getFirst();
        current = file.name();
        try {
            host.validateCard();
            if (writing) host.writeCard(file);
            else volume.write(directory + "/" + current, file.bytes());
            completed++;
            queue.removeFirst();
            if (queue.isEmpty()) {
                if (!verifyFiles.isEmpty()) {
                    var stored = new WorkFiles();
                    if (writing) for (var e : host.cardFiles()) stored.put(e);
                    else for (String name : verifyFiles)
                        stored.put(name, volume.read(directory + "/" + name));
                    verifySet(stored);
                }
                if (writing) cardDirty = true;
                else diskDirty = true;
            }
            status =
                    queue.isEmpty()
                            ? Component.translatable("workspace.kuayue.complete", completed, total)
                                    .append(verifyFiles.isEmpty() ? "" : "，线路文件校验通过")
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
