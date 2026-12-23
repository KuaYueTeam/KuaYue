package cn.kycraft.kuayue.coupling.attachment;

import static cn.kycraft.kuayue.coupling.attachment.EndFittingBlock.*;

import net.minecraft.core.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;

/** A pair is two facing halves of one line in a single gap, not a multi-line kit. */
public final class EndFittingItem extends Item {
    private final EndFittingBlock block;
    private final boolean pair;

    EndFittingItem(EndFittingBlock block, boolean pair) {
        super(new Properties());
        this.block = block;
        this.pair = pair;
        if (!pair) block.single = this;
    }

    public record Plan(BlockPos pos, Direction outward, boolean pair) {}

    public EndFittingBlock block() {
        return block;
    }

    public Plan target(UseOnContext context) {
        var level = context.getLevel();
        var face = context.getClickedFace();
        var support = context.getClickedPos();
        var pos = support.relative(face);
        if (accepts(level.getBlockState(support), block.line)) {
            pos = support;
            var existing = level.getBlockState(pos);
            face = existing.getValue(FACING).getOpposite();
        }
        return new Plan(pos, face, pair);
    }

    public Plan plan(UseOnContext context) {
        Plan plan = target(context);
        var level = context.getLevel();
        var pos = plan.pos();
        var face = plan.outward();
        var support = pos.relative(face.getOpposite());
        var target = level.getBlockState(pos);
        if (!face.getAxis().isHorizontal()
                || !supported(level, support, block.line)
                || !level.getWorldBorder().isWithinBounds(pos)) return null;
        if (pair && !supported(level, pos.relative(face), block.line)) return null;
        if (!target.isAir()
                && (pair
                        || !accepts(target, block.line)
                        || target.getValue(DUAL)
                        || target.getValue(FACING) != face.getOpposite())) return null;
        return new Plan(pos, face, pair);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var plan = plan(context);
        var player = context.getPlayer();
        var level = context.getLevel();
        if (plan == null
                || player == null
                || !player.mayUseItemAt(plan.pos(), plan.outward(), context.getItemInHand()))
            return InteractionResult.FAIL;
        if (!level.isClientSide) {
            var pos = plan.pos();
            if (level.getBlockState(pos).isAir()
                    && !level.setBlock(
                            pos, block.defaultBlockState().setValue(FACING, plan.outward()), 3))
                return InteractionResult.FAIL;
            if (!(level.getBlockEntity(pos) instanceof FittingEntity mount))
                return InteractionResult.FAIL;
            var port = new EndPort(block.line);
            mount.install(plan.outward(), port, block.line.mechanical());
            var peer = mount.port(plan.outward().getOpposite());
            if (peer != null && !peer.line().equals(port.line()))
                player.displayClientMessage(status(port, peer), true);
            if (pair)
                mount.install(
                        plan.outward().getOpposite(),
                        new EndPort(block.line),
                        block.line.mechanical());
            context.getItemInHand().consume(1, player);
            level.playSound(
                    null,
                    pos,
                    net.minecraft.sounds.SoundEvents.IRON_TRAPDOOR_CLOSE,
                    net.minecraft.sounds.SoundSource.BLOCKS,
                    .5f,
                    1.3f);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
