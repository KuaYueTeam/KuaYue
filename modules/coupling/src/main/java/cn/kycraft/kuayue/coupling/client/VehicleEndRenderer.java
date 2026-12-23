package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.attachment.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

import org.joml.Quaternionf;

import java.util.ArrayList;

final class VehicleEndRenderer {
    private VehicleEndRenderer() {}

    private static void translate(PoseStack pose, Vec3 point) {
        pose.translate(point.x, point.y, point.z);
    }

    private static BlockState state(TrainLine line, Direction out, boolean open, boolean coupled) {
        return BuiltInRegistries.BLOCK
                .get(line.id())
                .defaultBlockState()
                .setValue(EndFittingBlock.FACING, out)
                .setValue(EndFittingBlock.OPEN, open)
                .setValue(EndFittingBlock.LINKED, coupled);
    }

    private record StaticPart(BlockPos pos, Vec3 origin, BlockState state) {}

    /**
     * Bake only sections containing a preset. This works for both OBJ and animated 25K hosts and
     * does not bake a second, permanently dangling pipe into a Create contraption.
     */
    static void addStaticParts(AddSectionGeometryEvent event) {
        var base = event.getSectionOrigin();
        var level = event.getLevel();
        var chunk = level.getChunkSource().getChunkNow(base.getX() >> 4, base.getZ() >> 4);
        if (chunk == null || level.isOutsideBuildHeight(base)) return;
        var section = chunk.getSection(level.getSectionIndex(base.getY()));
        if (section.hasOnlyAir() || !section.maybeHas(s -> EndLayout.of(s) != null)) return;
        var parts = new ArrayList<StaticPart>();
        for (var local : BlockPos.betweenClosed(0, 0, 0, 15, 15, 15)) {
            var host = section.getBlockState(local.getX(), local.getY(), local.getZ());
            if (host.isAir()) continue;
            var layout = EndLayout.of(host);
            if (layout == null) continue;
            var out = layout.outward(host);
            for (var socket : layout.sockets()) {
                if (socket.line().mechanical()) continue;
                parts.add(
                        new StaticPart(
                                base.offset(local),
                                socket.origin(local, out),
                                state(socket.line(), out, !socket.line().electrical(), false)));
            }
        }
        if (parts.isEmpty()) return;
        event.addRenderer(
                ctx -> {
                    var pose = ctx.getPoseStack();
                    var renderer = Minecraft.getInstance().getBlockRenderer();
                    var random = RandomSource.create();
                    var layer = RenderType.solid();
                    var target = ctx.getOrCreateChunkBuffer(layer);
                    for (var part : parts) {
                        pose.pushPose();
                        translate(pose, part.origin);
                        renderer.renderBatched(
                                part.state,
                                part.pos,
                                ctx.getRegion(),
                                pose,
                                target,
                                false,
                                random,
                                ModelData.EMPTY,
                                layer);
                        pose.popPose();
                    }
                });
    }

    static void rotateCar(PoseStack pose, CarriageContraptionEntity car, float partial) {
        var forward = car.applyRotation(new Vec3(0, 0, -1), partial);
        var up = car.applyRotation(new Vec3(0, 1, 0), partial);
        pose.mulPose(
                new Quaternionf().lookAlong(forward.toVector3f(), up.toVector3f()).conjugate());
    }

    static boolean mounted(
            CarriageContraptionEntity car,
            Direction assembly,
            CarriagePorts ports,
            PoseStack pose,
            MultiBufferSource buffers,
            Vec3 eye,
            float partial,
            int light) {
        boolean started = false;
        for (var mount : ports.all()) {
            boolean standalone = mount.socket() == null;
            if (standalone
                            && (!mount.port().line().electrical()
                                    || !mount.port().exposed()
                                    || mount.port().mate() != null)
                    || mount.port().line().mechanical()
                    || car.getContraption().isHiddenInPortal(mount.pos())) continue;
            if (!started) {
                started = true;
                pose.pushPose();
                translate(pose, car.toGlobalVector(Vec3.ZERO, partial).subtract(eye));
                rotateCar(pose, car, partial);
            }
            var dir = mount.outward(assembly);
            var port = mount.port();
            pose.pushPose();
            translate(
                    pose,
                    standalone
                            ? Vec3.atLowerCornerOf(mount.pos())
                            : mount.socket().origin(mount.pos(), dir));
            if (!LinkPreview.lid(pose, buffers, port, standalone, dir, partial, light)
                    && !standalone)
                CachedBuffers.block(state(port.line(), dir, port.exposed(), port.mate() != null))
                        .light(light)
                        .renderInto(pose, buffers.getBuffer(FlexibleLinkRenderer.METAL));
            pose.popPose();
        }
        if (started) pose.popPose();
        return started;
    }
}
