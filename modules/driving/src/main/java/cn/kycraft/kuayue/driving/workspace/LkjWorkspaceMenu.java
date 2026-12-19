package cn.kycraft.kuayue.driving.workspace;

import cn.kycraft.kuayue.driving.data.*;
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

import java.util.List;
import java.util.function.BiFunction;

/** LDLib owns transport, menu identity, synchronization and menu lifetime. */
public final class LkjWorkspaceMenu implements PlayerUIMenuType.PlayerUIHolder {
    private static final ResourceLocation EDITOR = ResourceLocation.parse("kuayue:lkj_editor");
    private static final ResourceLocation CARD = ResourceLocation.parse("kuayue:lkj_card");
    private static volatile BiFunction<LkjWorkspaceClient, Boolean, UI> clientViewFactory =
            (client, card) -> UI.empty();

    public static void setClientViewFactory(BiFunction<LkjWorkspaceClient, Boolean, UI> factory) {
        clientViewFactory = factory;
    }
    private final Player owner;
    private final boolean card;
    private final LkjWorkspace workspace;
    private SyncValue<CompoundTag> state;

    private LkjWorkspaceMenu(Player owner, boolean card) {
        this.owner = owner;
        this.card = card;
        workspace =
                owner instanceof ServerPlayer player
                        ? new LkjWorkspace(new PlayerLkjWorkspaceHost(player, card), card)
                        : null;
    }

    public static void register() {
        PlayerUIMenuType.register(EDITOR, player -> new LkjWorkspaceMenu(player, false));
        PlayerUIMenuType.register(CARD, player -> new LkjWorkspaceMenu(player, true));
    }

    public static void open(ServerPlayer player, boolean card) {
        try {
            PlayerUIMenuType.openUI(player, card ? CARD : EDITOR);
        } catch (Exception failure) {
            player.sendSystemMessage(LkjWorkspace.failureText(failure));
        }
    }

    @Override
    public boolean isStillValid(Player player) {
        return player == owner && player.isAlive();
    }

    @Override
    public ModularUI createUI(Player player) {
        var root =
                new UIElement() {
                    @Override
                    public void serverTick() {
                        super.serverTick();
                        if (workspace != null && workspace.busy()) {
                            workspace.step();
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
                                workspace.execute(LkjWorkspaceCodec.readRequest(tag));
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
        else publish();
        ui.syncManager.registerSyncValue(state);
        return ui;
    }

    private void publish() {
        state.setValue(LkjWorkspaceCodec.writeSnapshot(workspace.snapshot()));
    }

    private static UI clientView(LkjWorkspaceClient client, boolean card) {
        return clientViewFactory.apply(client, card);
    }
}
