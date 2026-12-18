package cn.kycraft.kuayue.driving;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class EquipmentCabinetBlock extends Block implements EntityBlock, DeviceContainer {
    public EquipmentCabinetBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EquipmentCabinetBlockEntity(pos, state);
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(
            BlockState state,
            net.minecraft.world.level.Level level,
            BlockPos pos,
            net.minecraft.world.entity.player.Player player,
            net.minecraft.world.phys.BlockHitResult hit) {
        if (player instanceof net.minecraft.server.level.ServerPlayer server)
            EquipmentMenu.open(server, pos);
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(
            BlockState state,
            net.minecraft.world.level.Level level,
            BlockPos pos,
            BlockState next,
            boolean moving) {
        if (!state.is(next.getBlock())
                && !moving
                && !level.isClientSide
                && level.getBlockEntity(pos) instanceof DeviceContainerEntity container)
            for (int slot = 0; slot < container.devices().size(); slot++)
                net.minecraft.world.level.block.Block.popResource(
                        level, pos, container.devices().remove(slot));
        super.onRemove(state, level, pos, next, moving);
    }

    @Override
    public int deviceSlots() {
        return 4;
    }

    @Override
    public DeviceType.Role deviceRole() {
        return DeviceType.Role.EQUIPMENT;
    }
}
