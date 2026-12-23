package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Command;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Op;
import cn.kycraft.kuayue.interlocking.design.InterlockingHostEndpoint.ActionResult;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.survey.SurveyScan;
import cn.kycraft.kuayue.storage.Workstation;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import cn.kycraft.lattice.core.saved.ExternalNbtView;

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
    private final Set<UUID> touchedHosts = new LinkedHashSet<>();
    private final Map<UUID, InterlockingHostEndpoint> hostMap = new LinkedHashMap<>();
    private UUID selectedHostId;
    private String selectedScreenName = "";
    private CbiScreenLayout activeScreen;
    private String statusMessage = "";
    private boolean statusError = false;
    private boolean screenDirty = true;

    public CbiOperatorMenu(Player p) {
        this(p, null);
    }

    private CbiOperatorMenu(Player p, Workstation computer) {
        this.computer = computer;
        if (p.level().isClientSide) VIEW.clear();
    }

    public static void open(ServerPlayer player, Workstation computer) {
        var holder = new CbiOperatorMenu(player, computer);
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
        for (UUID id : touchedHosts) {
            var host = hostMap.get(id);
            if (host != null) host.clientDisconnected(clientSessionId);
        }
        touchedHosts.clear();
    }

    @Override
    public ModularUI createUI(Player p) {
        return cn.kycraft.kuayue.spi.ui.ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
    }

    private void discoverHosts(ServerPlayer player) {
        hostMap.clear();
        if (!(player.level() instanceof ServerLevel level) || computer == null) return;
        for (BlockPos pos : computer.linkedEndpoints()) {
            if (!level.hasChunkAt(pos)) continue;
            if (level.getBlockEntity(pos) instanceof InterlockingHostEndpoint host) {
                hostMap.put(host.hostId(), host);
            }
        }
        if (selectedHostId == null || !hostMap.containsKey(selectedHostId)) {
            selectedHostId = hostMap.isEmpty() ? null : hostMap.keySet().iterator().next();
        }
    }

    private InterlockingHostEndpoint activeHost() {
        return selectedHostId == null ? null : hostMap.get(selectedHostId);
    }

    private List<String> listScreens() {
        var names = new LinkedHashSet<String>();
        if (computer == null) return List.of();
        try {
            if (computer.volume() != null) names.addAll(CbiScreenCodec.listVolume(computer.volume()));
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
        statusError = false;
        try {
            switch (cmd.op()) {
                case REFRESH -> {
                    if (activeScreen == null) {
                        var available = listScreens();
                        if (!available.isEmpty()) {
                            selectedScreenName = available.getFirst();
                            activeScreen = loadScreen(selectedScreenName);
                            screenDirty = true;
                        }
                    }
                }
                case SELECT_HOST -> {
                    UUID next = UUID.fromString(cmd.arg1());
                    if (!hostMap.containsKey(next)) {
                        fail("未找到该联锁宿主");
                    } else {
                        selectedHostId = next;
                        screenDirty = true;
                        statusMessage = "已切换宿主: " + hostMap.get(next).hostName();
                    }
                }
                case LOAD_SCREEN -> {
                    var loaded = loadScreen(cmd.arg1());
                    if (loaded == null) {
                        fail("画面文件不存在");
                    } else {
                        selectedScreenName = cmd.arg1();
                        activeScreen = loaded;
                        screenDirty = true;
                        statusMessage = "已加载画面 " + loaded.title();
                    }
                }
                case GENERATE_TEMP_SCREEN -> {
                    var sheets = SurveyScan.read(computer.scan());
                    var host = activeHost();
                    Set<String> filter = host != null ? host.managedAreas() : Set.of();
                    activeScreen = CbiScreenLayout.generate(sheets, filter, "临时操表视图");
                    selectedScreenName = "(临时)";
                    screenDirty = true;
                    statusMessage = "已凭测绘生成临时视图";
                }
                case PRESS -> handleAction(player, cmd, ActionKind.PRESS);
                case LATCH -> handleAction(player, cmd, ActionKind.LATCH);
                case COMBO -> handleAction(player, cmd, ActionKind.COMBO);
            }
        } catch (Exception ex) {
            fail(ex.getMessage() == null ? "操表请求失败" : ex.getMessage());
        }
        sendSync(player, cmd.menu());
    }

    private enum ActionKind {
        PRESS,
        LATCH,
        COMBO
    }

    private void handleAction(ServerPlayer player, Command cmd, ActionKind kind) {
        if (activeScreen != null && activeScreen.readOnly()) {
            fail("只读复示画面禁止操作");
            return;
        }
        var host = activeHost();
        if (host == null) {
            fail("未连接联锁宿主");
            return;
        }
        touchedHosts.add(host.hostId());
        long now = player.level().getGameTime();
        ActionResult result =
                switch (kind) {
                    case PRESS ->
                            host.pressPort(
                                    clientSessionId,
                                    StandardPortId.decode(cmd.arg1()),
                                    now,
                                    cmd.flag());
                    case LATCH ->
                            host.setLatchPort(
                                    clientSessionId,
                                    StandardPortId.decode(cmd.arg1()),
                                    cmd.flag());
                    case COMBO ->
                            host.pressComboPorts(
                                    clientSessionId,
                                    StandardPortId.decode(cmd.arg1()),
                                    StandardPortId.decode(cmd.arg2()),
                                    now,
                                    cmd.flag());
                };
        statusMessage = result.message();
        statusError = !result.accepted();
    }

    private void fail(String message) {
        statusMessage = message;
        statusError = true;
    }

    private void sendSync(ServerPlayer player, int menuId) {
        var tag = new CompoundTag();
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
        tag.put("Hosts", hostsList);
        if (selectedHostId != null) tag.putUUID("SelectedHost", selectedHostId);

        var screensList = new ListTag();
        for (String name : listScreens()) screensList.add(StringTag.valueOf(name));
        tag.put("ScreenFiles", screensList);
        tag.putString("SelectedScreen", selectedScreenName);

        var host = activeHost();
        if (host != null) {
            var available = host.availablePorts();
            tag.putBoolean("HostOnline", host.hostOnline());
            tag.put("AvailablePorts", CbiOperatorPackets.writePortBindings(available));
            tag.put("Telemetry", CbiOperatorPackets.writeTelemetry(host.telemetrySnapshot()));
            if (activeScreen != null) {
                var issues = host.auditScreenPorts(activeScreen.referencedPorts());
                tag.put("PortIssues", CbiOperatorPackets.writeIssues(issues));
                if (screenDirty) {
                    var synced = activeScreen.syncTurnoutGroups(available);
                    tag.put("ScreenLayout", CbiScreenCodec.encodeNbt(synced));
                    screenDirty = false;
                }
            }
        } else {
            tag.putBoolean("HostOnline", false);
            if (activeScreen != null && screenDirty) {
                tag.put("ScreenLayout", CbiScreenCodec.encodeNbt(activeScreen));
                screenDirty = false;
            }
        }
        VIEW.send(player, menuId, VIEW_ID, tag);
    }
}
