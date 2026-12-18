package cn.kycraft.kuayue.overhead_line.network;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import com.simibubi.create.AllItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public final class OverheadSupportEditService {
    private OverheadSupportEditService() {}
    private static boolean canEdit(ServerPlayer player, BlockPos pos) {
        return player.isAlive() && !player.isSpectator() && player.mayBuild()
                && player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64
                && player.serverLevel().hasChunkAt(pos) && player.serverLevel().mayInteract(player, pos)
                && (AllItems.WRENCH.isIn(player.getMainHandItem()) || AllItems.WRENCH.isIn(player.getOffhandItem()));
    }
    public static void open(ServerPlayer player, BlockPos pos) {
        if (!canEdit(player, pos) || player.isShiftKeyDown()
                || !(player.serverLevel().getBlockEntity(pos) instanceof OverheadModelBlockEntity entity)) return;
        var type = OverheadSupportType.find(entity.getBlockState());
        if (type == null || !type.blockId().equals(BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()))) return;
        PacketDistributor.sendToPlayer(player, new OverheadSupportEditNetwork.Open(pos, player.level().dimension().location(),
                type.blockId(), entity.supportAdjustment(), entity.getBlockState()));
    }
    public static void apply(ServerPlayer player, OverheadSupportEditNetwork.Apply request) {
        String error;
        try { error = validate(player, request); }
        catch (IllegalArgumentException | IllegalStateException invalid) { error = "invalid_parameters"; }
        if (error == null) {
            var entity = (OverheadModelBlockEntity) player.serverLevel().getBlockEntity(request.pos());
            entity.applySupportAdjustment(request.adjustment());
        }
        PacketDistributor.sendToPlayer(player, new OverheadSupportEditNetwork.Result(request.requestId(), error == null,
                error == null ? "applied" : error));
    }
    private static String validate(ServerPlayer player, OverheadSupportEditNetwork.Apply request) {
        if (!request.dimension().equals(player.level().dimension().location()) || !canEdit(player, request.pos())) return "permission";
        if (!(player.serverLevel().getBlockEntity(request.pos()) instanceof OverheadModelBlockEntity entity)
                || !entity.getBlockState().equals(request.state())) return "changed";
        var type = OverheadSupportType.find(entity.getBlockState());
        if (type == null || !type.blockId().equals(BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()))
                || !type.accepts(request.variant(), request.adjustment())) return "invalid_parameters";
        var support = (ModelledOverheadSupportBlock) entity.getBlockState().getBlock();
        var data = OverheadLineSavedData.STORAGE.get(player.level().dimension());
        if (!data.isReadable()) return "wire_unavailable";
        for (var link : data.connections(player.level().dimension())
                .filter(link -> link.from().blockPos().equals(request.pos()) || link.to().blockPos().equals(request.pos())).toList()) {
            var endpoint = link.from().blockPos().equals(request.pos()) ? link.from() : link.to();
            var main = support.resolveEditedAnchor(request.pos(), entity.getBlockState(), endpoint.bone(), request.adjustment());
            if (main.isEmpty()) return "wire_anchor";
            if (endpoint.contactBone() != null) {
                var contact = support.resolveEditedAnchor(request.pos(), entity.getBlockState(), endpoint.contactBone(), request.adjustment());
                if (contact.isEmpty() || contact.get().distanceToSqr(main.get()) < 1e-8) return "wire_anchor";
            }
        }
        return null;
    }
}
