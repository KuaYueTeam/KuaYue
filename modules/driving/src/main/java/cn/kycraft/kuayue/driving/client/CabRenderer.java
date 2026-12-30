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
import net.minecraft.core.BlockPos;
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
    private static Object lastLevel, screenLevel;
    private record Address(int entity, BlockPos pos) {}
    private record Screen(UUID id, InstrumentViews.View view, ResourceLocation type, boolean card, long updated) {}
    // Slot order is physical. An assembly-time client NBT snapshot cannot describe
    // instruments fitted, moved or removed while the locomotive is on the rails.
    private static final Map<Address, SortedMap<Integer, Screen>> SCREENS = new HashMap<>();

    static void receive(CabPackets.Screen packet) {
        resetScreens();
        var item = packet.instrument();
        var address = new Address(packet.entity(), packet.position());
        if (item == null) {
            var screens = SCREENS.get(address);
            if (screens != null) {
                screens.values().removeIf(old -> old.id().equals(packet.device()));
                if (screens.isEmpty()) SCREENS.remove(address);
            }
            return;
        }
        var screens = SCREENS.computeIfAbsent(address, ignored -> new TreeMap<>());
        var previous = screens.get(item.slot());
        var panel = previous != null && previous.id().equals(item.id()) && previous.type().equals(item.type())
                ? previous.view() : InstrumentViews.create(item.type(), (action, value) -> {});
        if (panel == null) return;
        panel.update(item);
        screens.put(item.slot(), new Screen(item.id(), panel, item.type(), item.data().getBoolean("Card"), tick));
    }

    private static void resetScreens() {
        if (Minecraft.getInstance().level != screenLevel) {
            SCREENS.clear();
            screenLevel = Minecraft.getInstance().level;
        }
    }

    private record Displays(InstrumentViews.View lkj, InstrumentViews.View cir, boolean installed, boolean card) {}

    private static Displays displays(int entity, BlockPos pos, DeviceInventory stationary) {
        var screens = SCREENS.get(new Address(entity, pos));
        Screen lkj = null, radio = null;
        if (screens != null) {
            for (var screen : screens.values()) {
                if (lkj == null && BuiltinDevices.LKJ_DISPLAY.id().equals(screen.type())) lkj = screen;
                if (radio == null && BuiltinDevices.CIR.id().equals(screen.type())) radio = screen;
            }
        }
        var cir = radio == null ? null : radio.view();
        if (lkj != null) return new Displays(lkj.view(), cir, true, lkj.card());
        // A stationary cab can still show the physical card slot outside screen reception.
        if (stationary != null) {
            for (var entry : stationary.entries()) {
                if (entry.type() == BuiltinDevices.LKJ_DISPLAY)
                    return new Displays(null, cir, true, entry.data().contains("Card"));
            }
        }
        return new Displays(null, cir, false, false);
    }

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
        resetScreens();
        SCREENS.values().removeIf(screens -> {
            screens.values().removeIf(screen -> tick - screen.updated() > 40);
            return screens.isEmpty();
        });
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
        return DriverStationPose.local(state.getValue(CabBlock.FACING), state.getValue(CabBlock.OFFSET));
    }

    private static void model(
            Object owner,
            Matrix4f matrix,
            InstrumentViews.View lkj,
            InstrumentViews.View radio) {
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
        var panel = old == null ? new WorldPanel() : old.panel;
        panel.view = lkj;
        var placement =
                new Matrix4f(matrix)
                        .translate(.653f, 1.115f, .426f)
                        .rotateX((float) Math.toRadians(22.5))
                        .rotateY((float) Math.PI)
                        .scale(.00118f, -.00096f, 1);
        if (lkj != null) Constants.UI_BACKEND.addRenderable(panel, placement);
        else Constants.UI_BACKEND.removeRenderable(panel);
        var cir = old == null ? new WorldPanel() : old.cir;
        cir.view = radio;
        // Adjacent original 5.5 × 4 model-unit plate (x=-4..1.5), beside the LKJ plate.
        if (radio != null)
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
        var displays = displays(-1, p, be.devices());
        model(be, new Matrix4f().translation(p.getX(), p.getY(), p.getZ()).mul(local),
                displays.lkj(), displays.cir());
        if (displays.installed()) drawSlot(pose, local, buffers, light, displays.card());
    }

    @Override
    public AABB getRenderBoundingBox(CabBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2);
    }

    public static void moving(
            MovementContext context, ContraptionMatrices matrices, MultiBufferSource buffers) {
        var p = context.localPos;
        var local = local(context.state);
        var transform = DriverStationPose.actor(matrices).mul(local);
        if (context.contraption.entity == null) return;
        var displays = displays(context.contraption.entity.getId(), p, null);
        model(context, transform, displays.lkj(), displays.cir());
        if (displays.installed()) {
            var pose = new PoseStack();
            pose.last().pose().set(matrices.getModelViewProjection().last().pose());
            pose.last().normal().set(matrices.getModelViewProjection().last().normal());
            pose.translate(p.getX(), p.getY(), p.getZ());
            drawSlot(pose, local, buffers, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, displays.card());
        }
    }

    /** Same inclined plane as the screen. The exposed handle protrudes towards the driver. */
    private static void drawSlot(PoseStack pose, Matrix4f local, MultiBufferSource buffers, int light, boolean card) {
        pose.pushPose();
        pose.mulPose(local);
        pose.translate(.653f, 1.115f, .426f);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(22.5f));
        pose.translate(-.311f, -.092f, -.002f);
        var vertices = buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(EquipmentRenderer.WHITE));
        EquipmentRenderer.rectangle(pose, vertices, -.009f,-.040f,.009f,.040f,0,0xff71777a,light);
        EquipmentRenderer.rectangle(pose, vertices, -.005f,-.036f,.005f,.036f,-.001f,0xff14191c,light);
        if (card) {
            EquipmentRenderer.rectangle(pose, vertices, -.004f,-.035f,.004f,.035f,-.050f,0xffe1e5e6,light);
            pose.pushPose();
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(90));
            for (int side : new int[]{-1,1}) {
                EquipmentRenderer.rectangle(pose, vertices, 0,-.035f,.050f,.035f,side*.004f,0xffbbc4ca,light);
                for(int i=0;i<3;i++) {
                    float x=.033f+i*.004f;
                    EquipmentRenderer.rectangle(pose, vertices, x,-.021f,x+.0015f,.021f,side*.0043f,0xff858e93,light);
                }
            }
            pose.popPose();
            pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(90));
            for(int side : new int[]{-1,1})
                EquipmentRenderer.rectangle(pose, vertices, -.004f,-.050f,.004f,0,side*.035f,0xffdbe1e5,light);
        }
        pose.popPose();
    }

    private static final class WorldPanel
            implements net.minecraft.client.gui.components.Renderable,
                    net.minecraft.client.gui.layouts.LayoutElement {
        InstrumentViews.View view;

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            if (view != null) view.drawSurface(g);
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
