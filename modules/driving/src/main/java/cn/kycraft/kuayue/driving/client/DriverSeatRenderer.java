package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;

import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.mc.api.item.ItemModelRenderers;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

import org.joml.*;

import java.util.*;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class DriverSeatRenderer implements BlockEntityRenderer<DriverSeatBlockEntity> {
    public static final ResourceLocation MODEL =
            ResourceLocation.parse("kuayue:models/block/seats/double_driver_seat.geo.json");

    private record Mounted(McModelHandle handle, long touched) {}

    private static final Map<Object, Mounted> MODELS = new IdentityHashMap<>();
    private static long tick;
    private static Object lastLevel;

    public DriverSeatRenderer(BlockEntityRendererProvider.Context context) {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(CabModule.SEAT_ENTITY.get(), DriverSeatRenderer::new);
        e.registerEntityRenderer(CabModule.SEAT_RIDER.get(), NoopRenderer::new);
    }

    @SubscribeEvent
    public static void items(RegisterClientExtensionsEvent e) {
        ItemModelRenderers.register(CabModule.SEAT_ITEM.get(), MODEL, null, .65f);
        e.registerItem(ItemModelRenderers.clientExtensions(), CabModule.SEAT_ITEM.get());
    }

    @SubscribeEvent
    public static void cleanup(ClientTickEvent.Post e) {
        tick++;
        var iterator = MODELS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (Minecraft.getInstance().level != lastLevel
                    || entry.getKey() instanceof BlockEntity be && be.isRemoved()
                    || entry.getKey() instanceof MovementContext c
                            && (c.contraption.entity == null || c.contraption.entity.isRemoved())
                    || tick - entry.getValue().touched > 40) {
                entry.getValue().handle.destroy();
                iterator.remove();
            }
        }
        lastLevel = Minecraft.getInstance().level;
    }

    private static void draw(Object owner, Matrix4f matrix, BlockState state) {
        matrix.translate(.5f, 0, .5f)
                .rotateY(
                        (float)
                                java.lang.Math.toRadians(
                                        state.getValue(DriverSeatBlock.FACING).toYRot()))
                // Bedrock chair centers are at x=±11/16, z=-4/16. Center the pair
                // on the block anchor used by both stationary and moving passengers.
                .translate(0, 0, .25f);
        var old = MODELS.get(owner);
        var handle =
                old == null
                        ? McModelHandle.of(
                                        MODEL,
                                        null,
                                        ResourceLocation.parse(
                                                "kuayue:driver_seat/" + UUID.randomUUID()),
                                        null)
                                .scheduleVanillaRenderer()
                        : old.handle;
        handle.setPose(new Transform(matrix, matrix.normal(new Matrix3f())));
        if (handle.mount()) handle.markRenderedThisFrame();
        MODELS.put(owner, new Mounted(handle, tick));
    }

    @Override
    public void render(
            DriverSeatBlockEntity be,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        var p = be.getBlockPos();
        draw(be, new Matrix4f().translation(p.getX(), p.getY(), p.getZ()), be.getBlockState());
    }

    @Override
    public AABB getRenderBoundingBox(DriverSeatBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2);
    }

    public static void moving(MovementContext context, ContraptionMatrices matrices) {
        var p = context.localPos;
        draw(
                context,
                new Matrix4f(matrices.getWorld())
                        .mul(matrices.getModel().last().pose())
                        .translate(p.getX(), p.getY(), p.getZ()),
                context.state);
    }
}
