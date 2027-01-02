package cn.kycraft.kuayue.overhead_line.pantograph.movement;

import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import cn.kycraft.kuayue.overhead_line.pantograph.config.PantographConfig;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.PantographLocalFrame;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographFrames;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographServerState;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographStateNbt;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import cn.kycraft.kuayue.overhead_line.pantograph.network.PantographSyncTracker;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Per-actor runtime holder stored in {@link MovementContext#temporaryData}. It builds a fresh
 * {@link PantographServerState} from the persisted motion state,
 * and keeps the actor's {@code Data} compound and the contraption block NBT up to date.
 *
 * <p>All transient runtime state (contact query, power port, sync tracker) is recreated on load,
 * so nothing stale survives a save/reload or re-assembly.</p>
 */
final class PantographActorState {
    @Nullable
    PantographServerState runtime;
    final PantographSyncTracker syncTracker = new PantographSyncTracker();

    static PantographActorState of(MovementContext context) {
        if (context.temporaryData instanceof PantographActorState state) {
            return state;
        }
        PantographActorState state = new PantographActorState();
        context.temporaryData = state;
        return state;
    }

    /**
     * Returns the live runtime, lazily creating it from persisted data. Returns {@code null} while
     * the actor lacks a position or is not on the logical server; the caller then keeps the
     * legacy block-state behaviour.
     */
    @Nullable
    PantographServerState runtime(MovementContext context) {
        if (runtime != null) {
            return runtime;
        }
        if (!(context.world instanceof ServerLevel level) || context.localPos == null) {
            return null;
        }
        PantographControllerSnapshot restored = restoredSnapshot(context);
        PantographIdentity identity = PantographIdentity.train(level.dimension(), context.localPos,
                entityId(context));
        PantographServerState created = new PantographServerState(PantographConfig.HXD3D, identity, level.dimension(),
                restored);
        created.setRaised(readRaised(context, restored));
        runtime = created;
        syncTracker.reset();
        return runtime;
    }

    void writeState(MovementContext context, PantographControllerSnapshot snapshot) {
        PantographStateNbt.writeTo(context.data, snapshot);
        context.data.putBoolean(PantographStateNbt.RAISE_COMMAND, snapshot.raisedCommand());
    }

    /** Builds the block entity NBT that a disassembled pantograph item/block will receive. */
    CompoundTag writeBackNbt(MovementContext context, PantographControllerSnapshot snapshot, boolean raised) {
        return mergeBlockEntityNbt(context.blockEntityData, snapshot, raised);
    }

    /**
     * Pure NBT transformation used in both directions between a contraption actor and a placed
     * block entity:
     * <ul>
     *     <li>assembly: {@code existing} is the block entity NBT captured by the contraption and
     *     the actor inherits raise command, mechanical snapshot from it;</li>
     *     <li>disassembly: {@code existing} is the actor's latest block entity NBT and the written
     *     compound is what the block entity loads after placement.</li>
     * </ul>
     * Unrelated block entity tags are preserved; the pantograph fields are always overwritten with
     * the live values.
     */
    static CompoundTag mergeBlockEntityNbt(@Nullable CompoundTag existing,
                                           PantographControllerSnapshot snapshot, boolean raised) {
        CompoundTag nbt = existing == null ? new CompoundTag() : existing.copy();
        nbt.putBoolean(PantographStateNbt.RAISE_COMMAND, raised);
        PantographStateNbt.writeTo(nbt, snapshot.detached());
        return nbt;
    }

    PantographLocalFrame frame(MovementContext context) {
        return frameFor(context);
    }

    /** World frame of the actor, rotated and translated by the contraption entity. */
    static PantographLocalFrame frameFor(MovementContext context) {
        BlockPos localPos = context.localPos;
        BlockState state = context.state;
        AbstractContraptionEntity entity = context.contraption == null ? null : context.contraption.entity;
        Vec3 corner = new Vec3(localPos.getX(), localPos.getY(), localPos.getZ());
        if (entity == null) {
            // No entity: treat local block coordinates as world coordinates.
            return PantographFrames.forContraption(PantographFrames.local(state), corner,
                    new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
        }
        float partialTicks = 1.0f;
        Vec3 origin = entity.toGlobalVector(corner, partialTicks);
        Vec3 right = entity.toGlobalVector(corner.add(1.0, 0.0, 0.0), partialTicks).subtract(origin);
        Vec3 up = entity.toGlobalVector(corner.add(0.0, 1.0, 0.0), partialTicks).subtract(origin);
        Vec3 forward = entity.toGlobalVector(corner.add(0.0, 0.0, 1.0), partialTicks).subtract(origin);
        // Pure translation is already handled by origin; the axes only carry the rotation.
        return PantographFrames.forContraption(PantographFrames.local(state), origin, right, up, forward);
    }

    @Nullable
    private static PantographControllerSnapshot restoredSnapshot(MovementContext context) {
        PantographControllerSnapshot snapshot = context.blockEntityData == null
                ? null : PantographStateNbt.readFrom(context.blockEntityData);
        if (snapshot == null) {
            snapshot = PantographStateNbt.readFrom(context.data);
        }
        return snapshot;
    }

    private static boolean readRaised(MovementContext context,
                                      @Nullable PantographControllerSnapshot restored) {
        if (context.data.contains(PantographStateNbt.RAISE_COMMAND, CompoundTag.TAG_BYTE)) {
            return context.data.getBoolean(PantographStateNbt.RAISE_COMMAND);
        }
        if (context.blockEntityData != null
                && context.blockEntityData.contains(PantographStateNbt.RAISE_COMMAND, CompoundTag.TAG_BYTE)) {
            return context.blockEntityData.getBoolean(PantographStateNbt.RAISE_COMMAND);
        }
        if (context.state != null && context.state.hasProperty(PantographBlock.OPEN)) {
            return context.state.getValue(PantographBlock.OPEN);
        }
        return restored != null && restored.raisedCommand();
    }

    private static int entityId(MovementContext context) {
        return context.contraption != null && context.contraption.entity != null
                ? context.contraption.entity.getId() : -1;
    }
}
