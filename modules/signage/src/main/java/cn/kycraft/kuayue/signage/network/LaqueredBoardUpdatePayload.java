package cn.kycraft.kuayue.signage.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client-to-server payload saving edited laquered board data onto an {@link EditablePanelBlockEntity}.
 */
public record LaqueredBoardUpdatePayload(BlockPos pos, CompoundTag data) implements CustomPacketPayload {

    public static final Type<LaqueredBoardUpdatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "laquered_board_update"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LaqueredBoardUpdatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    LaqueredBoardUpdatePayload::pos,
                    ByteBufCodecs.COMPOUND_TAG,
                    LaqueredBoardUpdatePayload::data,
                    LaqueredBoardUpdatePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, LaqueredBoardUpdatePayload::handleOnServer);
    }

    private static void handleOnServer(LaqueredBoardUpdatePayload payload, IPayloadContext context) {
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
