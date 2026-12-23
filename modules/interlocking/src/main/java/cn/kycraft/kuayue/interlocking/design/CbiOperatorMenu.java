package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Command;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Op;
import cn.kycraft.kuayue.interlocking.design.InterlockingHostEndpoint.ActionResult;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.dispatch.StationFeed;
import cn.kycraft.kuayue.interlocking.dispatch.StationFeed.Board;
import cn.kycraft.kuayue.interlocking.dispatch.StationMonitor;
import cn.kycraft.kuayue.interlocking.survey.SurveyScan;
import cn.kycraft.kuayue.storage.Workstation;
import cn.kycraft.lattice.core.saved.ExternalNbtView;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;

import java.io.IOException;
import java.util.*;

/**
 * Server-side menu backing {@link Workstation.Software#CBI}. Discovers every linked {@link
 * InterlockingHostEndpoint} via {@link Workstation#linkedEndpoints()} so the workstation software
 * works identically with a 6502 interface cabinet or a pure CBI interlocking machine.
 */
public final class CbiOperatorMenu implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:cbi_operator");
    static final UUID VIEW_ID = new UUID(0, 41);
    static final ExternalNbtView<CompoundTag> VIEW = new ExternalNbtView<>(ID, (tag, r) -> tag);

    private final Workstation computer;
    private final UUID clientSessionId = UUID.randomUUID();
    private final boolean monitorOnly;
    private InterlockingHostEndpoint connected;
    private Board subscribed;
    private boolean remote;

    /**
     * Validate the actual drawing, its managed sheet and its physical installation before
     * registration.
     */
    public static StationFeed.Provider stationFeed() {
        return new StationFeed.Provider() {
            public List<Board> boards(ServerLevel level, Workstation terminal, String file) {
                var view = new CbiOperatorMenu(terminal, true);
                try {
                    var files = view.listScreens();
                    CbiScreenLayout drawing;
                    if (!file.isBlank()) {
                        if (!files.contains(file))
                            throw new IllegalArgumentException("请选择本站 CBI 画面");
                        drawing = view.loadScreen(file);
                    } else if (files.size() == 1) drawing = view.loadScreen(files.getFirst());
                    else if (files.isEmpty())
                        drawing =
                                CbiScreenLayout.generate(
                                        SurveyScan.read(terminal.scan()), Set.of(), "测绘临时图", true);
                    else throw new IllegalArgumentException("请在文件管理中选用本站画面");
                    var result = new ArrayList<Board>();
                    for (var page : drawing.pages()) {
                        var diagram = page.diagram();
                        if (diagram == null) continue;
                        UUID site =
                                diagram.stationId() != null
                                        ? diagram.stationId()
                                        : SurveyScan.read(terminal.scan()).stream()
                                                .filter(
                                                        s ->
                                                                s.id() != null
                                                                        && s.id().toString()
                                                                                .equals(
                                                                                        diagram
                                                                                                .area())
                                                                        && s.stationId() != null)
                                                .map(s -> s.stationId())
                                                .findFirst()
                                                .orElse(null);
                        if (site == null) continue;
                        for (var pos : terminal.linkedEndpoints()) {
                            if (!level.hasChunkAt(pos)
                                    || !(level.getBlockEntity(pos)
                                            instanceof InterlockingHostEndpoint device)) continue;
                            var host = device.currentInstallation();
                            if (host == null || !host.managedAreas().contains(diagram.area()))
                                continue;
                            if (result.stream().anyMatch(row -> row.site().equals(site)))
                                throw new IllegalArgumentException("本站有多个采集来源，请核对接线和图幅");
                            var single =
                                    new CbiScreenLayout(
                                            drawing.version(),
                                            page.title(),
                                            Set.of(diagram.area()),
                                            true,
                                            List.of(page),
                                            Map.of());
                            var validated = single.syncTurnoutGroups(host.availablePorts());
                            var seen = new HashSet<String>();
                            for (var window : diagram.windows())
                                if (!seen.add(window.id()))
                                    throw new IllegalArgumentException("车次窗标识重复");
                            if (page.sections().stream()
                                            .anyMatch(w -> !w.area().equals(diagram.area()))
                                    || page.signals().stream()
                                            .anyMatch(w -> !w.area().equals(diagram.area())))
                                throw new IllegalArgumentException("画面设备不属于本站图幅");
                            var history = DmisStations.get(level);
                            history.checkDiagram(host.hostId(), diagram);
                            result.add(
                                    new Board(
                                            site,
                                            page.title(),
                                            host.hostId(),
                                            pos,
                                            diagram.area(),
                                            CbiScreenCodec.encode(validated)));
                        }
                    }
                    if (result.isEmpty())
                        throw new IllegalArgumentException("请核对本站联锁接线，并用本站测绘重新导出 CBI 画面");
                    return result;
                } catch (IOException ex) {
                    throw new IllegalArgumentException("画面读取失败 " + ex.getMessage());
                }
            }

            public boolean sameStock(String area, UUID registered, String window) {
                return registered != null
                        && cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key(
                                        area + "/stock/" + registered)
                                .equals(window);
            }

            public CompoundTag reports(ServerLevel level, Board b) {
                return DmisStations.get(level).view(b.host(), b.area());
            }

            public StationMonitor.Session monitor(
                    java.util.function.Supplier<List<StationFeed.Source>> sources, boolean local) {
                var view = new CbiOperatorMenu(null, true);
                view.remote = !local;
                return (player, menu, op, arg, rev) -> {
                    var options = sources.get();
                    String decodeError = null;
                    if (op == StationMonitor.Query.SELECT_HOST || view.subscribed == null) {
                        var selected =
                                options.stream()
                                        .filter(
                                                x ->
                                                        op != StationMonitor.Query.SELECT_HOST
                                                                || x.board()
                                                                        .site()
                                                                        .toString()
                                                                        .equals(arg))
                                        .findFirst();
                        if (selected.isPresent()) {
                            var nextBoard = selected.get().board();
                            try {
                                view.setScreen(
                                        nextBoard.name(),
                                        CbiScreenCodec.decode(nextBoard.drawing()));
                                view.subscribed = nextBoard;
                                view.selectedHostId = view.subscribed.host();
                            } catch (RuntimeException ex) {
                                decodeError =
                                        ex.getMessage() == null ? "画面解码失败" : ex.getMessage();
                            }
                        }
                    }
                    var picked =
                            options.stream()
                                    .filter(
                                            x ->
                                                    view.subscribed != null
                                                            && x.board()
                                                                    .site()
                                                                    .equals(view.subscribed.site()))
                                    .findFirst()
                                    .orElse(null);
                    if (picked != null && picked.board() != view.subscribed) {
                        var nextBoard = picked.board();
                        try {
                            view.setScreen(
                                    nextBoard.name(),
                                    CbiScreenCodec.decode(nextBoard.drawing()));
                            view.subscribed = nextBoard;
                            view.selectedHostId = view.subscribed.host();
                        } catch (RuntimeException ex) {
                            decodeError = ex.getMessage() == null ? "画面解码失败" : ex.getMessage();
                        }
                    }
                    view.peers = options;
                    view.stationPc = picked == null ? null : picked.terminal();
                    if (decodeError != null) {
                        view.statusIndex++;
                        view.fail(decodeError);
                        view.discoverHosts(player);
                        view.sendSync(player, menu, rev);
                        return;
                    }
                    var action =
                            local && op == StationMonitor.Query.REPORT_TRAIN
                                    ? Op.REPORT_TRAIN
                                    : Op.REFRESH;
                    view.handle(player, new Command(menu, action, rev, arg, "", false));
                };
            }
        };
    }

    private Workstation stationPc;
    private List<StationFeed.Source> peers = List.of();
    private List<StandardPorts.PortBindingDescriptor> bindings = List.of();
    private List<StandardPortId> controls = List.of();
    private long revision = clientSessionId.getLeastSignificantBits();
    private List<String> files = List.of();
    private long nextFilePoll;
    private final Map<UUID, InterlockingHostEndpoint> hostMap = new LinkedHashMap<>();
    private final Map<UUID, BlockPos> hostPositions = new HashMap<>();
    private UUID selectedHostId;
    private String selectedScreenName = "";
    private String lastAutoLoadFailedFile;
    private CbiScreenLayout activeScreen;
    private long statusIndex;
    private String statusMessage = "";
    private boolean statusError = false;

    public CbiOperatorMenu(Player p) {
        this(null, false);
        if (p.level().isClientSide) VIEW.clear();
    }

    private CbiOperatorMenu(Workstation computer, boolean monitorOnly) {
        this.computer = computer;
        this.monitorOnly = monitorOnly;
    }

    /** Opens a monitor session with train reporting but no interlocking controls. */
    public static StationMonitor.Session monitor(Workstation computer) {
        var view = new CbiOperatorMenu(computer, true);
        return (player, menu, query, arg, rev) ->
                view.handle(
                        player, new Command(menu, Op.valueOf(query.name()), rev, arg, "", false));
    }

    public static void open(ServerPlayer player, Workstation computer) {
        var holder = new CbiOperatorMenu(computer, false);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) ->
                                new ModularUIContainerMenu(
                                        com.lowdragmc.lowdraglib2.gui.factory.LDMenuTypes.PLAYER_UI
                                                .get(),
                                        id,
                                        inventory,
                                        holder),
                        Component.literal("计算机联锁操表")),
                buf -> buf.writeResourceLocation(ID));
    }

    @Override
    public boolean isStillValid(Player p) {
        if (!p.isAlive()) {
            notifyDisconnect();
            return false;
        }
        if (p instanceof ServerPlayer server) {
            boolean valid = computer != null && computer.valid(server);
            if (!valid) notifyDisconnect();
            return valid;
        }
        return true;
    }

    public static void onContainerClosed(
            net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Close event) {
        if (event.getContainer() instanceof ModularUIContainerMenu menu
                && menu.uiHolder instanceof CbiOperatorMenu holder) {
            holder.notifyDisconnect();
        }
    }

    void notifyDisconnect() {
        if (connected != null && !monitorOnly) connected.clientDisconnected(clientSessionId);
        connected = null;
    }

    private void refreshConnection() {
        var host = activeHost();
        if (host != null && !host.hostOnline()) host = null;
        var ports =
                host == null
                        ? List.<StandardPorts.PortBindingDescriptor>of()
                        : host.availablePorts();
        if (host != connected || !ports.equals(bindings)) {
            notifyDisconnect();
            connected = host;
            bindings = List.copyOf(ports);
            revision++;
        }
    }

    private void setScreen(String name, CbiScreenLayout screen) {
        if (screen == null || screen.pages().isEmpty())
            throw new IllegalArgumentException("画面没有可用图幅，请核对测绘范围");
        if (connected != null && !monitorOnly) connected.clientDisconnected(clientSessionId);
        activeScreen = screen;
        selectedScreenName = name;
        controls = screen.controlPorts();
        revision++;
    }

    @Override
    public ModularUI createUI(Player p) {
        return cn.kycraft.kuayue.spi.ui.ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
    }

    private void discoverHosts(ServerPlayer player) {
        hostMap.clear();
        hostPositions.clear();
        if (!(player.level() instanceof ServerLevel level)) return;
        if (computer == null) {
            if (subscribed != null
                    && stationPc != null
                    && stationPc.connected()
                    && stationPc.linkedEndpoints().contains(subscribed.device())
                    && level.hasChunkAt(subscribed.device())
                    && level.getBlockEntity(subscribed.device())
                            instanceof InterlockingHostEndpoint endpoint) {
                var host = endpoint.currentInstallation();
                if (host != null
                        && host.hostId().equals(subscribed.host())
                        && host.managedAreas().contains(subscribed.area())) {
                    hostMap.put(host.hostId(), host);
                    hostPositions.put(host.hostId(), subscribed.device());
                }
            }
            refreshConnection();
            return;
        }
        for (BlockPos pos : computer.linkedEndpoints()) {
            if (!level.hasChunkAt(pos)) continue;
            if (level.getBlockEntity(pos) instanceof InterlockingHostEndpoint host) {
                hostMap.put(host.hostId(), host.currentInstallation());
                hostPositions.put(host.hostId(), pos.immutable());
            }
        }
        // Never redirect a stale click to another installation after a cable is pulled.
        if (selectedHostId == null && hostMap.size() == 1) {
            selectedHostId = hostMap.keySet().iterator().next();
            revision++;
        }
        refreshConnection();
    }

    private InterlockingHostEndpoint activeHost() {
        return selectedHostId == null ? null : hostMap.get(selectedHostId);
    }

    private List<String> listScreens() {
        var names = new LinkedHashSet<String>();
        if (computer == null) return List.of();
        try {
            if (computer.volume() != null)
                names.addAll(CbiScreenCodec.listVolume(computer.volume()));
        } catch (IOException ignored) {
        }
        try {
            if (computer.usb() != null) {
                for (String n : CbiScreenCodec.listVolume(computer.usb())) {
                    names.add("usb:" + n);
                }
            }
        } catch (IOException ignored) {
        }
        return List.copyOf(names);
    }

    private CbiScreenLayout loadScreen(String name) throws IOException {
        if (computer == null || name == null || name.isBlank()) return null;
        if (name.startsWith("usb:")) {
            if (computer.usb() == null) throw new IOException("未插入 U 盘");
            return CbiScreenCodec.readFromVolume(computer.usb(), name.substring(4));
        }
        return CbiScreenCodec.readFromVolume(computer.volume(), name);
    }

    void handle(ServerPlayer player, Command cmd) {
        discoverHosts(player);
        if (cmd.op() != Op.REFRESH) {
            statusIndex++;
            statusMessage = "";
            statusError = false;
        }
        long now = player.level().getGameTime();
        if (now >= nextFilePoll || cmd.revision() == 0 || cmd.op() == Op.LOAD_SCREEN) {
            files = listScreens();
            if (lastAutoLoadFailedFile != null && !files.contains(lastAutoLoadFailedFile)) {
                lastAutoLoadFailedFile = null;
            }
            nextFilePoll = now + 40;
        }
        try {
            switch (cmd.op()) {
                case REFRESH -> {
                    if (activeScreen == null && files.size() == 1) {
                        String candidate = files.getFirst();
                        if (!candidate.equals(lastAutoLoadFailedFile)) {
                            try {
                                setScreen(candidate, loadScreen(candidate));
                                lastAutoLoadFailedFile = null;
                            } catch (Exception ex) {
                                lastAutoLoadFailedFile = candidate;
                                throw ex;
                            }
                        }
                    }
                }
                case SELECT_HOST -> {
                    UUID next = UUID.fromString(cmd.arg1());
                    if (!hostMap.containsKey(next)) {
                        fail("所选设备已断开");
                    } else {
                        selectedHostId = next;
                        revision++;
                        refreshConnection();
                        statusMessage = "已选择 " + hostMap.get(next).hostName();
                    }
                }
                case LOAD_SCREEN -> {
                    lastAutoLoadFailedFile = null;
                    var loaded = loadScreen(cmd.arg1());
                    if (loaded == null) {
                        fail("画面文件不存在");
                    } else {
                        setScreen(cmd.arg1(), loaded);
                        statusMessage = "已加载画面 " + loaded.title();
                    }
                }
                case GENERATE_TEMP_SCREEN -> {
                    var sheets = SurveyScan.read(computer.scan());
                    var host = activeHost();
                    Set<String> filter = host != null ? host.managedAreas() : Set.of();
                    setScreen(
                            "测绘临时图",
                            CbiScreenLayout.generate(sheets, filter, "测绘临时图", monitorOnly));
                    statusMessage = "已凭测绘生成临时视图";
                }
                case REPORT_TRAIN -> {
                    if (player.isSpectator())
                        throw new IllegalArgumentException("旁观者不能操作车次窗");
                    if (!monitorOnly
                            || connected == null
                            || activeScreen == null
                            || revision != cmd.revision())
                        throw new IllegalArgumentException("实站调监已断开或画面已变化");
                    String[] fields = cmd.arg1().split("/", -1);
                    if (fields.length != 4 || !connected.managedAreas().contains(fields[0]))
                        throw new IllegalArgumentException("本站没有该车次窗");
                    var diagram =
                            activeScreen.pages().stream()
                                    .map(CbiScreenLayout.ScreenPage::diagram)
                                    .filter(Objects::nonNull)
                                    .filter(it -> it.area().equals(fields[0]))
                                    .findFirst()
                                    .orElseThrow(() -> new IllegalArgumentException("请重新导出本站画面"));
                    var w = diagram.window(fields[1]);
                    if (w == null) throw new IllegalArgumentException("本站没有该车次窗");
                    var live = connected.telemetrySnapshot();
                    if (w.gate()
                            ? live.signal(w.id())
                                    .filter(a -> a.online() && a.area().equals(diagram.area()))
                                    .isEmpty()
                            : !w.tracks().stream()
                                    .allMatch(
                                            id ->
                                                    live.section(id)
                                                            .filter(
                                                                    a ->
                                                                            a.online()
                                                                                    && a.area()
                                                                                            .equals(
                                                                                                    diagram
                                                                                                            .area()))
                                                            .isPresent()))
                        throw new IllegalArgumentException("车次窗所对应的站场设备未连接");
                    DmisStations.get(player.serverLevel())
                            .report(
                                    selectedHostId,
                                    hostPositions.get(selectedHostId),
                                    diagram,
                                    fields[1],
                                    Long.parseLong(fields[2]),
                                    fields[3],
                                    player.getGameProfile().getName());
                    statusMessage =
                            fields[3].isEmpty() ? "已撤销车次" : "已登记  " + w.name() + "  " + fields[3];
                }
                case PRESS -> handleAction(player, cmd, ActionKind.PRESS);
                case LATCH -> handleAction(player, cmd, ActionKind.LATCH);
                case COMBO -> handleAction(player, cmd, ActionKind.COMBO);
            }
        } catch (Exception ex) {
            fail(ex.getMessage() == null ? "操表请求失败" : ex.getMessage());
        }
        sendSync(player, cmd.menu(), cmd.revision());
    }

    private enum ActionKind {
        PRESS,
        LATCH,
        COMBO
    }

    private void handleAction(ServerPlayer player, Command cmd, ActionKind kind) {
        if (player.isSpectator()) {
            fail("旁观者不能操作联锁设备");
            return;
        }
        if (monitorOnly || activeScreen == null || activeScreen.readOnly()) {
            fail("未打开可操作画面");
            return;
        }
        if (connected == null || cmd.revision() != revision) {
            fail("设备或画面已变更，请核对后重新操作");
            return;
        }
        var first = resolveControl(cmd.arg1());
        long now = player.level().getGameTime();
        if (first.role().maintained() != (kind == ActionKind.LATCH)
                || CbiScreenLayout.isPrefixRole(first.role()) != (kind == ActionKind.COMBO)
                || first instanceof StandardPorts.SectionPort
                || (first instanceof StandardPorts.PointPort && kind == ActionKind.PRESS)) {
            throw new IllegalArgumentException("操作方式与按钮不符");
        }
        ActionResult result =
                switch (kind) {
                    case PRESS -> connected.pressPort(clientSessionId, first, now, cmd.flag());
                    case LATCH -> connected.setLatchPort(clientSessionId, first, cmd.flag());
                    case COMBO -> {
                        var target = resolveControl(cmd.arg2());
                        if (!CbiScreenLayout.validPair(first, target)) {
                            throw new IllegalArgumentException("组合按钮不匹配");
                        }
                        yield connected.pressComboPorts(
                                clientSessionId, first, target, now, cmd.flag());
                    }
                };
        statusMessage = result.message();
        statusError = !result.accepted();
    }

    private StandardPortId resolveControl(String index) {
        int id = Integer.parseInt(index);
        if (id < 0 || id >= controls.size()) throw new IllegalArgumentException("画面中没有该按钮");
        var port = controls.get(id);
        var result = StandardPorts.PortBindingDescriptor.resolve(bindings, port);
        if (!result.matched()) throw new IllegalArgumentException("所选按钮未接通");
        return port;
    }

    private void fail(String message) {
        statusMessage = message;
        statusError = true;
    }

    private void sendSync(ServerPlayer player, int menuId, long ack) {
        var tag = new CompoundTag();
        tag.putLong("StatusIndex", statusIndex);
        tag.putString("Status", statusMessage);
        tag.putBoolean("StatusError", statusError);

        var hostsList = new ListTag();
        for (var h : hostMap.values()) {
            var ht = new CompoundTag();
            ht.putUUID("Id", h.hostId());
            ht.putString("Name", h.hostName());
            ht.putString("Kind", h.hostKind());
            ht.putBoolean("Online", h.hostOnline());
            hostsList.add(ht);
        }
        if (computer == null) {
            hostsList.clear();
            for (var peer : peers) {
                var item = new CompoundTag();
                item.putUUID("Id", peer.board().site());
                item.putString("Name", peer.board().name());
                item.putString("Kind", "STPC");
                item.putBoolean("Online", peer.terminal() != null);
                hostsList.add(item);
            }
            tag.putBoolean("ReadOnlyRemote", remote);
        }
        tag.put("Hosts", hostsList);
        if (selectedHostId != null)
            tag.putUUID("SelectedHost", subscribed == null ? selectedHostId : subscribed.site());

        var screensList = new ListTag();
        for (String name : files) screensList.add(StringTag.valueOf(name));
        tag.put("ScreenFiles", screensList);
        tag.putString("SelectedScreen", selectedScreenName);

        tag.putLong("Revision", revision);
        tag.putBoolean("HostOnline", connected != null);
        if (connected != null) {
            var snap = connected.telemetrySnapshot();
            if (subscribed != null) {
                String area = subscribed.area();
                snap =
                        new StationTelemetry.StationTelemetrySnapshot(
                                snap.signals().stream().filter(v -> area.equals(v.area())).toList(),
                                snap.sections().stream()
                                        .filter(v -> area.equals(v.area()))
                                        .toList(),
                                snap.points().stream().filter(v -> area.equals(v.area())).toList(),
                                snap.blocks().stream().filter(v -> area.equals(v.area())).toList(),
                                snap.zones().stream().filter(v -> area.equals(v.area())).toList(),
                                snap.online() && !snap.disconnectedAreas().contains(area),
                                Set.of());
            }
            tag.put("Telemetry", CbiOperatorPackets.writeTelemetry(snap));
            if (monitorOnly && activeScreen != null) {
                var reports = new CompoundTag();
                var stations = DmisStations.get(player.serverLevel());
                for (var page : activeScreen.pages()) {
                    var diagram = page.diagram();
                    if (diagram != null && connected.managedAreas().contains(diagram.area()))
                        reports.put(diagram.area(), stations.view(selectedHostId, diagram.area()));
                }
                tag.put("Reports", reports);
                tag.putLong("RailwayTime", cn.kycraft.kuayue.time.RailwayClock.millis());
            }
            if (!monitorOnly && activeScreen != null) {
                var latched = new ArrayList<Integer>();
                for (int i = 0; i < controls.size(); i++) {
                    var port = controls.get(i);
                    if (!port.role().maintained()) continue;
                    var res = StandardPorts.PortBindingDescriptor.resolve(bindings, port);
                    if (res.matched() && connected.latched(res.binding())) latched.add(i);
                }
                tag.putIntArray("Latched", latched);
            }
        }
        // A lost asynchronous decode must be retried until this exact revision is acknowledged.
        if (activeScreen != null && revision != ack) {
            var synced = activeScreen.syncTurnoutGroups(bindings);
            tag.put("ScreenLayout", CbiScreenCodec.encodeNbt(synced));
            if (!monitorOnly && connected != null) {
                tag.put("AvailablePorts", CbiOperatorPackets.writePortBindings(bindings));
            }
        }
        VIEW.send(player, menuId, VIEW_ID, tag);
    }
}
