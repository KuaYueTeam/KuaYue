package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.EndWeight;
import cn.kycraft.kuayue.overhead_line.block.support.WeightCell;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.wire.Allwires;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineSync;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import cn.kycraft.kuayue.overhead_line.wire.WireCompatibility;
import cn.kycraft.kuayue.overhead_line.wire.WirePlacementPreview;
import cn.kycraft.kuayue.overhead_line.wire.WirePreviewNetwork;
import net.createmod.catnip.render.DefaultSuperRenderTypeBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

/** World-space glue-box hints for the anchor the held wire item will connect on this click. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class WirePlacementBoxRenderer {
    public static final int GREEN_COLOR = GlueBoxOutline.EDITOR_COLOR;
    public static final int RED_COLOR = 0xE05252;
    public static final int YELLOW_COLOR = 0xF4C542;

    private WirePlacementBoxRenderer() {}

    public static int packedColor(WirePlacementPreview.Color color) {
        return switch (color) {
            case GREEN -> GREEN_COLOR;
            case RED -> RED_COLOR;
            case YELLOW -> YELLOW_COLOR;
        };
    }

    private record HeldWire(Allwires item, ItemStack stack) {
        OverheadLineWireKind kind() { return item.kind(); }
        boolean usable() { return item.acceptsItem(stack); }
        boolean straight() { return item.isStraight(stack); }
    }

    private static HeldWire heldWire(Player player) {
        for (var hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof Allwires wire) return new HeldWire(wire, stack);
        }
        return null;
    }

    private static boolean isEndWeight(net.minecraft.world.level.block.state.BlockState state) {
        return state.getBlock() instanceof ModelledOverheadSupportBlock support
                && EndWeight.MODEL.equals(support.model().getPath());
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        var level = minecraft.level;
        if (player == null || level == null) return;
        var held = heldWire(player);
        if (held == null || !held.usable()) return;

        double partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 eye = player.getEyePosition((float) partialTick);
        BlockPos aimedPos = null;
        boolean aimedCompatible = false;
        List<cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint> aimedCandidates = List.of();
        boolean aimedExclusive = false;
        if (minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && eye.distanceTo(hit.getLocation()) <= player.blockInteractionRange() + 1.0e-6
                && level.hasChunkAt(hit.getBlockPos())) {
            var hitPos = hit.getBlockPos();
            var state = level.getBlockState(hitPos);
            if (state.getBlock() instanceof WeightCell) {
                var cellHit = WeightCell.hit(level, hitPos, hit.getLocation());
                if (cellHit != null) {
                    hitPos = cellHit.be().getBlockPos();
                    state = level.getBlockState(hitPos);
                }
            }
            if (state.getBlock() instanceof NormalOverheadSupportBlock && !isEndWeight(state)) {
                aimedPos = hitPos;
                aimedCompatible = WireCompatibility.accepts(state, held.kind());
                aimedCandidates = OverheadLineAnchors.previewCandidates(level, aimedPos, held.kind(),
                        held.kind() == OverheadLineWireKind.STEEL_STRING ? hit.getLocation() : eye)
                        .stream().filter(held.item()::acceptsAnchor).toList();
                aimedExclusive = held.kind().usesElectronicSlots()
                        && OverheadLineAnchors.exclusiveElectronicSlots(level, aimedPos);
            }
        }

        WirePlacementPreview.Selection first = null;
        boolean firstCompatible = false;
        List<cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint> firstCandidates = List.of();
        boolean firstExclusive = false;
        var update = WirePreviewNetwork.clientSelection();
        if (update != null && update.endpoint() != null && update.kind() == held.kind()
                && update.endpoint().dimension().equals(level.dimension())) {
            var endpoint = update.endpoint();
            first = new WirePlacementPreview.Selection(update.kind(), endpoint);
            if (level.hasChunkAt(endpoint.blockPos())) {
                var state = level.getBlockState(endpoint.blockPos());
                firstCompatible = state.getBlock() instanceof NormalOverheadSupportBlock
                        && WireCompatibility.accepts(state, held.kind());
                firstCandidates = OverheadLineAnchors.previewCandidates(level, endpoint.blockPos(), held.kind(), eye)
                        .stream().filter(held.item()::acceptsAnchor).toList();
                firstExclusive = held.kind().usesElectronicSlots()
                        && OverheadLineAnchors.exclusiveElectronicSlots(level, endpoint.blockPos());
            }
        }

        // No target and no selected first endpoint: skip the index lookup and all validation work.
        if (aimedPos == null && first == null) return;
        var request = new WirePlacementPreview.Request(held.kind(), held.usable(), held.straight(), aimedPos,
                aimedCompatible, aimedCandidates, aimedExclusive, first, firstCompatible, firstCandidates,
                firstExclusive, OverheadLineSync.clientIndex(),
                endpoint -> endpoint.dimension().equals(level.dimension())
                        ? OverheadLineAnchors.resolveLoaded(level, endpoint, held.kind()) : null);
        var markers = WirePlacementPreview.markers(request);
        if (markers.isEmpty()) return;

        var pose = event.getPoseStack();
        var camera = event.getCamera().getPosition();
        var buffers = DefaultSuperRenderTypeBuffer.getInstance();
        var outline = new GlueBoxOutline(GREEN_COLOR);
        try {
            for (var marker : markers) {
                if (level.hasChunkAt(marker.endpoint().blockPos())
                        && isEndWeight(level.getBlockState(marker.endpoint().blockPos()))) continue;
                outline.setColor(packedColor(marker.color()));
                outline.setOpacity(1f);
                outline.setCentered(Vec3.ZERO, GlueBoxOutline.GOAL_SIZE / 2);
                pose.pushPose();
                try {
                    pose.translate(marker.point().x - camera.x, marker.point().y - camera.y,
                            marker.point().z - camera.z);
                    outline.render(pose, buffers, Vec3.ZERO, (float) partialTick);
                } finally {
                    pose.popPose();
                }
            }
        } finally {
            buffers.draw();
        }
    }
}
