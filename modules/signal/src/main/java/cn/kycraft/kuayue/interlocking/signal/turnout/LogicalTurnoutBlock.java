package cn.kycraft.kuayue.interlocking.signal.turnout;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.simibubi.create.foundation.block.IBE;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

public class LogicalTurnoutBlock extends Block implements IBE<LogicalTurnoutBlockEntity> {
    public LogicalTurnoutBlock(Properties pProperties) {
        super(pProperties.noOcclusion());
    }

    @Override
    public Class<LogicalTurnoutBlockEntity> getBlockEntityClass() {
        return LogicalTurnoutBlockEntity.class;
    }

    @Override
    public BlockEntityType<LogicalTurnoutBlockEntity> getBlockEntityType() {
        return SignalModule.LOGICAL_TURNOUT.getBlockEntity().getEntry();
    }

    @Override
    public void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (!level.isClientSide
                && !state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof LogicalTurnoutBlockEntity be) be.detach();
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public RenderShape getRenderShape(BlockState pState) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return box(0, 0, 0, 16, 7, 16);
    }

    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(
            net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player p, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (!com.simibubi.create.AllItems.WRENCH.isIn(stack))
            return net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof LogicalTurnoutBlockEntity be)
            p.displayClientMessage(Component.literal(be.wrench(p.getUUID())), true);
        return net.minecraft.world.ItemInteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player p, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof LogicalTurnoutBlockEntity be))
            return InteractionResult.PASS;
        var m = be.turnout();
        var motor = m == null ? null : be.actuator(m);
        var stack = p.getMainHandItem();
        String info;
        if (m != null && be.slip && m.group().active() && !m.active()) info = "复式交分道岔　待安装心轨机";
        else if (m == null || !m.active()) info = "未关联轨道，请检查主机";
        else if (be.follower && !be.slip) info = "从机　请在本方向主机操作";
        else if (motor.cranked()) {
            if (p.isShiftKeyDown()) {
                motor.crank(false);
                if (!p.isCreative())
                    p.getInventory()
                            .placeItemBackInInventory(
                                    SignalModule.CRANK.getEntry().getDefaultInstance());
                info = "已取下手摇把";
            } else if (motor.damaged()) {
                motor.repair();
                info = "已检修，继续手摇至密贴";
            } else {
                be.turn();
                info = "手摇　" + motor.stroke() + " / " + PointMachine.END;
            }
        } else if (stack.is(SignalModule.CRANK.getEntry())) {
            motor.crank(true);
            if (!p.isCreative()) stack.shrink(1);
            info = "已插入手摇把　按住右键手摇，潜行右键取下";
        } else
            info =
                    be.role()
                            + "　"
                            + (motor.damaged()
                                    ? "挤岔损坏"
                                    : motor.moving()
                                            ? "转换中"
                                            : switch (motor.proof()) {
                                                case NORMAL -> "定位";
                                                case REVERSE -> "反位";
                                                case UNKNOWN -> "失表示";
                                            })
                            + (motor.locked() ? "　锁闭" : "　解锁");
        p.displayClientMessage(Component.literal(info), true);
        return InteractionResult.SUCCESS;
    }
}
