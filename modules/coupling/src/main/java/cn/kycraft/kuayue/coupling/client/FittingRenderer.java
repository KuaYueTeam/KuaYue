package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.attachment.*;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Stationary paired halves use the same animated span as assembled cars. */
final class FittingRenderer implements BlockEntityRenderer<FittingEntity> {
    static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(
                EndFittings.ENTITY.get(), context -> new FittingRenderer());
    }

    @Override
    public void render(
            FittingEntity be,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        var state = be.getBlockState();
        if (be.getLevel() != net.minecraft.client.Minecraft.getInstance().level) return;
        if (!state.getValue(EndFittingBlock.LINKED)) {
            var side = state.getValue(EndFittingBlock.FACING);
            for (int i = 0; i < 2; i++, side = side.getOpposite()) {
                var port = be.port(side);
                if (port == null || !port.line().electrical() || !port.exposed()) continue;
                pose.pushPose();
                LinkPreview.lid(pose, buffers, port, true, side, partial, light);
                pose.popPose();
            }
            return;
        }
        if (!state.getValue(EndFittingBlock.DUAL)) return;
        var dir = state.getValue(EndFittingBlock.FACING);
        var a = be.port(dir);
        var b = be.port(dir.getOpposite());
        if (a == null || !a.coupled(b) || a.line().mechanical()) return;
        var flexible = FlexibleLinkRenderer.forLine(a.line());
        if (flexible == null) return;
        flexible.render(
                pose,
                buffers,
                new CarriagePorts.Mount(BlockPos.ZERO, false, a).outlet(dir),
                new CarriagePorts.Mount(BlockPos.ZERO, true, b).outlet(dir),
                light,
                a.line().valve() ? 3.85 / 16 : flexible.cableDrop(),
                LinkPreview.progress(a, b, partial));
    }
}
