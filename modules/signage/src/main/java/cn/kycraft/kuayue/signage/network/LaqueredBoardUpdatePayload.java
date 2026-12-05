package cn.kycraft.kuayue.signage.network;

import cn.kycraft.kuayue.signage.handler.SignagePanelHandler;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import cn.kycraft.kuayue.spi.signage.HostSnapshot;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageSpi;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-to-server payload committing an edited {@link SignageDocument} onto any resolved
 * {@link cn.kycraft.kuayue.spi.signage.SignageHost}.
 */
public record LaqueredBoardUpdatePayload(
        BlockPos pos,
        ResourceLocation typeId,
        long expectedRevision,
        CompoundTag data
) implements CustomPacketPayload {

    public static final StreamCodec<FriendlyByteBuf, LaqueredBoardUpdatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    LaqueredBoardUpdatePayload::pos,
                    ResourceLocation.STREAM_CODEC,
                    LaqueredBoardUpdatePayload::typeId,
                    ByteBufCodecs.VAR_LONG,
                    LaqueredBoardUpdatePayload::expectedRevision,
                    ByteBufCodecs.COMPOUND_TAG,
                    LaqueredBoardUpdatePayload::data,
                    LaqueredBoardUpdatePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return SignageRegistries.LAQUERED_BOARD_UPDATE_PAYLOAD.getEntry();
    }

    public static void handleOnServer(LaqueredBoardUpdatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (!SignagePanelHandler.isValidData(payload.typeId(), payload.data())) {
                return;
            }
            BlockState state = player.serverLevel().getBlockState(payload.pos());
            SignageSpi.resolveHost(player.serverLevel(), payload.pos(), state).ifPresent(host ->
                    host.commit(
                            player,
                            new HostSnapshot(null, payload.expectedRevision()),
                            new SignageDocument(payload.typeId(), payload.data())
                    )
            );
        });
    }
}
