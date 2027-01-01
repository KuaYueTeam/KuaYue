package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.spi.ModuleService;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.*;

/** Held drawing status and the server-issued editor session token. */
record SurveyToolState(
        UUID document,
        Tool tool,
        Action action,
        boolean editing,
        String title,
        String message,
        long dialogId,
        String dialog,
        String value)
        implements CustomPacketPayload {
    // Keep v3 enum ordinals stable for existing connections.
    enum Tool { VIEW, STOCK, MAINLINE, MILEAGE, APPEND }
    enum Action { SELECT, UNDO, FINISH, CANCEL }

    static final String APPEND_AVAILABLE = "append";

    boolean canAppend() {
        return !editing && dialog.isEmpty() && tool == Tool.VIEW && APPEND_AVAILABLE.equals(value);
    }

    private static final ModuleService<java.util.function.Consumer<SurveyToolState>>
            clientReceiver = new ModuleService<>("测绘仪读数");

    static void setClientReceiver(java.util.function.Consumer<SurveyToolState> receiver) {
        clientReceiver.bind(receiver);
    }

    static final Type<SurveyToolState> TYPE =
            new Type<>(ResourceLocation.parse("kuayue:survey_tools"));

    public Type<SurveyToolState> type() {
        return TYPE;
    }

    static void register(PayloadRegistrar registrar) {
        StreamCodec<RegistryFriendlyByteBuf, SurveyToolState> codec =
                StreamCodec.of(
                        (b, m) -> {
                            b.writeUUID(m.document);
                            b.writeEnum(m.tool);
                            b.writeEnum(m.action);
                            b.writeBoolean(m.editing);
                            b.writeUtf(m.title);
                            b.writeUtf(m.message);
                            b.writeLong(m.dialogId);
                            b.writeUtf(m.dialog);
                            b.writeUtf(m.value);
                        },
                        b ->
                                new SurveyToolState(
                                        b.readUUID(),
                                        b.readEnum(Tool.class),
                                        b.readEnum(Action.class),
                                        b.readBoolean(),
                                        b.readUtf(),
                                        b.readUtf(),
                                        b.readLong(),
                                        b.readUtf(),
                                        b.readUtf()));
        registrar.playToClient(TYPE, codec, (m, c) -> clientReceiver.require().accept(m));
    }

    void send(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, this);
    }
}
