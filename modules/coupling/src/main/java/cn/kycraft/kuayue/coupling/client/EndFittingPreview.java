package cn.kycraft.kuayue.coupling.client;

import static cn.kycraft.kuayue.coupling.attachment.EndFittingBlock.*;

import cn.kycraft.kuayue.coupling.attachment.EndFittingItem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class EndFittingPreview {
    private EndFittingPreview() {}

    @SubscribeEvent
    public static void preview(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null
                || mc.level == null
                || mc.screen != null
                || !(mc.player.getMainHandItem().getItem() instanceof EndFittingItem item)
                || !(mc.hitResult instanceof BlockHitResult hit)
                || hit.getType() != BlockHitResult.Type.BLOCK) return;
        var context = new UseOnContext(mc.player, InteractionHand.MAIN_HAND, hit);
        var plan = item.target(context);
        if (!plan.outward().getAxis().isHorizontal()) return;
        boolean valid = item.plan(context) != null;
        var existing = mc.level.getBlockState(plan.pos());
        boolean completing =
                !plan.pair()
                        && accepts(existing, item.block().line)
                        && FlexibleLinkRenderer.forLine(item.block().line) != null;
        var state =
                item.block()
                        .defaultBlockState()
                        .setValue(FACING, plan.outward())
                        .setValue(DUAL, plan.pair() || completing)
                        .setValue(
                                LINKED,
                                item.block().line.mechanical() && (plan.pair() || completing))
                        .setValue(
                                OTHER_OPEN,
                                completing
                                        ? existing.getValue(OPEN)
                                        : !item.block().line.electrical());
        var eye = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(
                plan.pos().getX() - eye.x, plan.pos().getY() - eye.y, plan.pos().getZ() - eye.z);
        var buffers = mc.renderBuffers().bufferSource();
        var render = RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS);
        var vertices = buffers.getBuffer(render);
        var model = mc.getBlockRenderer().getBlockModel(state);
        var random = RandomSource.create();
        for (int side = -1; side < 6; side++) {
            random.setSeed(42L);
            for (var quad :
                    model.getQuads(
                            state, side == -1 ? null : Direction.from3DDataValue(side), random)) {
                vertices.putBulkData(
                        pose.last(),
                        quad,
                        valid ? .35f : 1f,
                        valid ? 1f : .22f,
                        .32f,
                        .65f,
                        LightTexture.FULL_BRIGHT,
                        OverlayTexture.NO_OVERLAY);
            }
        }
        buffers.endBatch(render);
        LevelRenderer.renderLineBox(
                pose,
                buffers.getBuffer(RenderType.lines()),
                state.getShape(mc.level, plan.pos()).bounds().inflate(.01),
                valid ? .25f : 1f,
                valid ? 1f : .18f,
                .28f,
                1f);
        buffers.endBatch(RenderType.lines());
        pose.popPose();
    }
}
