package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.driving.data.LkjData.LineDirection;
import cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation;
import cn.kycraft.kuayue.driving.survey.NoticeSurvey;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Local, typed UI session. Disk drafts, staged writes and card contents have separate lifetimes.
 */
public final class IckglSession {
    public record ScreenFile(String name, int size, String date) {
        public ScreenFile {
            if (name == null || name.isBlank() || date == null || size < 0)
                throw new IllegalArgumentException(
                        net.minecraft.network.chat.Component.translatable(
                                        "screen.kuayue.card.error.invalid_file_info")
                                .getString());
        }
    }

    /** UI simulation capacity only; not the real vendor's card geometry. */
    public static final int SCREEN_CARD_CAPACITY = 2 * 1024 * 1024;

    public static final List<ScreenFile> REFERENCE_FILES =
            List.of(
                    new ScreenFile("2KDATA.BIN", 1437088, "2015-7-2 9:25:58"),
                    new ScreenFile("2KDATA.XLB", 34848, "2015-7-2 9:26:48"),
                    new ScreenFile("2KDATA.ZMB", 177673, "2015-7-2 9:26:38"));
    private List<ScreenFile> diskFiles = List.of(), cardFiles = List.of();
    private List<ScreenFile> pendingFiles;
    private List<IckglNotice> notices = referenceNotices(), cardNotices = List.of();
    private List<IckglNotice> pendingNotices, savedNotices;
    private int elapsed;
    private boolean completed;
    private int port = 2, reader = 3;

    private final boolean remote;
    private final cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient workspace;
    private List<ScreenFile> availableFiles = List.of();
    private final java.util.Set<String> selectedCardFiles = new java.util.LinkedHashSet<>();
    private boolean remoteBusy;
    private float remoteProgress;
    private long containerBytes;

    public long containerBytes() {
        return containerBytes;
    }

    private String remoteResult = "", currentFile = "";
    private boolean resultReady;
    final List<DutyDesk.Stop> stops = new ArrayList<>();
    final List<DutyCard.Duty> duties = new ArrayList<>();
    final List<String> noticeFiles = new ArrayList<>();

    record RouteOption(java.util.UUID id, String label) {}

    List<RouteOption> pathResult;
    List<String> sheetsResult;
    List<String> folderResult;
    NoticeSurvey.Chart chartResult;
    private String catalogDirectory = "";

    void listFolders() {
        send(Operation.DUTY_FOLDERS, List.of());
    }

    void selectDirectory(String path) {
        send(Operation.DUTY_CATALOG, List.of(path, "remember"));
    }

    void listSheets() {
        send(Operation.NOTICE_SHEETS, List.of());
    }

    void listPaths(String path) {
        send(Operation.NOTICE_PATHS, path.isEmpty() ? List.of() : List.of(path));
    }

    void listNoticeFiles() {
        if (remote) send(Operation.NOTICE_FILES, List.of());
    }

    void loadChart(RouteOption option) {
        workspace.action(Operation.NOTICE_CHART, option.id());
    }

    void applyRange(int index, NoticeSurvey.Chart chart, double first, double last) {
        requireIdle();
        var record = index < 0 ? newNotice() : notices.get(index);
        var changed = record.withRange(chart.route(), first, last);
        var next = new ArrayList<>(notices);
        if (index < 0) next.add(changed);
        else next.set(index, changed);
        notices = List.copyOf(next);
    }

    String noticeFile = "运行揭示.nbt";
    DutyCard.Duty duty, checked;
    private long updated = -1;
    int change;
    IckglNotice.Kind kind = IckglNotice.Kind.LIMIT;

    boolean hasCompiledFiles() {
        return availableFiles.stream()
                .map(ScreenFile::name)
                .toList()
                .containsAll(cn.kycraft.kuayue.driving.data.LkjDataCodec.FILES);
    }

    public void catalog(String directory) {
        if (remote) send(Operation.DUTY_CATALOG, List.of(directory));
    }

    void updateDuty(boolean delete) {
        send(delete ? Operation.DUTY_DELETE : Operation.DUTY_SAVE, List.of(duty.encode()));
    }

    void inspect() {
        if (remote) send(Operation.DUTY_READ, List.of());
    }

    private List<String> rows(String header, List<IckglNotice> records) {
        var result = new ArrayList<String>();
        result.add(header);
        records.forEach(n -> result.add(n.encode()));
        return result;
    }

    List<DutyCard.Duty> matches(String train) {
        return duties.stream().filter(d -> d.train().equalsIgnoreCase(train.strip())).toList();
    }

    private void catalogRow(String s) {
        var fields = s.split("\t", -1);
        switch (fields[0]) {
            case "D" -> duties.add(DutyCard.Duty.decode(s.substring(2)));
            case "S" ->
                    stops.add(
                            new DutyDesk.Stop(
                                    Integer.parseInt(fields[1]),
                                    LineDirection.valueOf(fields[2]),
                                    fields[3],
                                    Integer.parseInt(fields[4]),
                                    fields[5]));
            case "F" -> noticeFiles.add(fields[1]);
        }
    }

    private void response(cn.kycraft.kuayue.driving.data.LkjWorkspace.Snapshot view) {
        if (view.operation() == null) {
            checked = null;
            cardNotices = List.of();
            change++;
            return;
        }
        if (updated == view.sequence()) return;
        updated = view.sequence();
        if (view.failed()) {
            resultReady = true;
            return;
        }
        var data = view.dutyRows();
        if (!catalogDirectory.equals(view.directory())) {
            stops.clear();
            catalogDirectory = view.directory();
        }
        switch (view.operation()) {
            case DUTY_FOLDERS -> folderResult = data;
            case NOTICE_SHEETS -> sheetsResult = data;
            case NOTICE_FILES -> {
                noticeFiles.clear();
                noticeFiles.addAll(data);
            }
            case NOTICE_PATHS ->
                    pathResult =
                            data.stream()
                                    .map(
                                            row -> {
                                                var fields = row.split("\t", 2);
                                                return new RouteOption(
                                                        java.util.UUID.fromString(fields[0]),
                                                        fields[1]);
                                            })
                                    .toList();
            case NOTICE_CHART -> chartResult = view.chart();
            case DUTY_CATALOG, DUTY_SAVE, DUTY_DELETE -> {
                stops.clear();
                duties.clear();
                noticeFiles.clear();
                data.forEach(this::catalogRow);
                resultReady = view.operation() != Operation.DUTY_CATALOG;
            }
            case DUTY_WRITE, ERASE_CARD -> {
                checked = null;
                cardNotices = List.of();
                change++;
                resultReady = true;
            }
            case DUTY_READ -> {
                checked = DutyCard.Duty.decode(data.getFirst());
                cardNotices = data.stream().skip(1).map(IckglNotice::decode).toList();
                change++;
            }
            case NOTICE_OPEN -> {
                notices = data.stream().map(IckglNotice::decode).toList();
                change++;
            }
            case NOTICE_SAVE -> {
                if (!noticeFiles.contains(noticeFile)) noticeFiles.add(noticeFile);
                resultReady = true;
            }
            default -> {}
        }
    }

    public IckglSession() {
        this(null);
    }

    public IckglSession(cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient workspace) {
        this.workspace = workspace;
        this.remote = workspace != null;
        if (remote) notices = List.of();
    }

    public boolean remote() {
        return remote;
    }

    public List<ScreenFile> availableFiles() {
        return remote ? availableFiles : REFERENCE_FILES;
    }

    public String directory() {
        return workspace == null || workspace.view == null
                ? "lkj/default/output"
                : workspace.view.directory();
    }

    public String result() {
        return remoteResult;
    }

    public String currentFile() {
        return currentFile;
    }

    public boolean takeResult() {
        boolean value = resultReady;
        resultReady = false;
        return value;
    }

    public void update(cn.kycraft.kuayue.driving.data.LkjWorkspace.Snapshot view) {
        if (!remote) return;
        availableFiles =
                view.disk().stream()
                        .map(
                                f ->
                                        new ScreenFile(
                                                f.name(),
                                                f.size(),
                                                new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm")
                                                        .format(new java.util.Date(f.modified()))))
                        .toList();
        cardFiles =
                view.files().stream()
                        .map(
                                f ->
                                        new ScreenFile(
                                                f.name(),
                                                f.size(),
                                                new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm")
                                                        .format(new java.util.Date(f.modified()))))
                        .toList();
        diskFiles =
                availableFiles.stream()
                        .filter(
                                f ->
                                        diskFiles.stream()
                                                .anyMatch(old -> old.name().equals(f.name())))
                        .toList();
        selectedCardFiles.retainAll(cardFiles.stream().map(ScreenFile::name).toList());
        resultReady |= remoteBusy && !view.busy();
        remoteBusy = view.busy();
        remoteProgress = view.total() == 0 ? 0 : (float) view.completed() / view.total();
        containerBytes = view.cardContainerBytes();
        remoteResult = view.status().getString();
        currentFile = view.current();
        response(view);
    }

    private void send(
            cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation op,
            java.util.List<String> names) {
        workspace.action(op, null, names);
    }

    public void directory(String path) {
        send(cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.DISK, List.of(path));
    }

    public boolean selectedCard(String name) {
        return selectedCardFiles.contains(name);
    }

    public void toggleCard(String name) {
        if (!selectedCardFiles.remove(name)) selectedCardFiles.add(name);
    }

    public void selectAllCard() {
        cardFiles.forEach(f -> selectedCardFiles.add(f.name()));
    }

    public void clearCardSelection() {
        selectedCardFiles.clear();
    }

    public void deleteDiskFiles(List<ScreenFile> files) {
        send(
                cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.DELETE_DISK,
                files.stream().map(ScreenFile::name).toList());
    }

    public void deleteSelectedCard() {
        send(
                cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.DELETE_CARD,
                List.copyOf(selectedCardFiles));
    }

    public List<ScreenFile> diskFiles() {
        return diskFiles;
    }

    public List<ScreenFile> cardFiles() {
        return cardFiles;
    }

    public List<IckglNotice> notices() {
        return notices;
    }

    // A tab is a filtered view. Saving and issuing always use the whole file.
    List<IckglNotice> editorRows() {
        return notices.stream().filter(n -> n.kind() == kind).toList();
    }

    int sourceRow(int visible) {
        for (int i = 0; i < notices.size(); i++)
            if (notices.get(i).kind() == kind && visible-- == 0) return i;
        throw new IllegalArgumentException("请选择揭示");
    }

    public List<IckglNotice> cardNotices() {
        return cardNotices;
    }

    public int port() {
        return port;
    }

    public int reader() {
        return reader;
    }

    public boolean busy() {
        return remote ? remoteBusy : pendingFiles != null || pendingNotices != null;
    }

    public float progress() {
        return remote ? remoteProgress : busy() ? elapsed / 40f : completed ? 1 : 0;
    }

    public void port(int port) {
        requireIdle();
        if (port < 1 || port > 4)
            throw new IllegalArgumentException(
                    net.minecraft.network.chat.Component.translatable(
                                    "screen.kuayue.card.error.invalid_port")
                            .getString());
        this.port = port;
    }

    public void reader(int reader) {
        requireIdle();
        if (reader < 0 || reader > 3)
            throw new IllegalArgumentException(
                    net.minecraft.network.chat.Component.translatable(
                                    "screen.kuayue.card.error.invalid_reader")
                            .getString());
        this.reader = reader;
    }

    public void selectFiles(List<ScreenFile> files) {
        requireIdle();
        diskFiles = List.copyOf(files);
    }

    public void beginFileWrite() {
        requireIdle();
        if (remote) {
            if (diskFiles.isEmpty())
                throw new IllegalArgumentException(
                        net.minecraft.network.chat.Component.translatable(
                                        "screen.kuayue.card.error.select_disk_files")
                                .getString());
            send(
                    cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.WRITE_CARD,
                    diskFiles.stream().map(ScreenFile::name).toList());
            return;
        }
        if (diskFiles.isEmpty())
            throw new IllegalArgumentException(
                    net.minecraft.network.chat.Component.translatable(
                                    "screen.kuayue.card.error.open_files")
                            .getString());
        if (diskFiles.stream().mapToLong(ScreenFile::size).sum() > SCREEN_CARD_CAPACITY)
            throw new IllegalArgumentException(
                    net.minecraft.network.chat.Component.translatable(
                                    "screen.kuayue.card.error.insufficient_space")
                            .getString());
        pendingFiles = List.copyOf(diskFiles);
        elapsed = 0;
        completed = false;
    }

    public void beginNoticeWrite() {
        requireIdle();
        if (remote) {
            if (duty == null) throw new IllegalArgumentException("请填写出勤信息");
            send(Operation.DUTY_WRITE, rows(duty.encode(), notices));
            return;
        }
        if (notices.isEmpty())
            throw new IllegalArgumentException(
                    net.minecraft.network.chat.Component.translatable(
                                    "screen.kuayue.card.error.no_notices")
                            .getString());
        pendingNotices = List.copyOf(notices);
        elapsed = 0;
        completed = false;
    }

    /** Completion is atomic; a cancelled or interrupted write never replaces card contents. */
    public boolean tickWrite() {
        if (remote) return false;
        if (!busy() || ++elapsed < 40) return false;
        if (pendingFiles != null) cardFiles = pendingFiles;
        if (pendingNotices != null) cardNotices = pendingNotices;
        pendingFiles = null;
        pendingNotices = null;
        completed = true;
        return true;
    }

    public void cancelWrite() {
        if (remote) {
            if (remoteBusy)
                send(cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.CANCEL, List.of());
            return;
        }
        pendingFiles = null;
        pendingNotices = null;
        elapsed = 0;
        completed = false;
    }

    public void eraseFiles() {
        if (remote) {
            send(cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.ERASE_CARD, List.of());
            return;
        }
        requireIdle();
        cardFiles = List.of();
        completed = false;
    }

    public void copyCardFilesToDisk() {
        if (remote) {
            if (selectedCardFiles.isEmpty())
                throw new IllegalArgumentException(
                        net.minecraft.network.chat.Component.translatable(
                                        "screen.kuayue.card.error.select_card_files")
                                .getString());
            send(
                    cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.READ_CARD,
                    List.copyOf(selectedCardFiles));
            return;
        }
        requireIdle();
        diskFiles = List.copyOf(cardFiles);
    }

    public void edit(int row, int column, String value) {
        requireIdle();
        var changed = notices.get(row).edit(column, value);
        var next = new ArrayList<>(notices);
        next.set(row, changed);
        notices = List.copyOf(next);
    }

    public void addNotice() {
        requireIdle();
        var next = new ArrayList<>(notices);
        next.add(newNotice());
        notices = List.copyOf(next);
    }

    private IckglNotice newNotice() {
        if (notices.size() >= DutyCard.MAX_NOTICES)
            throw new IllegalArgumentException("揭示超过 512 条");
        int number = notices.stream().mapToInt(IckglNotice::command).max().orElse(0) + 1;
        if (!remote) return referenceNotices().getFirst().edit(0, "" + number);
        var time =
                RailwayClock.now()
                        .withSecond(0)
                        .withNano(0);
        var pt = new IckglNotice.Point(BigDecimal.ZERO, false, "");
        return new IckglNotice(
                number,
                0,
                IckglNotice.Direction.BOTH,
                pt,
                pt,
                BigDecimal.ZERO,
                time,
                time.plusDays(1),
                0,
                0,
                false,
                kind,
                "");
    }

    public void deleteNotice(int row) {
        requireIdle();
        var next = new ArrayList<>(notices);
        next.remove(row);
        notices = List.copyOf(next);
    }

    public void saveNotices() {
        requireIdle();
        if (remote) {
            send(Operation.NOTICE_SAVE, rows(noticeFile, notices));
            return;
        }
        savedNotices = List.copyOf(notices);
    }

    public void saveCardNotices(List<IckglNotice> readback) {
        requireIdle();
        if (remote) {
            if (checked == null) throw new IllegalArgumentException("请重新读卡检查");
            send(Operation.NOTICE_SAVE, rows(noticeFile, readback));
            return;
        }
        savedNotices = List.copyOf(readback);
    }

    public void loadNotices() {
        requireIdle();
        if (remote) {
            send(Operation.NOTICE_OPEN, List.of(noticeFile));
            return;
        }
        notices = savedNotices == null ? referenceNotices() : savedNotices;
    }

    private void requireIdle() {
        if (busy())
            throw new IllegalStateException(
                    net.minecraft.network.chat.Component.translatable(
                                    "screen.kuayue.card.error.write_busy")
                            .getString());
    }

    private static List<IckglNotice> referenceNotices() {
        String[] from = {"58.146", "19.124", "68.252", "85.189", "46.124"};
        String[] to = {"260.496", "320.344", "267.652", "284.099", "346.344"};
        var list = new ArrayList<IckglNotice>();
        for (int i = 0; i < from.length; i++)
            list.add(
                    new IckglNotice(
                            i + 1,
                            151,
                            i == 2 || i == 3
                                    ? IckglNotice.Direction.UP
                                    : IckglNotice.Direction.DOWN,
                            new IckglNotice.Point(
                                    new BigDecimal(from[i]), i == 2, i == 2 ? "A" : ""),
                            new IckglNotice.Point(new BigDecimal(to[i]), false, ""),
                            BigDecimal.ZERO,
                            LocalDateTime.of(2015, 3, 24, 8, 0),
                            LocalDateTime.of(2015, 12, 31, 8, 0),
                            30,
                            30,
                            false));
        return List.copyOf(list);
    }
}
