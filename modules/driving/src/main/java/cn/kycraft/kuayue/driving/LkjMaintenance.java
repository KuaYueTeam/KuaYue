package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.storage.WorkFiles;
import cn.kycraft.kuayue.storage.Workstation;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/** One transfer workflow per physical display, using the screen's physical card slot. */
public final class LkjMaintenance {
    public record Row(String name, int size, long modified, boolean selected, boolean completed) {}

    public record View(
            boolean active,
            boolean download,
            List<Row> rows,
            int cursor,
            int completed,
            int total,
            boolean running,
            boolean confirmation,
            boolean reloadPending,
            String message,
            String card,
            int focus,
            boolean choosingFiles,
            boolean confirmAccept,
            boolean transferVisible,
            String currentFile,
            boolean currentFileComplete) {
        public View {
            rows = List.copyOf(rows);
        }

        public static View empty() {
            return new View(
                    false, false, List.of(), 0, 0, 0, false, false, false, "", "", 0, false, false,
                    false, "", false);
        }

        public void write(RegistryFriendlyByteBuf b) {
            b.writeBoolean(active);
            b.writeBoolean(download);
            b.writeVarInt(rows.size());
            for (var r : rows) {
                b.writeUtf(LkjRouteView.clip(r.name, 128), 128);
                b.writeVarInt(r.size);
                b.writeLong(r.modified);
                b.writeBoolean(r.selected);
                b.writeBoolean(r.completed);
            }
            b.writeVarInt(cursor);
            b.writeVarInt(completed);
            b.writeVarInt(total);
            b.writeBoolean(running);
            b.writeBoolean(confirmation);
            b.writeBoolean(reloadPending);
            b.writeUtf(LkjRouteView.clip(message, 256), 256);
            b.writeUtf(card, 128);
            b.writeVarInt(focus);
            b.writeBoolean(choosingFiles);
            b.writeBoolean(confirmAccept);
            b.writeBoolean(transferVisible);
            b.writeUtf(LkjRouteView.clip(currentFile, 128), 128);
            b.writeBoolean(currentFileComplete);
        }

        public static View read(RegistryFriendlyByteBuf b) {
            boolean active = b.readBoolean(), download = b.readBoolean();
            int count = b.readVarInt();
            if (count < 0 || count > 256) throw new IllegalArgumentException();
            var rows = new ArrayList<Row>();
            for (int i = 0; i < count; i++)
                rows.add(
                        new Row(
                                b.readUtf(128),
                                b.readVarInt(),
                                b.readLong(),
                                b.readBoolean(),
                                b.readBoolean()));
            return new View(
                    active,
                    download,
                    rows,
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readUtf(256),
                    b.readUtf(128),
                    b.readVarInt(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readUtf(128),
                    b.readBoolean());
        }
    }

    private static final Set<LkjMaintenance> ACTIVE =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private java.util.function.BooleanSupplier targetValid = () -> true;
    private java.util.function.Supplier<String> operationError = () -> "";

    public void operationError(java.util.function.Supplier<String> error) {
        operationError = Objects.requireNonNull(error);
    }

    private void requireOperation() {
        String error = operationError.get();
        if (!error.isEmpty()) throw new IllegalStateException(error);
    }

    public void target(java.util.function.BooleanSupplier valid) {
        targetValid = valid;
    }

    public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        for (var session : List.copyOf(ACTIVE))
            if (session.server == event.getServer()) {
                session.running = false;
                session.server = null;
                session.device = null;
                session.changed = null;
                session.targetValid = () -> false;
                ACTIVE.remove(session);
            }
    }

    private MinecraftServer server;
    private WorkFiles device, openedArea;
    private List<WorkFiles.Entry> expected = List.of();
    private Map<String, WorkFiles.Entry> transfer = Map.of();
    private static final int PAGE_ROWS = 23;

    int offset() {
        return Math.max(0, cursor - PAGE_ROWS + 1);
    }

    boolean busy() {
        return running || awaitingRestart;
    }

    private void checkTarget(WorkFiles area) {
        requireOperation();
        if (openedArea != area || !targetValid.getAsBoolean())
            throw new IllegalStateException("目标设备已卸载或重绑");
        if (!expected.equals(area.list())) throw new IllegalStateException("主机文件已变化，请重新选择");
    }

    private void checkCard(MinecraftServer server) throws java.io.IOException {
        if (card == null) throw new IllegalStateException("请插入 LKJ 卡");
        card.validate(server);
        if (!download) return;
        var current = LkjCardService.open(server, card).list();
        if (rows.size() == current.size()) {
            boolean same = true;
            for (int i = 0; i < rows.size(); i++) {
                var a = rows.get(i);
                var b = current.get(i);
                if (!a.name().equals(b.name()) || a.modified() != b.modified()
                        || !Arrays.equals(a.bytes(), b.bytes())) {
                    same = false;
                    break;
                }
            }
            if (same) return;
        }
        throw new IllegalStateException("卡内文件已变化，请重新选择");
    }
    private Runnable changed;

    public static void tickAll(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        for (var session : List.copyOf(ACTIVE)) {
            if (session.server != event.getServer()) continue;
            session.tick(
                    session.server, session.server.getTickCount(), session.device, session.changed);
            if (!session.running) {
                ACTIVE.remove(session);
                if (session.observersGone) session.observersClosed();
                else {
                    session.server = null;
                    session.device = null;
                    session.changed = null;
                }
            }
        }
    }

    public void observersClosed() {
        observersGone = true;
        awaitingRestart = false;
        if (!running) {
            active = false;
            ownerId = null;
            card = null;
            confirmation = "";
            server = null;
            device = null;
            changed = null;
            targetValid = () -> false;
        }
    }

    void unbound() {
        if (running) return;
        observersClosed();
        rows = expected = List.of();
        transfer = Map.of();
        queue = List.of();
        done.clear();
        selected.clear();
        openedArea = null;
        operationError = () -> "主机已更换";
        cursor = completed = 0;
        reloadPending = transferVisible = false;
        currentFile = message = "";
    }

    private UUID ownerId;
    private BoundItemSlot card;
    private boolean active, download, running, reloadPending, awaitingRestart, observersGone;

    public void restartResult(boolean accepted, String reason) {
        awaitingRestart = false;
        if (accepted) {
            reloadPending = false;
            active = false;
            ownerId = null;
            card = null;
            observersGone = false;
            confirmation = "";
            message = "";
        } else message = reason;
    }

    private String confirmation = "", message = "";
    private int cursor, completed, focus;
    private boolean choosingFiles, confirmAccept, transferVisible, currentFileComplete;
    private String currentFile = "";
    // Visual button order, independently of the temporary keypad test shortcuts.
    private static final String[] BUTTON_ACTIONS = {"1", "2", "3", "4", "5", "7", "6", "0"};
    private long lastTick = Long.MIN_VALUE;
    private List<WorkFiles.Entry> rows = List.of();
    private List<String> queue = List.of();
    private final Set<String> selected = new LinkedHashSet<>(), done = new HashSet<>();

    public void open(ServerPlayer player, WorkFiles device) {
        open(player, device, null);
    }

    public void open(ServerPlayer player, WorkFiles device, Workstation.Reader reader) {
        if (active) return; // A second observer cannot replace the shared workflow or its card.
        if (openedArea != device) reloadPending = false;
        openedArea = device;
        expected = device.list();
        targetValid = () -> true;
        active = true;
        ownerId = player == null ? null : player.getUUID();
        observersGone = false;
        awaitingRestart = false;
        source(false, device.list());
        transferVisible = false;
        confirmation = message = "";
        bindCard(reader);
    }

    void changedCard(ServerPlayer player, Workstation.Reader reader) {
        if (!active) return;
        boolean interrupted = running;
        if (interrupted) {
            running = false;
            ACTIVE.remove(this);
            server = null;
            device = null;
            changed = null;
        }
        confirmation = "";
        transferVisible = false;
        source(download, download ? List.of() : rows);
        bindCard(reader);
        if (download && card != null) refresh(player.getServer(), null);
        if (interrupted) message = "IC 卡已更换；已中断，完成 " + completed + " / " + queue.size();
    }

    private void bindCard(Workstation.Reader reader) {
        card = null;
        // The host file list is also usable without a card. Only card operations require one.
        if (reader == null || reader.connected() && reader.card().isEmpty()) {
            message = "";
            return;
        }
        try {
            card = BoundItemSlot.bind(reader);
            message = "";
        } catch (RuntimeException ex) {
            message = "读卡错误！";
        }
    }

    public boolean active() {
        return active;
    }

    public void action(
            String action,
            int value,
            ServerPlayer player,
            WorkFiles device,
            Runnable changed,
            Runnable reload) {
        if (!active || awaitingRestart) return;
        if (ownerId != null && (player == null || !ownerId.equals(player.getUUID()))) return;
        if (running) {
            if (action.equals("cancel") || action.equals("0")) {
                running = false;
                ACTIVE.remove(this);
                message = "已中断；完成 " + completed + " / " + queue.size();
                if (observersGone) observersClosed();
            }
            return;
        }
        if (openedArea != device) {
            unbound();
            message = "主机已更换，请重新选择";
            return;
        }
        if (!confirmation.isEmpty()) {
            Boolean decision = confirmationDecision(action, value);
            if (decision == null) return;
            String operation = confirmation;
            confirmation = "";
            message = "";
            if (!decision) return;
            try {
                checkTarget(device);
                if (operation.equals("erase")) {
                    checkCard(player.getServer());
                    if (card == null) throw new IllegalArgumentException("请插入 LKJ 卡");
                    LkjCardService.erase(player.getServer(), card);
                }
                else if (operation.equals("delete")) {
                    for (var name : selected) device.delete(name);
                    changed.run();
                    reloadPending = true;
                } else if (operation.equals("reload")) {
                    awaitingRestart = true;
                    message = "等待主机重启结果";
                    reload.run();
                    return;
                }
                selected.clear();
                expected = device.list();
                refresh(player == null ? null : player.getServer(), device);
            } catch (Exception ex) {
                message = "操作失败：" + safe(ex);
            }
            return;
        }
        if (!message.isEmpty()) {
            if (action.equals("confirm") || action.equals("cancel")) {
                message = "";
                transferVisible = false;
            }
            return;
        }
        if (action.equals("maint_action")) {
            if (value < 0 || value >= BUTTON_ACTIONS.length) return;
            focus = value;
            choosingFiles = false;
            action = BUTTON_ACTIONS[value];
        } else if (action.equals("confirm") && !choosingFiles) {
            action = BUTTON_ACTIONS[focus];
        }
        if (navigate(action, value)) return;
        var server = player == null ? null : player.getServer();
        switch (action) {
            case "1", "2" -> {
                download = action.equals("2");
                expected = device.list();
                source(download, List.of());
                refresh(server, device);
            }
            case "6" -> {
                String error = operationError.get();
                if (!error.isEmpty()) {
                    message = error;
                    break;
                }
                focus = 6;
                choosingFiles = false;
                if (selected.isEmpty()) {
                    message = "未选择文件";
                    break;
                }
                try {
                    checkTarget(device);
                    checkCard(server);
                } catch (Exception errorReading) {
                    message = safe(errorReading);
                    return;
                }
                var entries = new HashMap<String, WorkFiles.Entry>();
                for (var row : rows) if (selected.contains(row.name())) entries.put(row.name(), row);
                transfer = Map.copyOf(entries);
                queue = List.copyOf(selected);
                done.clear();
                completed = 0;
                currentFile = queue.getFirst();
                currentFileComplete = false;
                running = transferVisible = true;
                this.server = server;
                this.device = device;
                this.changed = changed;
                ACTIVE.add(this);
            }
            case "7" -> {
                focus = 5;
                choosingFiles = false;
                ask(download ? "erase" : "delete");
            }
            case "0", "cancel" -> {
                focus = 7;
                choosingFiles = false;
                if (reloadPending && operationError.get().isEmpty()) ask("reload");
                else {
                    active = false;
                    card = null;
                }
            }
        }
    }

    /** Pure menu navigation also used by tests; it cannot perform file I/O. */
    boolean navigate(String action, int value) {
        switch (action) {
            case "3" -> {
                choosingFiles = true;
                focus = 2;
            }
            case "row" -> {
                if (value >= 0 && value < PAGE_ROWS && value + offset() < rows.size()) {
                    value += offset();
                    choosingFiles = true;
                    focus = 2;
                    cursor = value;
                    toggle();
                }
            }
            case "confirm" -> {
                if (choosingFiles) toggle();
            }
            case "4" -> {
                selected.clear();
                rows.forEach(r -> selected.add(r.name()));
                choosingFiles = false;
                focus = 6;
            }
            case "5" -> {
                selected.clear();
                choosingFiles = false;
                focus = 4;
            }
            case "up" -> {
                if (choosingFiles) cursor = Math.max(0, cursor - 1);
                else focus = Math.max(0, focus - 1);
            }
            case "down" -> {
                if (choosingFiles) cursor = Math.min(Math.max(0, rows.size() - 1), cursor + 1);
                else focus = Math.min(BUTTON_ACTIONS.length - 1, focus + 1);
            }
            case "left" -> {
                if (choosingFiles) {
                    choosingFiles = false;
                    focus = 2;
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    void source(boolean fromCard, List<WorkFiles.Entry> files) {
        download = fromCard;
        rows = List.copyOf(files);
        selected.clear();
        done.clear();
        cursor = 0;
        choosingFiles = false;
        focus = download ? 1 : 0;
    }

    void ask(String operation) {
        confirmation = operation;
        confirmAccept = false;
        message = operation.equals("reload") ? "重新启动？" : "确认删除？";
    }

    /** null means only navigation; confirmation starts on Cancel, as figures 09 and 12 show. */
    Boolean confirmationDecision(String action, int value) {
        if (action.equals("left")) {
            confirmAccept = false;
            return null;
        }
        if (action.equals("right")) {
            confirmAccept = true;
            return null;
        }
        if (action.equals("cancel")) return false;
        if (action.equals("confirm_choice")) return value == 1;
        return action.equals("confirm") ? confirmAccept : null;
    }

    private void toggle() {
        if (cursor < rows.size()) {
            String name = rows.get(cursor).name();
            if (!selected.add(name)) selected.remove(name);
            cursor = Math.min(rows.size() - 1, cursor + 1);
        }
    }

    private void refresh(MinecraftServer server, WorkFiles device) {
        if (download && card == null) {
            rows = List.of();
            cursor = 0;
            message = "请插入 LKJ 卡";
            return;
        }
        try {
            rows =
                    download
                            ? LkjCardService.open(server, Objects.requireNonNull(card)).list()
                            : device.list();
            cursor = Math.min(cursor, Math.max(0, rows.size() - 1));
        } catch (Exception ex) {
            rows = List.of();
            cursor = 0;
            message = "读卡错误！";
        }
    }

    /** At most one complete file each server tick; closing any observer never cancels this work. */
    public void tick(MinecraftServer server, long tick, WorkFiles device, Runnable changed) {
        if (!running || tick == lastTick) return;
        lastTick = tick;
        String name = queue.get(completed);
        currentFile = name;
        currentFileComplete = false;
        try {
            checkTarget(device);
            if (card == null) throw new IllegalStateException("尚未绑定卡片");
            card.validate(server);
            var entry = Objects.requireNonNull(transfer.get(name), "转储文件已失效");
            if (download) {
                device.put(entry);
                expected = device.list();
                changed.run();
                reloadPending = true;
            } else LkjCardService.writeFile(server, card, entry);
            done.add(name);
            completed++;
            currentFileComplete = true;
            if (completed == queue.size()) {
                running = false;
                message = "转储成功！";
                refresh(server, device);
            }
        } catch (Exception ex) {
            running = false;
            message = "部分完成 " + completed + " / " + queue.size() + "；" + name + "：" + safe(ex);
        }
    }

    public View view() {
        return new View(
                active,
                download,
                rows.subList(offset(), Math.min(rows.size(), offset() + PAGE_ROWS)).stream()
                        .map(
                                r ->
                                        new Row(
                                                r.name(),
                                                r.size(),
                                                r.modified(),
                                                selected.contains(r.name()),
                                                done.contains(r.name())))
                        .toList(),
                cursor - offset(),
                completed,
                queue.size(),
                running,
                !confirmation.isEmpty(),
                reloadPending,
                message,
                card == null ? "未绑定卡片" : card.cardId().toString(),
                focus,
                choosingFiles,
                confirmAccept,
                transferVisible,
                currentFile,
                currentFileComplete);
    }

    private static String safe(Exception ex) {
        return Objects.toString(ex.getMessage(), ex.getClass().getSimpleName());
    }
}
