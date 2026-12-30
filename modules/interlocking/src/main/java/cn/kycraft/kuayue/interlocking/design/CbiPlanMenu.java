package cn.kycraft.kuayue.interlocking.design;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;

import cn.kycraft.lattice.core.saved.ExternalNbtView;

import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import cn.kycraft.kuayue.interlocking.cbi.CbiEquipment.CbiInterlockingBlockEntity;
import cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec;
import cn.kycraft.kuayue.storage.*;
import net.minecraft.world.InteractionHand;

import java.io.IOException;
import java.util.*;

public final class CbiPlanMenu implements PlayerUIMenuType.PlayerUIHolder {
    static final ResourceLocation ID = RelayEquipment.id("cbi_plan_menu");
    static final UUID KEY = new UUID(0, 45);
    static final ExternalNbtView<CompoundTag> VIEW = new ExternalNbtView<>(ID, (t, r) -> t);
    private CbiInterlockingBlockEntity cabinet;
    private InteractionHand hand;
    private UUID disk;
    private List<String> listed = List.of();
    private VolumeFile preview;
    private byte[] previewBytes;

    CbiPlanMenu(Player p) {
        if (p.level().isClientSide) VIEW.clear();
    }

    public static void open(ServerPlayer p, CbiInterlockingBlockEntity cabinet, InteractionHand hand) {
        var menu = new CbiPlanMenu(p);
        menu.cabinet = cabinet;
        menu.hand = hand;
        menu.disk = UsbDrives.identity(p.getItemInHand(hand));
        p.openMenu(
                new net.minecraft.world.SimpleMenuProvider(
                        (i, inv, pl) ->
                                new ModularUIContainerMenu(
                                        com.lowdragmc.lowdraglib2.gui.factory.LDMenuTypes.PLAYER_UI
                                                .get(),
                                        i,
                                        inv,
                                        menu),
                        Component.literal("装载 CBI 联锁计划")),
                buf -> buf.writeResourceLocation(ID));
    }

    @Override
    public boolean isStillValid(Player p) {
        if (p.level().isClientSide()) return p.isAlive();
        return cabinet != null && !cabinet.isRemoved() && p.isAlive() && !p.isSpectator()
                && cabinet.getLevel() == p.level() && p.canInteractWithBlock(cabinet.getBlockPos(), 1)
                && p.level().getBlockEntity(cabinet.getBlockPos()) == cabinet
                && disk.equals(UsbDrives.existingIdentity(p.getItemInHand(hand)));
    }

    @Override
    public ModularUI createUI(Player p) {
        return cn.kycraft.kuayue.spi.ui.ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
    }

    record Action(int menu, String key) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(ID);

        public Type<Action> type() {
            return TYPE;
        }
    }

    static void request(Player p, String key) {
        PacketDistributor.sendToServer(new Action(p.containerMenu.containerId, key));
    }

    static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("1")
                .playToServer(
                        Action.TYPE,
                        StreamCodec.of(
                                (b, r) -> {
                                    b.writeVarInt(r.menu);
                                    b.writeUtf(r.key, VolumeFile.MAX_TOKEN);
                                },
                                b -> new Action(b.readVarInt(), b.readUtf(VolumeFile.MAX_TOKEN))),
                        (r, c) ->
                                c.enqueueWork(
                                        () -> {
                                            if (c.player() instanceof ServerPlayer p
                                                    && p.containerMenu
                                                            instanceof ModularUIContainerMenu m
                                                    && m.containerId == r.menu
                                                    && m.uiHolder instanceof CbiPlanMenu h
                                                    && h.isStillValid(p)) h.handle(p, r);
                                        }));
    }

    private void handle(ServerPlayer player, Action action) {
        var reply = new CompoundTag();
        try {
            var volume = UsbDrives.open(player.server, player.getItemInHand(hand));
            if (action.key.isEmpty()) {
                preview = null;
                listed = VolumeFile.index(volume, true, CbiPlanCodec.FILE_EXTENSION);
                var entries = new ListTag();
                for (String name : listed) entries.add(StringTag.valueOf(name));
                reply.put("Files", entries);
            } else if (action.key.equals("install")) {
                if (preview == null) throw new IllegalArgumentException("请先选择计划");
                var current = preview.require(volume, CbiPlanCodec.FILE_EXTENSION).read(preview.path());
                if (!Arrays.equals(current, previewBytes))
                    throw new IllegalArgumentException("计划文件已变更，请重新选择");
                var message = cabinet.installPlan(CbiPlanCodec.decodeBytes(current), preview.path());
                player.closeContainer();
                player.displayClientMessage(Component.literal(message), false);
                return;
            } else {
                if (!listed.contains(action.key)) throw new IllegalArgumentException("请从 U 盘选择计划");
                var chosen = VolumeFile.parse(action.key);
                var bytes = chosen.require(volume, CbiPlanCodec.FILE_EXTENSION).read(chosen.path());
                var plan = CbiPlanCodec.decodeBytes(bytes);
                preview = chosen;
                previewBytes = bytes;
                reply.putString("Preview", chosen.label() + "  " + plan.stationName()
                        + "  进路 " + plan.table().routes().size() + " 条");
            }
        } catch (IOException | RuntimeException ex) {
            preview = null;
            reply.putString("Error", "装载失败 " + Objects.toString(ex.getMessage(), "计划文件无效"));
        }
        VIEW.send(player, action.menu, KEY, reply);
    }
}
