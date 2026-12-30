package cn.kycraft.kuayue.overhead_line.pantograph.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.*;
import cn.kycraft.kuayue.overhead_line.pantograph.network.*;
import cn.kycraft.kuayue.overhead_line.pantograph.movement.PantographMovementRendering;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMappingCache;
import cn.kycraft.kuayue.overhead_line.pantograph.config.PantographConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

import java.util.*;
import java.util.function.Consumer;

@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class PantographClient implements BlockEntityRenderer<PantographBlockEntity> {
    private static final Map<PantographBlockEntity, BowAnimation> animations = new WeakHashMap<>();
    private static final Map<PantographBlockEntity, PantographIdentity> pending = new WeakHashMap<>();

    @SubscribeEvent
    public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        ArcEffects.tick(mc.level);
        if (mc.level == null) {
            animations.clear();
            pending.clear();
            ACTORS.clear();
            return;
        }
        if (mc.isPaused()) return;
        animations.forEach((be, animation) -> {
            var config = be.getConfig();
            if (config == null || be.isRemoved()) return;
            var state = be.getDisplaySnapshot();
            var motion = config.motion();
            double target = state.raisedCommand() ? state.targetHeight() : config.limits().minHeight();
            animation.advance(target, state.inContact() ? motion.contactFollowSpeed()
                    : state.raisedCommand() ? motion.activeRaiseSpeed() : motion.activeLowerSpeed(),
                    motion.acceleration());
            var id = pending.get(be);
            if (id != null && state.raisedCommand() && target > config.limits().minHeight()
                    && animation.arrived(target)) {
                pending.remove(be);
                update(id, current -> {
                    if (current == be)
                        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new RaiseFinished(id));
                });
            }
        });
    }

    private static final Map<AbstractContraptionEntity, Map<BlockPos, PantographBlockEntity>> ACTORS =
            new WeakHashMap<>();

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof AbstractContraptionEntity train)
            ACTORS.remove(train);
    }

    private static void update(PantographIdentity id, Consumer<PantographBlockEntity> action) {
        var world = Minecraft.getInstance().level;
        if (world == null || !world.dimension().location().equals(id.dimension())) return;
        if (id.isStaticBlock()) {
            if (world.hasChunkAt(id.pos()) && world.getBlockEntity(id.pos()) instanceof PantographBlockEntity be)
                action.accept(be);
        } else if (world.getEntity(id.contraptionEntityId()) instanceof AbstractContraptionEntity train
                && train.getContraption() != null) {
            var info = train.getContraption().getBlocks().get(id.pos());
            if (info != null) action.accept(actor(train, id.pos(), info.state()));
        }
    }

    private static PantographBlockEntity actor(AbstractContraptionEntity train, BlockPos pos, BlockState state) {
        return ACTORS.computeIfAbsent(train, key -> new HashMap<>())
                .computeIfAbsent(pos, key -> new PantographBlockEntity(key, state));
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(PantographBlockEntities.PANTOGRAPH_ENTITY.getEntry(),
                context -> new PantographClient());
        PantographRaiseCommandPayload.setClientHandler(p -> update(p.identity(), b -> {
            b.applyClientRaiseCommand(p.raised());
            animations.computeIfAbsent(b, key -> new BowAnimation(key.getCurrentHeight()));
            if (p.raised()) pending.put(b, p.identity());
            else pending.remove(b);
        }));
        PantographArcPayload.setClientHandler(ArcEffects::play);
        PantographContactStatePayload.setClientHandler(p -> update(p.identity(), b ->
                b.applyClientContactState(p.inContact(), p.energized(), p.wireRef())));
        PantographHeightPayload.setClientHandler(p -> update(p.identity(), b ->
                b.applyClientHeightState(p.previousHeight(), p.currentHeight(), p.targetHeight(),
                        p.verticalVelocity(), p.mechanicalState(), p.tickCounter())));
        PantographFirstTrackingPayload.setClientHandler(p -> update(p.identity(), b ->
                b.applyClientFullState(p.snapshot(), p.wireRef())));
        PantographPeriodicCorrectionPayload.setClientHandler(p -> update(p.identity(), b ->
                b.applyClientFullState(p.snapshot(), b.getWireRef())));
        PantographMovementRendering.setRenderer((ctx, world, matrices, buffers) -> {
            var train = ctx.contraption.entity;
            if (train == null) return;
            var be = actor(train, ctx.localPos, ctx.state);
            if (be.getTickCounter() == 0 && !animations.containsKey(be))
                be.applyClientFullState(PantographStateNbt.readFrom(ctx.data), null);
            draw(be, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false),
                    matrices.getModelViewProjection(), buffers,
                    LevelRenderer.getLightColor(world, ctx.localPos), OverlayTexture.NO_OVERLAY);
        });
    }

    @SubscribeEvent
    static void renderArcs(RenderLevelStageEvent event) {
        ArcEffects.render(event);
    }

    @SubscribeEvent
    public static void models(ModelEvent.RegisterAdditional event) {

        PantographMappingCache.shared().invalidateAll();
        for (String part : PantographConfig.PART_KEYS)
            event.register(model("kuayue:block/hxd3d/pantograph/hxd3d_panto_" + part));
    }

    private static ModelResourceLocation model(String id) {
        return ModelResourceLocation.standalone(ResourceLocation.parse(id));
    }

    @Override
    public boolean shouldRenderOffScreen(PantographBlockEntity be) {
        return true;
    }

    @Override
    public void render(PantographBlockEntity be, float partial, PoseStack stack, MultiBufferSource buffers,
                       int light, int overlay) {
        draw(be, partial, stack, buffers, light, overlay);
    }

    private static void draw(PantographBlockEntity be, float partial, PoseStack stack,
                             MultiBufferSource buffers, int light, int overlay) {
        var mc = Minecraft.getInstance();
        var state = be.getBlockState();
        var config = be.getConfig();
        var manager = mc.getModelManager();
        var renderer = mc.getBlockRenderer();
        var vertices = buffers.getBuffer(RenderType.cutout());
        if (config != null) {
            var mechanism = PantographMappingCache.shared().get(config.toMechanismParameters());
            double height = animations.computeIfAbsent(be, key -> new BowAnimation(
                    Math.clamp(key.getCurrentHeight(), key.getConfig().limits().minHeight(), key.getConfig().limits().maxHeight())))
                    .sample(partial);
            var contact = be.getDisplaySnapshot();
            if (contact.inContact() && contact.raisedCommand()
                    && Math.abs(height - contact.targetHeight()) <= config.bowContact().detachTolerance()) {
                height = contact.targetHeight();
            }
            height = Math.clamp(height, config.limits().minHeight(), config.limits().maxHeight());
            var pose = mechanism.poseForHeight(height);
            var parts = pose.parts();
            if (parts.stream().noneMatch(p -> manager.getModel(model(p.modelId())) == manager.getMissingModel())) {
                var frame = PantographFrames.local(state);
                var origin = frame.originOffset();
                stack.pushPose();
                stack.translate(origin.x, origin.y, origin.z);
                stack.mulPose(Axis.YP.rotation((float) Math.atan2(frame.forward().x, frame.forward().z)));
                for (var part : parts) {
                    stack.pushPose();
                    stack.translate(part.pivot().x(), part.pivot().y(), part.pivot().z());
                    stack.mulPose(Axis.XP.rotation((float) part.rotationAngle()));
                    renderer.getModelRenderer().renderModel(stack.last(), vertices, state,
                            manager.getModel(model(part.modelId())), 1, 1, 1, light, overlay);
                    stack.popPose();
                }
                stack.popPose();
                return;
            }
        }
        renderer.getModelRenderer().renderModel(stack.last(), vertices, state,
                renderer.getBlockModel(state), 1, 1, 1, light, overlay);
    }
}
