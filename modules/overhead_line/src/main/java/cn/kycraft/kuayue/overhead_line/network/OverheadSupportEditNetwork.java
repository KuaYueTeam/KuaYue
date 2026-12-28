package cn.kycraft.kuayue.overhead_line.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustments;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.UUID;
import java.util.function.Consumer;

/** Open, one explicit Apply, and its result. No editing session or incremental state messages. */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class OverheadSupportEditNetwork {
    private static Consumer<Open> openClient = ignored -> {};
    private static Consumer<Result> resultClient = ignored -> {};
    private OverheadSupportEditNetwork() {}
    public static void setClientHandlers(Consumer<Open> open, Consumer<Result> result) {
        openClient = open; resultClient = result;
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("3") // v3 adds the support revision guard for concurrent editors.
                .playToClient(Open.TYPE, Open.CODEC, (data, context) -> context.enqueueWork(() -> openClient.accept(data)))
                .playToClient(Result.TYPE, Result.CODEC, (data, context) -> context.enqueueWork(() -> resultClient.accept(data)))
                .playToServer(Apply.TYPE, Apply.CODEC, (data, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) OverheadSupportEditService.apply(player, data);
                }));
    }
    public record Open(BlockPos pos, ResourceLocation dimension, ResourceLocation variant,
                       OverheadSupportAdjustments adjustments, BlockState state,
                       long revision) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(id("support_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = new StreamCodec<>() {
            public Open decode(RegistryFriendlyByteBuf b) {
                return new Open(b.readBlockPos(), b.readResourceLocation(), b.readResourceLocation(),
                        readSet(b), Block.stateById(b.readVarInt()), b.readLong());
            }
            public void encode(RegistryFriendlyByteBuf b, Open v) {
                b.writeBlockPos(v.pos); b.writeResourceLocation(v.dimension); b.writeResourceLocation(v.variant);
                writeSet(b, v.adjustments); b.writeVarInt(Block.getId(v.state)); b.writeLong(v.revision);
            }
        };
        public Type<Open> type() { return TYPE; }
    }
    public record Apply(BlockPos pos, ResourceLocation dimension, ResourceLocation variant,
                        OverheadSupportAdjustments adjustments, BlockState state,
                        long revision, UUID requestId) implements CustomPacketPayload {
        public static final Type<Apply> TYPE = new Type<>(id("support_apply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Apply> CODEC = new StreamCodec<>() {
            public Apply decode(RegistryFriendlyByteBuf b) {
                return new Apply(b.readBlockPos(), b.readResourceLocation(), b.readResourceLocation(),
                        readSet(b), Block.stateById(b.readVarInt()), b.readLong(), b.readUUID());
            }
            public void encode(RegistryFriendlyByteBuf b, Apply v) {
                b.writeBlockPos(v.pos); b.writeResourceLocation(v.dimension); b.writeResourceLocation(v.variant);
                writeSet(b, v.adjustments); b.writeVarInt(Block.getId(v.state)); b.writeLong(v.revision);
                b.writeUUID(v.requestId);
            }
        };
        public Type<Apply> type() { return TYPE; }
    }
    public record Result(UUID requestId, boolean accepted, String message) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(id("support_result"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Result> CODEC = new StreamCodec<>() {
            public Result decode(RegistryFriendlyByteBuf b) { return new Result(b.readUUID(), b.readBoolean(), b.readUtf(256)); }
            public void encode(RegistryFriendlyByteBuf b, Result v) { b.writeUUID(v.requestId); b.writeBoolean(v.accepted); b.writeUtf(v.message, 256); }
        };
        public Type<Result> type() { return TYPE; }
    }
    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, name); }
    private static OverheadSupportAdjustments readSet(RegistryFriendlyByteBuf b) {
        return new OverheadSupportAdjustments(read(b), read(b));
    }
    private static OverheadSupportAdjustment read(RegistryFriendlyByteBuf b) {
        var values = new float[8];
        for (int i = 0; i < 8; i++) values[i] = b.readFloat();
        return OverheadSupportAdjustment.of(values);
    }
    private static void writeSet(RegistryFriendlyByteBuf b, OverheadSupportAdjustments value) {
        write(b, value.arm0());
        write(b, value.arm1());
    }
    private static void write(RegistryFriendlyByteBuf b, OverheadSupportAdjustment value) {
        for (float v : value.values()) b.writeFloat(v);
    }
}
