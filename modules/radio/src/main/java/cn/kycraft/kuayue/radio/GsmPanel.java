package cn.kycraft.kuayue.radio;

import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.storage.DeviceLinks;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

/**
 * Server-owned interaction with one exchange or terminal. Every edit rechecks the physical block.
 */
final class GsmPanel {
    private GsmPanel() {}

    private record Session(
            UUID token, ResourceLocation dimension, BlockPos pos, boolean manager, String device) {}

    private static final Map<ServerPlayer, Session> sessions = new WeakHashMap<>();
    static final ModuleService<Consumer<View>> receive =
            new ModuleService<>("GSM-R 设备面板");

    record View(
            UUID token,
            boolean manager,
            String status,
            String hint,
            int selected,
            List<GsmNetwork.Channel> channels)
            implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ResourceLocation.parse("kuayue:gsmr_panel"));

        public Type<View> type() {
            return TYPE;
        }
    }

    enum Action {
        REFRESH,
        CREATE,
        DELETE,
        TUNE
    }

    record Edit(UUID token, Action action, int id, String name) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>(ResourceLocation.parse("kuayue:gsmr_select"));

        public Type<Edit> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(
                View.TYPE,
                StreamCodec.of(
                        (b, v) -> {
                            b.writeUUID(v.token);
                            b.writeBoolean(v.manager);
                            b.writeUtf(v.status);
                            b.writeUtf(v.hint);
                            b.writeVarInt(v.selected);
                            b.writeVarInt(v.channels.size());
                            for (var ch : v.channels) {
                                b.writeVarInt(ch.id());
                                b.writeUtf(ch.name(), GsmNetwork.NAME_LIMIT);
                            }
                        },
                        b -> {
                            var token = b.readUUID();
                            boolean manager = b.readBoolean();
                            String status = b.readUtf(), hint = b.readUtf();
                            int selected = b.readVarInt(), count = b.readVarInt();
                            if (count < 0 || count > 256)
                                throw new IllegalArgumentException("频道数量异常");
                            var channels = new ArrayList<GsmNetwork.Channel>();
                            for (int i = 0; i < count; i++)
                                channels.add(
                                        new GsmNetwork.Channel(
                                                b.readVarInt(), b.readUtf(GsmNetwork.NAME_LIMIT)));
                            return new View(token, manager, status, hint, selected, channels);
                        }),
                (v, c) -> c.enqueueWork(() -> receive.require().accept(v)));
        registrar.playToServer(
                Edit.TYPE,
                StreamCodec.of(
                        (b, e) -> {
                            b.writeUUID(e.token);
                            b.writeEnum(e.action);
                            b.writeVarInt(e.id);
                            b.writeUtf(e.name, GsmNetwork.NAME_LIMIT);
                        },
                        b ->
                                new Edit(
                                        b.readUUID(),
                                        b.readEnum(Action.class),
                                        b.readVarInt(),
                                        b.readUtf(GsmNetwork.NAME_LIMIT))),
                (e, c) ->
                        c.enqueueWork(
                                () -> {
                                    if (c.player() instanceof ServerPlayer p) apply(p, e);
                                }));
    }

    static void open(ServerPlayer p, BlockPos pos) {
        var l = p.serverLevel();
        boolean manager = GsmEquipment.exchange(l.getBlockState(pos));
        String device = "";
        if (!manager) {
            if (!(l.getBlockEntity(pos) instanceof GsmEquipment.Terminal t)) return;
            var port = t.port();
            if (port == null) {
                p.displayClientMessage(Component.literal("该终端标识已在别处在线，无法接入"), true);
                return;
            }
            device = port.number();
        }
        var s =
                new Session(
                        UUID.randomUUID(),
                        l.dimension().location(),
                        pos.immutable(),
                        manager,
                        device);
        sessions.put(p, s);
        apply(p, new Edit(s.token, Action.REFRESH, 0, ""));
    }

    private static void apply(ServerPlayer p, Edit cmd) {
        var s = sessions.get(p);
        var l = p.serverLevel();
        if (s == null
                || !s.token.equals(cmd.token)
                || !s.dimension.equals(l.dimension().location())
                || !p.isAlive()
                || !p.canInteractWithBlock(s.pos, 0)
                || !l.hasChunkAt(s.pos)
                || !l.mayInteract(p, s.pos)) return;
        var net = GsmNetwork.get(l);
        var terminal = l.getBlockEntity(s.pos) instanceof GsmEquipment.Terminal t ? t : null;
        var port = terminal == null ? null : terminal.port();
        if (s.manager
                ? !GsmEquipment.exchange(l.getBlockState(s.pos))
                : port == null || !port.number().equals(s.device)) return;
        String hint = "";
        try {
            if (cmd.action != Action.REFRESH && (p.isSpectator() || !p.mayBuild()))
                throw new IllegalArgumentException(
                        p.isSpectator() ? "旁观者只能查看设备" : "当前游戏模式只能查看设备");
            if (s.manager && cmd.action == Action.CREATE)
                hint = "已创建 " + net.create(cmd.name).name();
            if (s.manager && cmd.action == Action.DELETE) {
                net.delete(cmd.id);
                hint = "已删除频道";
            }
            if (!s.manager && cmd.action == Action.TUNE)
                hint = terminal.tune(cmd.id) ? "已选择 " + port.channelName() : "该频道不可用";
        } catch (IllegalArgumentException e) {
            hint = e.getMessage();
        }
        String status =
                s.manager
                        ? "简单模式  ·  交换机 " + net.exchangeCount() + " 台  ·  全路覆盖"
                        : "G"
                                + port.number()
                                + "  ·  "
                                + (!port.channelExists()
                                        ? "频道已删除"
                                        : port.available() ? "已入网" : "无覆盖")
                                + "  ·  电脑 "
                                + DeviceLinks.connectedPositions(l, s.pos, terminal).size()
                                + " 台";
        PacketDistributor.sendToPlayer(
                p,
                new View(
                        s.token,
                        s.manager,
                        status,
                        hint,
                        s.manager ? 0 : port.channel(),
                        s.manager ? net.channels() : port.discover()));
    }
}
