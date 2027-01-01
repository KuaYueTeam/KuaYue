package cn.kycraft.kuayue.interlocking.survey;

import com.simibubi.create.content.trains.track.BezierTrackPointLocation;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.UUID;

public record SurveyInput(
        Op op,
        UUID document,
        BlockPos pos,
        BezierTrackPointLocation curve,
        int step,
        String value,
        long token)
        implements CustomPacketPayload {
    // USE carries the current rail hit and capture intent together. Never persist an Alt selection.
    static final int APPEND = 1;

    public enum Op {
        // Preserve the v3 wire ordinals. Retired field controls are ignored.
        CYCLE,
        USE,
        ANSWER,
        DISMISS,
        REFRESH,
        OPEN,
        EDIT
    }

    private static final Type<SurveyInput> TYPE =
            new Type<>(ResourceLocation.parse("kuayue:survey_input"));

    @Override
    public Type<SurveyInput> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        StreamCodec<RegistryFriendlyByteBuf, SurveyInput> codec =
                StreamCodec.of(
                        (b, m) -> {
                            b.writeEnum(m.op);
                            b.writeNullable(m.document, (buf, id) -> buf.writeUUID(id));
                            b.writeNullable(m.pos, (buf, p) -> buf.writeBlockPos(p));
                            b.writeNullable(m.curve, BezierTrackPointLocation.STREAM_CODEC);
                            b.writeByte(m.step);
                            b.writeUtf(m.value, 4096);
                            b.writeLong(m.token);
                        },
                        b ->
                                new SurveyInput(
                                        b.readEnum(Op.class),
                                        b.readNullable(RegistryFriendlyByteBuf::readUUID),
                                        b.readNullable(RegistryFriendlyByteBuf::readBlockPos),
                                        b.readNullable(BezierTrackPointLocation.STREAM_CODEC),
                                        b.readByte(),
                                        b.readUtf(4096),
                                        b.readLong()));
        var registrar = event.registrar("3");
        SurveyToolState.register(registrar);
        registrar.playToServer(
                TYPE,
                codec,
                (m, c) -> {
                    if (!(c.player() instanceof ServerPlayer p)
                            || p.containerMenu != p.inventoryMenu) return;
                    var item = p.getMainHandItem();
                    if (!SurveyPaper.isSheet(item) || !SurveyPaper.available(p, item)) return;
                    var sheetId = PaperArchive.id(item);
                    if (!java.util.Objects.equals(m.document, sheetId)) return;
                    if (sheetId == null && m.op != Op.USE) return;
                    var session = StockSurvey.get(p);
                    if (session.editor && m.op != Op.EDIT && m.op != Op.REFRESH) return;
                    if (PaperArchive.get(item).sheet.sealed
                            && m.op != Op.OPEN
                            && m.op != Op.EDIT
                            && m.op != Op.REFRESH
                            && m.op != Op.USE) return;
                    switch (m.op) {
                        case OPEN -> {
                            var data = PaperArchive.get(item);
                            if (data.sheet.map == null) session.report("空白图纸 · 右键钢轨开始测绘");
                            else {
                                if (!session.hasAddition()) session.update(data);
                                session.openEditor(null);
                            }
                        }
                        case EDIT -> SurveyEditorActions.handle(p, session, m.value, m.token);
                        case REFRESH -> session.refresh();
                        case USE -> SurveyPaper.apply(p, m.pos, m.curve, m.step == APPEND);
                        case CYCLE, ANSWER, DISMISS -> { return; }
                    }
                    StockSurvey.sync(p);
                });
    }
}
