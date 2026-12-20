package cn.kycraft.kuayue.driving.card;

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
        if (port < 1 || port > 4) throw new IllegalArgumentException(
                    net.minecraft.network.chat.Component.translatable(
                                    "screen.kuayue.card.error.invalid_port")
                            .getString());
        this.port = port;
    }

    public void reader(int reader) {
        requireIdle();
        if (reader < 0 || reader > 3) throw new IllegalArgumentException(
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
            if (diskFiles.isEmpty()) throw new IllegalArgumentException(
                        net.minecraft.network.chat.Component.translatable(
                                        "screen.kuayue.card.error.select_disk_files")
                                .getString());
            send(
                    cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.WRITE_CARD,
                    diskFiles.stream().map(ScreenFile::name).toList());
            return;
        }
        if (diskFiles.isEmpty()) throw new IllegalArgumentException(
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
        if (remote) throw new IllegalStateException(
                    net.minecraft.network.chat.Component.translatable(
                                    "screen.kuayue.card.error.notice_write_unavailable")
                            .getString());
        requireIdle();
        if (notices.isEmpty()) throw new IllegalArgumentException(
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
                send(
                        cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.CANCEL,
                        List.of());
            return;
        }
        pendingFiles = null;
        pendingNotices = null;
        elapsed = 0;
        completed = false;
    }

    public void eraseFiles() {
        if (remote) {
            send(
                    cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.ERASE_CARD,
                    List.of());
            return;
        }
        requireIdle();
        cardFiles = List.of();
        completed = false;
    }

    public void copyCardFilesToDisk() {
        if (remote) {
            if (selectedCardFiles.isEmpty()) throw new IllegalArgumentException(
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
        int number = next.stream().mapToInt(IckglNotice::command).max().orElse(0) + 1;
        next.add(referenceNotices().getFirst().edit(0, "" + number));
        notices = List.copyOf(next);
    }

    public void deleteNotice(int row) {
        requireIdle();
        var next = new ArrayList<>(notices);
        next.remove(row);
        notices = List.copyOf(next);
    }

    public void saveNotices() {
        requireIdle();
        savedNotices = List.copyOf(notices);
    }

    public void saveCardNotices(List<IckglNotice> readback) {
        requireIdle();
        savedNotices = List.copyOf(readback);
    }

    public void loadNotices() {
        requireIdle();
        notices = savedNotices == null ? referenceNotices() : savedNotices;
    }

    private void requireIdle() {
        if (busy()) throw new IllegalStateException(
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
