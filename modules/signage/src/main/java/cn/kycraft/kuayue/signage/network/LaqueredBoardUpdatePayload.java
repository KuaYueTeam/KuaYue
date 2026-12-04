package cn.kycraft.kuayue.signage.network;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-to-server payload saving edited laquered board data onto an {@link EditablePanelBlockEntity}.
 * Registered via KasugaLibNext {@link lib.kasuga.registration.minecraft.payload.PayloadReg}.
 */
public record LaqueredBoardUpdatePayload(BlockPos pos, CompoundTag data) implements CustomPacketPayload {

    public static final StreamCodec<FriendlyByteBuf, LaqueredBoardUpdatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    LaqueredBoardUpdatePayload::pos,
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
            if (!LaqueredBoardData.isValidTag(payload.data())) {
                return;
            }
            if (player.distanceToSqr(
                    payload.pos().getX() + 0.5,
                    payload.pos().getY() + 0.5,
                    payload.pos().getZ() + 0.5
            ) > 64.0) {
                return;
            }
            BlockEntity be = player.serverLevel().getBlockEntity(payload.pos());
            if (be instanceof EditablePanelBlockEntity editable
                    && editable.getEditType() == TrainPanelProperties.EditType.LAQUERED) {
                editable.setPanelData(payload.data());
            }
        });
    }
}
