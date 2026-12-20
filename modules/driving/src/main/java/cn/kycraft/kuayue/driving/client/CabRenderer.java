package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;

import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.mc.api.item.ItemModelRenderers;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.*;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class CabRenderer implements BlockEntityRenderer<CabBlockEntity> {
    public static final ResourceLocation MODEL =
            ResourceLocation.parse("kuayue:models/block/drive/drive_internal_combustion.geo.json");
    private static final IdentityHashMap<Object, Mounted> MODELS = new IdentityHashMap<>();
    private static long tick;
    private static Object lastLevel;

    private record Mounted(McModelHandle handle, WorldPanel panel, WorldPanel cir, long touched) {}

    public CabRenderer(BlockEntityRendererProvider.Context context) {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(CabModule.CAB_ENTITY.get(), CabRenderer::new);
    }

    @SubscribeEvent
    public static void items(RegisterClientExtensionsEvent e) {
        ItemModelRenderers.register(CabModule.CAB_ITEM.get(), MODEL, null, .65f);
        e.registerItem(ItemModelRenderers.clientExtensions(), CabModule.CAB_ITEM.get());
    }

    @SubscribeEvent
    public static void cleanup(ClientTickEvent.Post e) {
        tick++;
        var iterator = MODELS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (Minecraft.getInstance().level != lastLevel
                    || entry.getKey() instanceof CabBlockEntity be && be.isRemoved()
                    || entry.getKey() instanceof MovementContext context
                            && (context.contraption.entity == null
                                    || context.contraption.entity.isRemoved())
                    || tick - entry.getValue().touched > 40) {
                entry.getValue().handle.destroy();
                Constants.UI_BACKEND.removeRenderable(entry.getValue().panel);
                Constants.UI_BACKEND.removeRenderable(entry.getValue().cir);
                iterator.remove();
            }
        }
        lastLevel = Minecraft.getInstance().level;
    }

    private static Matrix4f local(BlockState state) {
        return new Matrix4f()
                .translation(.5f, 0, .5f)
                .rotateY((float) Math.toRadians(state.getValue(CabBlock.FACING).toYRot()))
                .translate(-.5f, 0, -.5f - state.getValue(CabBlock.OFFSET) / 16f);
    }

    private static void model(
            Object owner,
            Matrix4f matrix,
            LkjDisplayData.View view,
            boolean lkjInstalled,
            boolean cirInstalled) {
        var old = MODELS.get(owner);
        var handle =
                old == null
                        ? McModelHandle.of(
                                        MODEL,
                                        null,
                                        ResourceLocation.parse("kuayue:cab/" + UUID.randomUUID()),
                                        null)
                                .scheduleVanillaRenderer()
                        : old.handle;
        handle.setPose(new Transform(matrix, matrix.normal(new Matrix3f())));
        if (handle.mount()) handle.markRenderedThisFrame();
        var panel = old == null ? new WorldPanel(false) : old.panel;
        panel.view = view;
        var placement =
                new Matrix4f(matrix)
                        .translate(.653f, 1.115f, .426f)
                        .rotateX((float) Math.toRadians(22.5))
                        .rotateY((float) Math.PI)
                        .scale(.00118f, -.00096f, 1);
        if (lkjInstalled) Constants.UI_BACKEND.addRenderable(panel, placement);
        else Constants.UI_BACKEND.removeRenderable(panel);
        var cir = old == null ? new WorldPanel(true) : old.cir;
        cir.view = view;
        // Adjacent original 5.5 × 4 model-unit plate (x=-4..1.5), beside the LKJ plate.
        if (cirInstalled)
            Constants.UI_BACKEND.addRenderable(
                    cir,
                    new Matrix4f(matrix)
                            .translate(.247f, 1.115f, .426f)
                            .rotateX((float) Math.toRadians(22.5))
                            .rotateY((float) Math.PI)
                            .scale(.00131f, -.00096f, 1));
        else Constants.UI_BACKEND.removeRenderable(cir);
        MODELS.put(owner, new Mounted(handle, panel, cir, tick));
    }

    @Override
    public void render(
            CabBlockEntity be,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        var p = be.getBlockPos();
        var local = local(be.getBlockState());
        model(
                be,
                new Matrix4f().translation(p.getX(), p.getY(), p.getZ()).mul(local),
                LkjDisplayData.View.empty(),
                installed(be.devices(), BuiltinDevices.LKJ_DISPLAY),
                installed(be.devices(), BuiltinDevices.CIR));
    }

    @Override
    public AABB getRenderBoundingBox(CabBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2);
    }

    public static void moving(
            MovementContext context, ContraptionMatrices matrices, MultiBufferSource buffers) {
        var p = context.localPos;
        var local = local(context.state);
        var transform =
                new Matrix4f(matrices.getWorld())
                        .mul(matrices.getModel().last().pose())
                        .translate(p.getX(), p.getY(), p.getZ())
                        .mul(local);
        var empty = LkjDisplayData.View.empty();
        // World decoration has no registered display subscription. Never manufacture LKJ
        // readings from Create's shared physical speed; the bound menu uses host events.
        var info = context.contraption.getBlocks().get(context.localPos);
        var tag = info != null ? info.nbt() : context.blockEntityData;
        var inventory = new DeviceInventory(4, DeviceType.Role.INSTRUMENT);
        if (tag != null) inventory.read(tag.getCompound("Cab"), context.world.registryAccess());
        model(
                context,
                transform,
                empty,
                installed(inventory, BuiltinDevices.LKJ_DISPLAY),
                installed(inventory, BuiltinDevices.CIR));
    }

    private static boolean installed(DeviceInventory inventory, DeviceType type) {
        return inventory.entries().stream().anyMatch(entry -> entry.type() == type);
    }

    private static final class WorldPanel
            implements net.minecraft.client.gui.components.Renderable,
                    net.minecraft.client.gui.layouts.LayoutElement {
        LkjDisplayData.View view = LkjDisplayData.View.empty();
        final LkjCurveCalculators.Cache curveCache = new LkjCurveCalculators.Cache();
        final boolean cir;

        WorldPanel(boolean cir) {
            this.cir = cir;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            if (cir) CirLayout.draw(g, CirSession.View.empty());
            else CabLayout.drawLkj(g, view, curveCache.view(view.curve()));
        }

        @Override
        public int getX() {
            return 0;
        }

        @Override
        public int getY() {
            return 0;
        }

        @Override
        public int getWidth() {
            return 256;
        }

        @Override
        public int getHeight() {
            return 252;
        }

        @Override
        public void setX(int x) {}

        @Override
        public void setY(int y) {}

        @Override
        public void visitWidgets(
                java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget>
                        visitor) {}
    }
}
