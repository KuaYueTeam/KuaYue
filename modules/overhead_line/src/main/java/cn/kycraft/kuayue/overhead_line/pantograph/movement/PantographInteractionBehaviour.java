package cn.kycraft.kuayue.overhead_line.pantograph.movement;

import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographServerState;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographStateNbt;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.apache.commons.lang3.tuple.MutablePair;

/**
 * Player interaction with a train-mounted pantograph: a plain right-click toggles the raise
 * command. The new command is applied immediately to the actor runtime, written into the
 * actor's persisted data and structure block info so a later disassembly keeps it, and
 * synchronised to tracking clients at once (so the command reacts even when the contraption is
 * stalled). Using a wrench is left to Create's normal contraption handling.
 */
public final class PantographInteractionBehaviour extends MovingInteractionBehaviour {
    public static final PantographInteractionBehaviour INSTANCE = new PantographInteractionBehaviour();

    private PantographInteractionBehaviour() {
    }

    @Override
    public boolean handlePlayerInteraction(Player player, InteractionHand activeHand, BlockPos localPos,
                                           AbstractContraptionEntity contraptionEntity) {
        if (AllItems.WRENCH.isIn(player.getItemInHand(activeHand))) {
            return false;
        }
        if (contraptionEntity.getContraption() == null) {
            return false;
        }
        MutablePair<StructureBlockInfo, MovementContext> actor =
                contraptionEntity.getContraption().getActorAt(localPos);
        if (actor == null || actor.left == null || actor.right == null) {
            return false;
        }
        StructureBlockInfo info = actor.left;
        if (!(info.state().getBlock() instanceof PantographBlock)) {
            return false;
        }
        if (player.level().isClientSide) {
            return true; // consume the interaction so Create sends the interaction packet
        }
        if (!(contraptionEntity.level() instanceof ServerLevel level)) {
            return true;
        }

        MovementContext context = actor.right;
        PantographActorState actorState = PantographActorState.of(context);
        PantographServerState runtime = actorState.runtime(context);
        boolean current = runtime != null
                ? runtime.isRaisedCommand()
                : info.state().hasProperty(PantographBlock.OPEN)
                        && info.state().getValue(PantographBlock.OPEN);
        boolean raised = !current;

        BlockState newState = info.state().hasProperty(PantographBlock.OPEN)
                ? info.state().setValue(PantographBlock.OPEN, raised)
                : info.state();
        CompoundTag nbt = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
        nbt.putBoolean(PantographStateNbt.RAISE_COMMAND, raised);

        if (runtime != null) {
            runtime.setRaised(raised);
            PantographControllerSnapshot snapshot = runtime.snapshot();
            PantographStateNbt.writeTo(nbt, snapshot);
            actorState.writeState(context, snapshot);
            contraptionEntity.setBlock(localPos, new StructureBlockInfo(info.pos(), newState, nbt));
            context.state = newState;
            context.blockEntityData = nbt;
            actorState.syncTracker.update(level, runtime.identity(), snapshot, runtime.wireRef(),
                    contraptionEntity);
        } else {
            // Legacy fallback: only the OPEN property / command is toggled.
            contraptionEntity.setBlock(localPos, new StructureBlockInfo(info.pos(), newState, nbt));
            context.state = newState;
            context.blockEntityData = nbt;
            context.data.putBoolean(PantographStateNbt.RAISE_COMMAND, raised);
        }
        return true;
    }
}
