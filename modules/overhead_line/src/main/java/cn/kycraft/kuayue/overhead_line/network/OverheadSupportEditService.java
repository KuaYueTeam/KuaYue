package cn.kycraft.kuayue.overhead_line.network;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator.Replacement;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineSync;
import com.simibubi.create.AllItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

public final class OverheadSupportEditService {
    private OverheadSupportEditService() {}

    private record Prepared(String error, OverheadModelBlockEntity entity, List<Replacement> replacements) {
        static Prepared rejected(String error) {
            return new Prepared(error, null, List.of());
        }

        boolean failed() {
            return error != null;
        }
    }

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
                type.blockId(), entity.supportAdjustments(), entity.getBlockState(), entity.supportRevision()));
    }
    public static void apply(ServerPlayer player, OverheadSupportEditNetwork.Apply request) {
        Prepared prepared;
        try { prepared = validate(player, request); }
        catch (IllegalArgumentException | IllegalStateException invalid) { prepared = Prepared.rejected("invalid_parameters"); }
        String error = prepared.error();
        if (!prepared.failed()) {
            var level = player.serverLevel();
            var previous = prepared.entity().supportAdjustments();
            prepared.entity().applySupportAdjustments(request.adjustments());
            if (!OverheadLineSync.replaceAll(level, prepared.replacements())) {
                // Restore the committed BE snapshot atomically if the wire batch cannot be stored.
                if (!previous.equals(prepared.entity().supportAdjustments()))
                    prepared.entity().applySupportAdjustments(previous);
                error = "wire_unavailable";
            }
        }
        PacketDistributor.sendToPlayer(player, new OverheadSupportEditNetwork.Result(request.requestId(), error == null,
                error == null ? "applied" : error));
    }
    static boolean revisionCurrent(long openedRevision, long currentRevision) {
        return openedRevision == currentRevision;
    }
    private static Prepared validate(ServerPlayer player, OverheadSupportEditNetwork.Apply request) {
        if (!request.dimension().equals(player.level().dimension().location()) || !canEdit(player, request.pos()))
            return Prepared.rejected("permission");
        if (!(player.serverLevel().getBlockEntity(request.pos()) instanceof OverheadModelBlockEntity entity)
                || !entity.getBlockState().equals(request.state())
                || !revisionCurrent(request.revision(), entity.supportRevision()))
            return Prepared.rejected("changed");
        var type = OverheadSupportType.find(entity.getBlockState());
        if (type == null || !type.blockId().equals(BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()))
                || !type.accepts(request.variant(), request.adjustments())) return Prepared.rejected("invalid_parameters");
        var support = (ModelledOverheadSupportBlock) entity.getBlockState().getBlock();
        var level = player.serverLevel();
        var data = OverheadLineSavedData.STORAGE.get(level.dimension());
        if (!data.isReadable()) return Prepared.rejected("wire_unavailable");
        var links = data.connections(level.dimension())
                .filter(link -> link.from().blockPos().equals(request.pos()) || link.to().blockPos().equals(request.pos()))
                .toList();
        OverheadLineRecalculator.Resolver current = endpoint -> OverheadLineAnchors.resolveServer(level, endpoint);
        var outcome = OverheadLineRecalculator.recalculate(links, request.pos(),
                endpoint -> OverheadLineAnchors.resolveEdited(support, request.pos(), entity.getBlockState(),
                        endpoint, request.adjustments()),
                current, current);
        if (outcome.failed()) return Prepared.rejected(outcome.error());
        return new Prepared(null, entity, outcome.replacements());
    }
}
