package cn.kycraft.kuayue.interlocking.signal.line;

import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.interlocking.survey.SurveyRails.Terminal;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

/** Only the row opened at the box can be edited. The client never supplies a location or row ID. */
public final class TerminalLabels {
    private TerminalLabels() {}

    private record Edit(UUID token, TerminalLines.Row row, Terminal snapshot, long revision) {}
    private static final Map<ServerPlayer, Edit> edits = new WeakHashMap<>();
    static final ModuleService<Consumer<View>> receive =
            new ModuleService<>("端子铭牌");

    record View(UUID token, String location, String name) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ResourceLocation.parse("kuayue:terminal_label"));
        @Override public Type<View> type() { return TYPE; }
    }

    record Save(UUID token, String name) implements CustomPacketPayload {
        static final Type<Save> TYPE = new Type<>(ResourceLocation.parse("kuayue:terminal_label_save"));
        @Override public Type<Save> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        StreamCodec<RegistryFriendlyByteBuf, View> view = StreamCodec.of((b, m) -> {
            b.writeUUID(m.token);
            b.writeUtf(m.location);
            b.writeUtf(m.name, Terminal.NAME_LIMIT);
        }, b -> new View(b.readUUID(), b.readUtf(), b.readUtf(Terminal.NAME_LIMIT)));
        StreamCodec<RegistryFriendlyByteBuf, Save> save = StreamCodec.of((b, m) -> {
            b.writeUUID(m.token);
            b.writeUtf(m.name, Terminal.NAME_LIMIT);
        }, b -> new Save(b.readUUID(), b.readUtf(Terminal.NAME_LIMIT)));
        registrar.playToClient(View.TYPE, view, (m, c) -> receive.require().accept(m));
        registrar.playToServer(Save.TYPE, save, (m, c) -> {
            if (c.player() instanceof ServerPlayer p) {
                boolean saved = apply(p, m);
                p.displayClientMessage(Component.literal(saved
                        ? "已更新本排方向名称，重新测绘后带入图纸"
                        : "端子排已变动或无法操作，请重新打开"), false);
            }
        });
    }

    static void open(ServerPlayer player, TerminalLines.Row row) {
        var edit = new Edit(UUID.randomUUID(), row, row.terminal(), row.change());
        edits.put(player, edit);
        PacketDistributor.sendToPlayer(player, new View(edit.token, row.location(), edit.snapshot.directionName()));
    }

    private static boolean apply(ServerPlayer p, Save save) {
        var edit = edits.get(p);
        if (edit == null || !edit.token.equals(save.token)) return false;
        edits.remove(p);
        var level = p.serverLevel();
        var pos = edit.row.box;
        return p.isAlive() && p.mayBuild() && p.getMainHandItem().isEmpty()
                && p.canInteractWithBlock(pos, 0) && level.hasChunkAt(pos) && level.mayInteract(p, pos)
                && level.getBlockState(pos).getBlock() instanceof TerminalBox
                && edit.revision == edit.row.change() && edit.snapshot.equals(edit.row.terminal())
                && save.name.chars().noneMatch(Character::isISOControl)
                && TerminalLines.get(level).rename(edit.row, save.name);
    }
}
