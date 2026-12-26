package cn.kycraft.kuayue.driving.workspace;

import cn.kycraft.kuayue.spi.ui.SharedPanel;
import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.storage.SoftwareReg;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.storage.Workstation;
import cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.sync.SyncValue;
import com.lowdragmc.lowdraglib2.gui.sync.rpc.RPCEventBuilder;
import com.lowdragmc.lowdraglib2.gui.ui.*;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import cn.kycraft.lattice.core.ui.SharedAttachment;
import cn.kycraft.lattice.core.ui.SharedFrames;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

/** LDLib owns the menu. Each connected view mirrors one machine-owned workspace in server order. */
public final class LkjWorkspaceMenu implements PlayerUIMenuType.PlayerUIHolder, SharedPanel.Holder {
    private final SharedPanel panel;
    @Override public SharedPanel panel() { return panel; }

    private static final ResourceLocation EDITOR = ResourceLocation.parse("kuayue:lkj_editor");
    private static final ResourceLocation CARD = ResourceLocation.parse("kuayue:lkj_card");
    private static final ModuleService<BiFunction<LkjWorkspaceClient, Boolean, UI>> clientViewFactory =
            new ModuleService<>("LKJ 编辑与写卡");

    public static void setClientViewFactory(BiFunction<LkjWorkspaceClient, Boolean, UI> factory) {
        clientViewFactory.bind(factory);
    }
    private final Player owner;
    private final boolean card;
    private final LkjWorkspace workspace;
    private final SharedAttachment attachment = new SharedAttachment();
    private final SharedFrames.Receiver frames = new SharedFrames.Receiver();
    private UUID view;
    private LkjWorkspaceClient client;
    private Runnable sync;
    private int failures;

    /** Register the bounded server-to-client transport for both applications. */
    public static void packets(RegisterPayloadHandlersEvent event) { WorkspaceFrame.register(event); }

    private final ComputerLkjWorkspaceHost host;

    // A queued transfer belongs to the reader and disk. Closing a window only detaches its view.
    private record Transfer(MinecraftServer server, LkjWorkspace workspace) {}
    private static final Map<UUID, Transfer> transfers =
            new HashMap<>();

    public static void tick(ServerTickEvent.Post event) {
        transfers.values().removeIf(menu -> {
            if (menu.server != event.getServer()) return false;
            menu.workspace.step();
            publish(menu.server, menu.workspace);
            return !menu.workspace.busy();
        });
    }

    public static void stopped(ServerStoppedEvent event) {
        transfers.values().removeIf(menu -> menu.server == event.getServer());
    }

    private LkjWorkspaceMenu(Player owner, boolean card, Workstation computer) {
        panel = new SharedPanel(computer);
        this.owner = owner;
        this.card = card;
        host = computer == null ? null : computer.shared(ComputerLkjWorkspaceHost.class,
                () -> new ComputerLkjWorkspaceHost((ServerPlayer) owner, computer, card));
        workspace = host == null ? null : computer.shared(LkjWorkspace.class, () -> new LkjWorkspace(host, card));
    }

    public static void register() {
        PlayerUIMenuType.register(EDITOR, player -> new LkjWorkspaceMenu(player, false, null));
        PlayerUIMenuType.register(CARD, player -> new LkjWorkspaceMenu(player, true, null));
    }

    /** Attach disk items during module construction, before the common menu setup event. */
    public static void registerSoftware() {
        SoftwareReg.of("dmkf", "DMKF2000", 1, (p, pc) -> launch(p, pc, false)).setParent(KuaYue.REGISTRY);
        SoftwareReg.of("thinker", "跨越 IC 卡管理", 2, (p, pc) -> launch(p, pc, true)).retainSession().setParent(KuaYue.REGISTRY);
    }

    public static void open(ServerPlayer player, boolean card) {
        Workstation.Programs.nearby(player, card ? SoftwareReg.builtin("thinker") : SoftwareReg.builtin("dmkf"));
    }

    private static void launch(ServerPlayer player, Workstation computer, boolean card) {
        var holder = new LkjWorkspaceMenu(player, card, computer);
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (id, inventory, p) -> new ModularUIContainerMenu(
                        com.lowdragmc.lowdraglib2.gui.factory.LDMenuTypes.PLAYER_UI.get(), id, inventory, holder),
                net.minecraft.network.chat.Component.literal(card ? "跨越 IC 卡管理" : "DMKF2000")),
                buf -> buf.writeResourceLocation(card ? CARD : EDITOR));
    }

    @Override
    public boolean isStillValid(Player player) {
        return player == owner && player.isAlive() && (!(player instanceof ServerPlayer) || host != null && host.valid((ServerPlayer) player));
    }

    @Override
    public ModularUI createUI(Player player) {
        var root =
                new UIElement() {
                    @Override
                    public void serverTick() {
                        super.serverTick();
                        if (workspace == null || !host.valid((ServerPlayer) owner)) return;
                        if (frames.expire()) {
                            owner.displayClientMessage(net.minecraft.network.chat.Component.literal("工作区操作传输超时"), true);
                            owner.closeContainer();
                            return;
                        }
                        if (card && !workspace.busy() && host.refresh()) {
                            workspace.mediaChanged();
                            publish(owner.getServer(), workspace);
                        }
                    }
                };
        root.layout(layout -> layout.widthPercent(100).heightPercent(100));
        var action =
                RPCEventBuilder.simple(
                        CompoundTag.class,
                        tag -> {
                            if (workspace == null
                                    || !isStillValid(owner)
                                    || !(owner.containerMenu instanceof ModularUIContainerMenu menu)
                                    || menu.uiHolder != this) return;
                            if (!tag.hasUUID("View") || !tag.getUUID("View").equals(attachment.id())) return;
                            if (tag.getBoolean("Sync")) {
                                try { deliver(snapshot(workspace)); }
                                catch (IllegalArgumentException | java.io.UncheckedIOException e) { tooLarge(); }
                                return;
                            }
                            if (owner.isSpectator()) return;
                            if (tag.contains("Dismiss")) {
                                if (workspace.dismiss(tag.getLong("Dismiss"))) publish(owner.getServer(), workspace);
                                return;
                            }
                            try {
                                var input = frames.accept(tag.getCompound("Command"));
                                if (input == null || !input.contains("request", net.minecraft.nbt.Tag.TAG_LONG)) return;
                                var disk = host.volume().id();
                                var active = transfers.get(disk);
                                if (card && active != null && active.workspace != workspace) {
                                    owner.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                                            "workspace.kuayue.error.transfer_busy"), true);
                                    return;
                                }
                                workspace.execute(LkjWorkspaceCodec.readRequest(input));
                                if (workspace.busy()) transfers.put(disk, new Transfer(owner.getServer(), workspace));
                                else if (active != null && active.workspace == workspace) transfers.remove(disk);
                            } catch (IllegalArgumentException | java.io.IOException invalid) {
                                owner.displayClientMessage(net.minecraft.network.chat.Component.literal("工作区操作传输失败，请重新打开"), true);
                                owner.closeContainer();
                                return;
                            }
                            publish(owner.getServer(), workspace);
                        });
        // This emitter belongs to LDLib's existing UI event system.
        var emitter = root.addRPCEvent(action);
        client = new LkjWorkspaceClient(request -> {
            if (view == null) return;
            SharedFrames.encode(LkjWorkspaceCodec.writeRequest(request)).send(part -> {
                var command = new CompoundTag();
                command.putUUID("View", view);
                command.put("Command", part);
                emitter.send(command);
            });
        });
        client.onDismiss(number -> {
            if (view == null) return;
            var command = new CompoundTag();
            command.putUUID("View", view);
            command.putLong("Dismiss", number);
            emitter.send(command);
        });
        sync = () -> {
            var command = new CompoundTag();
            command.putUUID("View", view);
            command.putBoolean("Sync", true);
            emitter.send(command);
        };
        UI content = workspace == null ? clientView(client, card) : UI.empty();
        root.addChild(content.rootElement);
        var ui =
                ModularUI.of(
                        UI.of(
                                root,
                                List.of(),
                                size ->
                                        content.dynamicSize == null
                                                ? size
                                                : content.dynamicSize.apply(size)),
                        player);
        ui.shouldCloseOnEsc(false).shouldCloseOnKeyInventory(false);
        root.setFocusable(true);
        root.addEventListener(
                com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.TICK,
                event -> {
                    if (workspace == null && frames.expire()) recover();
                    if (ui.getFocusedElement() == null) content.rootElement.focus();
                });
        var state = new SyncValue<>("workspace", CompoundTag.class, new CompoundTag());
        state.setAcceptSync(workspace == null);
        state.setToSync(workspace != null);
        if (workspace == null) {
            state.addListener(tag -> {
                if (!tag.hasUUID("View") || tag.getUUID("View").equals(view)) return;
                view = tag.getUUID("View");
                frames.reset();
                sync.run();
            });
        } else {
            var identity = new CompoundTag();
            identity.putUUID("View", attachment.id());
            state.setValue(identity);
        }
        ui.syncManager.registerSyncValue(state);
        return ui;
    }

    void receive(WorkspaceFrame packet) {
        if (workspace != null || !packet.view().equals(view)) return;
        try {
            var tag = frames.accept(packet.part());
            if (tag == null) return;
            client.accept(LkjWorkspaceCodec.readSnapshot(tag), tag.getLong("Completed"), tag.getBoolean("Dismissed"));
            failures = 0;
        } catch (java.io.IOException invalid) {
            recover();
        }
    }

    private void recover() {
        if (++failures <= 2) sync.run();
        else {
            owner.displayClientMessage(net.minecraft.network.chat.Component.literal("工作区同步失败，请重新打开"), true);
            owner.closeContainer();
        }
    }

    private static SharedFrames.Frame snapshot(LkjWorkspace workspace) {
        var data = LkjWorkspaceCodec.writeSnapshot(workspace.snapshot());
        data.putLong("Completed", workspace.lastRequest());
        data.putBoolean("Dismissed", workspace.dismissed());
        return SharedFrames.encode(data);
    }

    private void tooLarge() {
        owner.displayClientMessage(net.minecraft.network.chat.Component.literal("工作区数据过大，无法同步"), true);
        owner.closeContainer();
    }

    private void deliver(SharedFrames.Frame frame) {
        var player = (ServerPlayer) owner;
        int menu = player.containerMenu.containerId;
        frame.send(part -> PacketDistributor.sendToPlayer(player,
                new WorkspaceFrame(menu, attachment.id(), part)));
    }

    private static void publish(MinecraftServer server, LkjWorkspace workspace) {
        SharedFrames.Frame frame = null;
        for (var player : server.getPlayerList().getPlayers()) {
            if (player.containerMenu instanceof ModularUIContainerMenu open
                    && open.uiHolder instanceof LkjWorkspaceMenu viewer && viewer.workspace == workspace
                    && viewer.isStillValid(player)) {
                try {
                    if (frame == null) frame = snapshot(workspace);
                    viewer.deliver(frame);
                } catch (IllegalArgumentException | java.io.UncheckedIOException e) {
                    viewer.tooLarge();
                }
            }
        }
    }

    private static UI clientView(LkjWorkspaceClient client, boolean card) {
        return clientViewFactory.require().apply(client, card);
    }
}
