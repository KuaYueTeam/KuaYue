package cn.kycraft.kuayue.overhead_line.pantograph.movement;

import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.PantographLocalFrame;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographServerState;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * Create movement behaviour of a train-mounted pantograph ("actor").
 *
 * <p>Each actor owns a {@link PantographServerState} created lazily by
 * {@link PantographActorState}: it advances the mechanical controller, queries the overhead
 * contact wire, updates the power port and synchronises the visible state to clients. The
 * persisted mechanical state and the unresolved config snapshot travel in the actor's block entity
 * NBT and in {@code MovementContext.data}, so the pantograph survives save/reload and
 * disassembly/reassembly. Without a usable config the actor falls back to the legacy
 * {@code OPEN} block-state behaviour.</p>
 */
public final class PantographMovementBehaviour implements MovementBehaviour {
    public static final PantographMovementBehaviour INSTANCE = new PantographMovementBehaviour();

    private PantographMovementBehaviour() {
    }

    @Override
    public void tick(MovementContext context) {
        if (context.world == null || context.world.isClientSide || context.localPos == null) {
            return;
        }
        if (!(context.world instanceof ServerLevel level)) {
            return;
        }
        PantographActorState actor = PantographActorState.of(context);
        PantographServerState runtime = actor.runtime(context);
        if (runtime == null) {
            return; // legacy OPEN behaviour, no mechanical simulation
        }
        PantographLocalFrame frame = actor.frame(context);
        runtime.tick(level, frame);

        PantographControllerSnapshot snapshot = runtime.snapshot();
        actor.writeState(context, snapshot);

        AbstractContraptionEntity contraption = context.contraption == null
                ? null : context.contraption.entity;
        actor.syncTracker.update(level, runtime.identity(), snapshot, runtime.wireRef(),
                contraption);

        mirrorOpenState(context, contraption, runtime.isRaisedCommand());
    }

    /** Keeps the {@code OPEN} block state of the structure in sync with the raise command. */
    private static void mirrorOpenState(MovementContext context, AbstractContraptionEntity contraption,
                                        boolean raised) {
        BlockState state = context.state;
        if (state == null || !state.hasProperty(PantographBlock.OPEN)
                || state.getValue(PantographBlock.OPEN) == raised) {
            return;
        }
        BlockState next = state.setValue(PantographBlock.OPEN, raised);
        context.state = next;
        if (contraption != null && context.contraption != null && context.localPos != null) {
            StructureBlockInfo existing = context.contraption.getBlocks().get(context.localPos);
            if (existing != null && existing.state() != next) {
                contraption.setBlock(context.localPos,
                        new StructureBlockInfo(context.localPos, next, existing.nbt()));
            }
        }
    }

    @Override
    public void startMoving(MovementContext context) {
        if (context.world == null || context.world.isClientSide) {
            return;
        }
        PantographActorState actor = PantographActorState.of(context);
        actor.syncTracker.reset();
        PantographServerState runtime = actor.runtime(context);
        if (runtime != null) {
            actor.writeState(context, runtime.snapshot());
        }
    }

    @Override
    public void stopMoving(MovementContext context) {
        if (context.world == null || context.world.isClientSide || context.localPos == null) {
            return;
        }
        PantographActorState actor = PantographActorState.of(context);
        PantographServerState runtime = actor.runtime(context);
        if (runtime == null) {
            return;
        }
        PantographControllerSnapshot snapshot = runtime.snapshot();
        boolean raised = runtime.isRaisedCommand();
        CompoundTag nbt = actor.writeBackNbt(context, snapshot, raised);
        context.blockEntityData = nbt;
        actor.writeState(context, snapshot);

        AbstractContraptionEntity contraption = context.contraption == null
                ? null : context.contraption.entity;
        if (contraption != null && context.state != null) {
            BlockState state = context.state;
            if (state.hasProperty(PantographBlock.OPEN)) {
                state = state.setValue(PantographBlock.OPEN, raised);
            }
            contraption.setBlock(context.localPos, new StructureBlockInfo(context.localPos, state, nbt));
        }
    }

    @Override
    public void writeExtraData(MovementContext context) {
        if (context.world == null || context.world.isClientSide) {
            return;
        }
        PantographActorState actor = PantographActorState.of(context);
        PantographServerState runtime = actor.runtime(context);
        if (runtime != null) {
            actor.writeState(context, runtime.snapshot());
        }
    }

    /** The client package renders contraption actors through {@link PantographMovementRendering}. */
    @Override
    public boolean disableBlockEntityRendering() {
        return true;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void renderInContraption(MovementContext context, VirtualRenderWorld renderWorld,
                                    ContraptionMatrices matrices, MultiBufferSource buffer) {
        var renderer = PantographMovementRendering.renderer();
        if (renderer != null) renderer.renderInContraption(context, renderWorld, matrices, buffer);
    }
}
