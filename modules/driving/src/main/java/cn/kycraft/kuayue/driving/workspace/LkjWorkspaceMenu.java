package cn.kycraft.kuayue.driving.workspace;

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
import java.util.HashMap;
import java.util.UUID;
import java.util.Map;
import java.util.List;
import java.util.function.BiFunction;

/** LDLib owns transport, menu identity, synchronization and menu lifetime. */
public final class LkjWorkspaceMenu implements PlayerUIMenuType.PlayerUIHolder {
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
    private SyncValue<CompoundTag> state;

    private final ComputerLkjWorkspaceHost host;

    // A queued transfer belongs to the reader and disk. Closing a window only detaches its view.
    private static final Map<UUID, LkjWorkspaceMenu> transfers =
            new HashMap<>();

    public static void tick(ServerTickEvent.Post event) {
        transfers.values().removeIf(menu -> {
            if (menu.owner.getServer() != event.getServer()) return false;
            menu.workspace.step();
            menu.publish();
            return !menu.workspace.busy();
        });
    }

    public static void stopped(ServerStoppedEvent event) {
        transfers.values().removeIf(menu -> menu.owner.getServer() == event.getServer());
    }

    private LkjWorkspaceMenu(Player owner, boolean card, Workstation computer) {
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
                        if (card && !workspace.busy() && host.refresh()) {
                            workspace.mediaChanged();
                            publish();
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
                            try {
                                var disk = host.volume().id();
                                var active = transfers.get(disk);
                                if (card && active != null && active.workspace != workspace) {
                                    owner.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                                            "workspace.kuayue.error.transfer_busy"), true);
                                    return;
                                }
                                workspace.execute(LkjWorkspaceCodec.readRequest(tag));
                                if (workspace.busy()) transfers.put(disk, this);
                                else if (active != null && active.workspace == workspace) transfers.remove(disk);
                            } catch (IllegalArgumentException invalid) {
                                return;
                            }
                            publish();
                        });
        // This emitter belongs to LDLib's existing UI event system.
        var emitter = root.addRPCEvent(action);
        var client =
                new LkjWorkspaceClient(
                        request -> emitter.send(LkjWorkspaceCodec.writeRequest(request)));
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
                    if (ui.getFocusedElement() == null) content.rootElement.focus();
                });
        state = new SyncValue<>("workspace", CompoundTag.class, new CompoundTag());
        state.setAcceptSync(workspace == null);
        state.setToSync(workspace != null);
        if (workspace == null)
            state.addListener(
                    tag -> {
                        if (!tag.isEmpty()) client.accept(LkjWorkspaceCodec.readSnapshot(tag));
                    });
        else state.setValue(LkjWorkspaceCodec.writeSnapshot(workspace.snapshot()));
        ui.syncManager.registerSyncValue(state);
        return ui;
    }

    private void publish() {
        var value = LkjWorkspaceCodec.writeSnapshot(workspace.snapshot());
        for (var player : ((ServerPlayer) owner).server.getPlayerList().getPlayers()) {
            if (player.containerMenu instanceof ModularUIContainerMenu open
                    && open.uiHolder instanceof LkjWorkspaceMenu viewer && viewer.workspace == workspace
                    && viewer.state != null && viewer.isStillValid(player)) viewer.state.setValue(value.copy());
        }
    }

    private static UI clientView(LkjWorkspaceClient client, boolean card) {
        return clientViewFactory.require().apply(client, card);
    }
}
