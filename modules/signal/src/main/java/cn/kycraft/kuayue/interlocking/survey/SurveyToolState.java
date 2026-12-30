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

/** Server-owned tool selection; it is independent of the saved geometry preview. */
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
    enum Tool {
        VIEW("查看图纸"),
        STOCK("股道"),
        MAINLINE("定正线"),
        MILEAGE("里程标定"),
        APPEND("扩展范围");
        final String title;

        Tool(String title) {
            this.title = title;
        }
    }

    static List<Tool> tools() {
        return List.of(Tool.VIEW, Tool.STOCK, Tool.MAINLINE, Tool.MILEAGE);
    }

    enum Action {
        SELECT("选取轨道"),
        UNDO("撤销一步"),
        FINISH("完成"),
        CANCEL("取消");
        final String title;

        Action(String title) {
            this.title = title;
        }
    }

    static List<Action> actions(Tool tool) {
        return tool == Tool.APPEND
                ? List.of(Action.FINISH, Action.CANCEL)
                : List.of(Action.values());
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
