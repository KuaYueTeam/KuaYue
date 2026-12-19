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
            return received.value().indicators().stream().anyMatch(EquipmentPackets.Indicator::card);
        return inventory.entries().stream().anyMatch(e -> e.type() == BuiltinDevices.LKJ_DISPLAY && e.data().contains("Card"));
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
                                                    : DeviceRuntime.Lamp.OFF))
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
                            return new EquipmentPackets.Indicator(entry.slot(), entry.id(), lamp);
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
        draw(
                pose,
                buffers,
                be.devices().size(),
                indicators(-1, be.getBlockPos(), be.devices()),
                light);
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
                inventory.size(),
                indicators(entity, context.localPos, inventory),
                LightTexture.FULL_BRIGHT);
    }

    private static void draw(
            PoseStack pose,
            MultiBufferSource buffers,
            int capacity,
            List<EquipmentPackets.Indicator> indicators,
            int light) {
        var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        int columns = (int) Math.ceil(Math.sqrt(capacity));
        int rows = (capacity + columns - 1) / columns;
        // Every enclosure uses the north face as its front. The remaining faces retain the block
        // model.
        rectangle(pose, vertices, .04f, .06f, .96f, .94f, -.002f, 0xff252b30, light);
        for (int slot = 0; slot < capacity; slot++) {
            int index = slot;
            var indicator =
                    indicators.stream()
                            .filter(value -> value.slot() == index)
                            .findFirst()
                            .orElse(null);
            float width = .82f / columns, height = .80f / rows;
            float x = .09f + slot % columns * width,
                    y = .10f + (rows - 1 - slot / columns) * height;
            rectangle(
                    pose,
                    vertices,
                    x,
                    y,
                    x + width - .025f,
                    y + height - .025f,
                    -.004f,
                    indicator == null ? 0xff11171b : 0xff195c42,
                    light);
            if (indicator == null) continue;
            rectangle(
                    pose,
                    vertices,
                    x + .035f,
                    y + height * .32f,
                    x + width * .55f,
                    y + height * .7f,
                    -.006f,
                    0xff151a1f,
                    light);
            for (int pin = 0; pin < 4; pin++)
                rectangle(
                        pose,
                        vertices,
                        x + .04f + pin * width * .13f,
                        y + .018f,
                        x + .07f + pin * width * .13f,
                        y + .048f,
                        -.006f,
                        0xffc3a95e,
                        light);
        }
        // Requesting another render type can flush the preceding vertex consumer.
        var lamps = buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE));
        for (var indicator : indicators) {
            int slot = indicator.slot();
            float width = .82f / columns, height = .80f / rows;
            float x = .09f + slot % columns * width,
                    y = .10f + (rows - 1 - slot / columns) * height;
            int color =
                    switch (indicator.lamp()) {
                        case OFF -> 0xff3c4144;
                        case READY -> 0xff26be65;
                        case FAULT -> 0xffff3c32;
                        case ACTIVE ->
                                System.currentTimeMillis() / 250 % 2 == 0 ? 0xff62ff86 : 0xff176a36;
                    };
            rectangle(
                    pose,
                    lamps,
                    x + width - .095f,
                    y + height - .1f,
                    x + width - .055f,
                    y + height - .06f,
                    -.008f,
                    color,
                    LightTexture.FULL_BRIGHT);
        }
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
