package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.*;

import com.mojang.blaze3d.vertex.*;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

import java.util.*;

/** One board per installed item, with live lamps independent of menu subscriptions. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class EquipmentRenderer<T extends BlockEntity & DeviceContainerEntity>
        implements BlockEntityRenderer<T> {
    static final ResourceLocation WHITE =
            ResourceLocation.parse("kuayue:textures/block/equipment_white.png");

    private record Address(int entity, BlockPos position) {}

    private record Received(EquipmentPackets.Indicators value, long tick) {}

    private static final Map<Address, Received> INDICATORS = new HashMap<>();
    private static long ticks;
    private static Object level;

    public EquipmentRenderer(BlockEntityRendererProvider.Context context) {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(
                MonitorModule.CABINET_ENTITY.get(), EquipmentRenderer::new);
        event.registerBlockEntityRenderer(MonitorModule.BLOCK_ENTITY.get(), EquipmentRenderer::new);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        ticks++;
        if (level != Minecraft.getInstance().level) {
            INDICATORS.clear();
            level = Minecraft.getInstance().level;
        }
        var world = Minecraft.getInstance().level;
        INDICATORS
                .entrySet()
                .removeIf(
                        entry ->
                                world == null
                                        || entry.getKey().entity() >= 0
                                                && ticks - entry.getValue().tick() > 60
                                                && world.getEntity(entry.getKey().entity()) == null
                                        || entry.getKey().entity() < 0
                                                && !world.hasChunkAt(entry.getKey().position()));
    }

    public static void receive(EquipmentPackets.Indicators packet) {
        if (level != Minecraft.getInstance().level) {
            INDICATORS.clear();
            level = Minecraft.getInstance().level;
        }
        INDICATORS.put(
                new Address(packet.entity(), packet.position()), new Received(packet, ticks));
    }

    static boolean inserted(int entity, BlockPos pos, DeviceInventory inventory) {
        var received = INDICATORS.get(new Address(entity, pos));
        if (entity >= 0 && received != null)
            return received.value().indicators().stream()
                    .anyMatch(EquipmentPackets.Indicator::card);
        return inventory.entries().stream()
                .anyMatch(e -> e.type() == BuiltinDevices.LKJ_DISPLAY && e.data().contains("Card"));
    }

    private static List<EquipmentPackets.Indicator> indicators(
            int entity, BlockPos position, DeviceInventory inventory) {
        var received = INDICATORS.get(new Address(entity, position));
        if (received != null && entity >= 0)
            return received.value().indicators().stream()
                    .map(
                            value ->
                                    new EquipmentPackets.Indicator(
                                            value.slot(),
                                            value.device(),
                                            ticks - received.tick() <= 60
                                                    ? value.lamp()
                                                    : DeviceRuntime.Lamp.OFF,
                                            value.card(),
                                            value.span(),
                                            value.title(),
                                            value.selector()))
                    .toList();
        // Stationary and external containers receive their manifest through block entity updates.
        return inventory.entries().stream()
                .map(
                        entry -> {
                            var lamp = DeviceRuntime.Lamp.OFF;
                            if (received != null && ticks - received.tick() <= 60)
                                lamp =
                                        received.value().indicators().stream()
                                                .filter(value -> value.device().equals(entry.id()))
                                                .map(EquipmentPackets.Indicator::lamp)
                                                .findFirst()
                                                .orElse(DeviceRuntime.Lamp.OFF);
                            String selector =
                                    switch (entry.data().getString("DutySwitch")) {
                                        case "MAIN" -> "本务";
                                        case "HELPER" -> "补机";
                                        case "ISOLATED" -> "隔离";
                                        default -> entry.type() == BuiltinDevices.HOST ? "本务" : "";
                                    };
                            return new EquipmentPackets.Indicator(
                                    entry.slot(),
                                    entry.id(),
                                    lamp,
                                    false,
                                    inventory.layout().span(entry.type()),
                                    inventory.title(entry.slot()),
                                    selector);
                        })
                .toList();
    }

    @Override
    public void render(
            T be,
            float partialTick,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (be.getBlockState().getBlock() instanceof AirMachineBlock) return;
        draw(
                pose,
                buffers,
                be.getBlockState().getValue(EquipmentBlock.FACING),
                be.devices().size(),
                indicators(-1, be.getBlockPos(), be.devices()),
                light);
        var mc = Minecraft.getInstance();
        if (mc.player == null
                || !(be.getBlockState().getBlock() instanceof EquipmentCabinetBlock block)
                || !(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit)
                || !hit.getBlockPos().equals(be.getBlockPos())
                || hit.getDirection() != be.getBlockState().getValue(EquipmentBlock.FACING)
                || !(mc.player.getMainHandItem().getItem()
                        instanceof
                        cn.kycraft.lattice.registration.lattice.equipment.DeviceReg.Carrier item))
            return;
        int first = block.row(be.getBlockPos(), hit);
        int limit = Math.min(first + item.type().units(), be.devices().size());
        boolean valid = be.devices().fits(first, item.type());
        float step = .8f / be.devices().size();
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180 - hit.getDirection().toYRot()));
        pose.translate(-.5, 0, -.5);
        LevelRenderer.renderLineBox(
                pose,
                buffers.getBuffer(RenderType.lines()),
                new net.minecraft.world.phys.AABB(
                        .07, .9 - step * limit, -.033, .93, .9 - step * first, -.019),
                valid ? .2f : 1f,
                valid ? 1f : .18f,
                .3f,
                1f);
        pose.popPose();
    }

    public static void moving(
            MovementContext context, ContraptionMatrices matrices, MultiBufferSource buffers) {
        var info = context.contraption.getBlocks().get(context.localPos);
        if (info == null || !(info.state().getBlock() instanceof DeviceContainer layout)) return;
        var inventory = layout.inventory();
        if (info.nbt() != null) inventory.read(info.nbt(), context.world.registryAccess());
        var pose = new PoseStack();
        pose.last().pose().set(matrices.getModelViewProjection().last().pose());
        pose.last().normal().set(matrices.getModelViewProjection().last().normal());
        pose.translate(context.localPos.getX(), context.localPos.getY(), context.localPos.getZ());
        int entity = context.contraption.entity == null ? -1 : context.contraption.entity.getId();
        draw(
                pose,
                buffers,
                info.state().getValue(EquipmentBlock.FACING),
                inventory.size(),
                indicators(entity, context.localPos, inventory),
                LightTexture.FULL_BRIGHT);
    }

    private static void draw(
            PoseStack pose,
            MultiBufferSource buffers,
            net.minecraft.core.Direction facing,
            int capacity,
            List<EquipmentPackets.Indicator> indicators,
            int light) {
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180 - facing.toYRot()));
        pose.translate(-.5, 0, -.5);
        var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        rectangle(pose, vertices, .04f, .06f, .96f, .94f, -.002f, 0xff252b30, light);
        float unit = .8f / capacity;
        for (int i = 0; i < capacity; i++) {
            float y = .9f - unit * (i + 1);
            rectangle(pose, vertices, .075f, y, .925f, y + unit - .009f, -.004f, 0xff101519, light);
        }
        for (var panel : indicators) {
            float bottom = .9f - unit * (panel.slot() + panel.span());
            float top = .9f - unit * panel.slot() - .009f;
            float mid = (top + bottom) / 2;
            rectangle(pose, vertices, .075f, bottom, .925f, top, -.006f, 0xff67717a, light);
            rectangle(
                    pose,
                    vertices,
                    .085f,
                    bottom + .007f,
                    .915f,
                    top - .007f,
                    -.008f,
                    0xff39444e,
                    light);
            for (float x : new float[] {.107f, .886f})
                rectangle(
                        pose,
                        vertices,
                        x,
                        mid - .010f,
                        x + .016f,
                        mid + .01f,
                        -.010f,
                        0xffa9b3af,
                        light);
            if (!panel.selector().isEmpty()) {
                rectangle(
                        pose,
                        vertices,
                        .26f,
                        mid - .034f,
                        .334f,
                        mid + .034f,
                        -.011f,
                        0xff182329,
                        light);
                float offset =
                        switch (panel.selector()) {
                            case "本务" -> .019f;
                            case "隔离" -> -.019f;
                            default -> 0f;
                        };
                rectangle(
                        pose,
                        vertices,
                        .29f + offset,
                        mid - .027f,
                        .304f + offset,
                        mid + .027f,
                        -.013f,
                        0xffefdbc0,
                        light);
            }
        }
        var lamps = buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE));
        for (var panel : indicators) {
            float y = .896f - unit * (panel.slot() + panel.span() * .5f);
            int color =
                    switch (panel.lamp()) {
                        case OFF -> 0xff161e22;
                        case READY -> 0xff26be65;
                        case FAULT -> 0xffff3c32;
                        case ACTIVE -> (ticks / 5) % 2 == 0 ? 0xff64ff9c : 0xff176732;
                    };
            rectangle(
                    pose,
                    lamps,
                    .811f,
                    y - .017f,
                    .845f,
                    y + .017f,
                    -.012f,
                    color,
                    LightTexture.FULL_BRIGHT);
        }
        var font = Minecraft.getInstance().font;
        for (var panel : indicators) {
            float y = .896f - unit * (panel.slot() + panel.span() * .5f);
            pose.pushPose();
            pose.translate(.77, y, -.015);
            pose.scale(-.005f, -.005f, .005f);
            font.drawInBatch(
                    font.plainSubstrByWidth(panel.title(), 82),
                    0,
                    -4,
                    0xfff3f0dd,
                    false,
                    pose.last().pose(),
                    buffers,
                    net.minecraft.client.gui.Font.DisplayMode.NORMAL,
                    0,
                    light);
            font.drawInBatch(
                    panel.selector(),
                    105,
                    -4,
                    0xfff3f0dd,
                    false,
                    pose.last().pose(),
                    buffers,
                    net.minecraft.client.gui.Font.DisplayMode.NORMAL,
                    0,
                    light);
            pose.popPose();
        }
        pose.popPose();
    }

    static void rectangle(
            PoseStack pose,
            VertexConsumer vertices,
            float left,
            float bottom,
            float right,
            float top,
            float depth,
            int color,
            int light) {
        vertex(pose, vertices, left, bottom, depth, 0, 1, color, light);
        vertex(pose, vertices, left, top, depth, 0, 0, color, light);
        vertex(pose, vertices, right, top, depth, 1, 0, color, light);
        vertex(pose, vertices, right, bottom, depth, 1, 1, color, light);
    }

    private static void vertex(
            PoseStack pose,
            VertexConsumer vertices,
            float x,
            float y,
            float z,
            float u,
            float v,
            int color,
            int light) {
        vertices.addVertex(pose.last(), x, y, z)
                .setColor(color)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose.last(), 0, 0, -1);
    }
}
