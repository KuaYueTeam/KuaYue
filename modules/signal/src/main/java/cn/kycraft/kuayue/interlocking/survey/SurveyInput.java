package cn.kycraft.kuayue.interlocking.survey;

import com.simibubi.create.content.trains.track.BezierTrackPointLocation;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record SurveyInput(Op op, UUID document, BlockPos pos, BezierTrackPointLocation curve,
        int step, String value, long token) implements CustomPacketPayload {
    public enum Op { CYCLE, USE, ANSWER, DISMISS, REFRESH, CONTEXT, SELECT_TOOL, SELECT_ACTION, EXECUTE_ACTION }
    private static final Type<SurveyInput> TYPE = new Type<>(ResourceLocation.parse("kuayue:survey_input"));
    @Override public Type<SurveyInput> type() { return TYPE; }
    public static void register(RegisterPayloadHandlersEvent event) {
        StreamCodec<RegistryFriendlyByteBuf, SurveyInput> codec = StreamCodec.of((b,m) -> {
            b.writeEnum(m.op); b.writeNullable(m.document, (buf,id) -> buf.writeUUID(id));
            b.writeNullable(m.pos, (buf,p) -> buf.writeBlockPos(p));
            b.writeNullable(m.curve, BezierTrackPointLocation.STREAM_CODEC);
            b.writeByte(m.step); b.writeUtf(m.value, 256); b.writeLong(m.token);
        }, b -> new SurveyInput(b.readEnum(Op.class), b.readNullable(RegistryFriendlyByteBuf::readUUID),
                b.readNullable(RegistryFriendlyByteBuf::readBlockPos), b.readNullable(BezierTrackPointLocation.STREAM_CODEC),
                b.readByte(), b.readUtf(256), b.readLong()));
        var registrar = event.registrar("2");
        SurveyToolState.register(registrar);
        registrar.playToServer(TYPE, codec, (m,c) -> {
            if (!(c.player() instanceof ServerPlayer p) || p.containerMenu != p.inventoryMenu) return;
            var item = p.getMainHandItem();
            if (!SurveyPaper.isSheet(item) || !SurveyPaper.available(p,item)) return;
            var sheetId = PaperArchive.id(item);
            if (m.document != null && !m.document.equals(sheetId)) return;
            // Only first use can initialize a blank sheet. Its step carries the pending tool.
            if (sheetId == null && (m.op != Op.USE || m.step < 0 || m.step >= SurveyToolState.Tool.values().length)) return;
            var session = StockSurvey.get(p);
            if (sheetId == null) session.selectTool(m.step);
            switch (m.op) {
                case SELECT_TOOL -> session.selectTool(m.step);
                case SELECT_ACTION -> session.selectAction(m.step, false, p);
                case EXECUTE_ACTION -> session.selectAction(m.step, true, p);
                case CONTEXT -> session.context(p);
                case REFRESH -> session.refresh();
                case CYCLE -> session.cycle(m.step);
                case USE -> SurveyPaper.apply(p, m.pos, m.curve);
                case ANSWER, DISMISS -> session.answer(p, m.op == Op.DISMISS ? "dismiss" : "answer", m.value, m.token);
            }
            StockSurvey.sync(p);
        });
    }
}
