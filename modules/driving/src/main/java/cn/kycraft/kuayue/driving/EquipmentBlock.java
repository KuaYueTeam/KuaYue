package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.registration.lattice.equipment.*;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;

/** A standalone unit is a sealed one-device mount. Racks expose their mounting space. */
public abstract class EquipmentBlock extends Block
        implements EntityBlock, DeviceContainer, IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private final DeviceContainerReg layout;

    protected EquipmentBlock(Properties properties, DeviceContainerReg layout) {
        super(properties);
        this.layout = layout;
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    public DeviceContainerReg deviceLayout() {
        return layout;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public void setPlacedBy(
            Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.isClientSide
                || !(level.getBlockEntity(pos) instanceof DeviceContainerEntity host)) return;
        if (layout.fixed() != null) host.devices().insert(0, stack.copyWithCount(1));
        else {
            var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (data.contains("Rack"))
                host.devices().read(data.getCompound("Rack"), level.registryAccess());
        }
        host.devicesChanged();
        // Creative useOn restores the count on the old stack after this callback. Move
        // the actual device or packed rack out of the hand, rather than shrinking it.
        if (placer instanceof ServerPlayer player && player.hasInfiniteMaterials()
                && (layout.fixed() != null || stack.getOrDefault(DataComponents.CUSTOM_DATA,
                        CustomData.EMPTY).contains("Rack"))) {
            for (var hand : InteractionHand.values()) {
                if (player.getItemInHand(hand) == stack)
                    player.setItemInHand(hand, ItemStack.EMPTY);
            }
        }
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (!(level instanceof ServerLevel server)
                || layout.fixed() != null && !layout.fixed().ticksInWorld()) return null;
        return (world, pos, block, entity) -> {
            if (entity instanceof DeviceContainerEntity host
                    && host.devices().needsWorldTick()
                    && cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(
                                    entity)
                            == null
                    && host.devices().worldTick(server, pos)) host.devicesChanged();
        };
    }

    public int row(BlockPos pos, BlockHitResult hit) {
        double y = hit.getLocation().y - pos.getY();
        return Math.clamp((int) ((.90 - y) * deviceSlots() / .80), 0, deviceSlots() - 1);
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack held,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        if (!(held.getItem() instanceof DeviceReg.Carrier carrier))
            return held.isEmpty()
                    ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
                    : ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (layout.fixed() != null
                || carrier.type().role() != layout.role())
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (!player.mayBuild()) return ItemInteractionResult.FAIL;
        if (!level.isClientSide
                && level.getBlockEntity(pos) instanceof DeviceContainerEntity host) {
            if (hit.getDirection() != state.getValue(FACING)
                    || cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(
                            level.getBlockEntity(pos)) != null) {
                if (player instanceof ServerPlayer server) EquipmentMenu.open(server, pos);
                return ItemInteractionResult.SUCCESS;
            }
            try {
                host.devices().install(row(pos, hit), held);
                host.devicesChanged();
            } catch (IllegalArgumentException ex) {
                player.displayClientMessage(Component.literal(ex.getMessage()), true);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server) {
            if (player.mayBuild()
                    && hit.getDirection() == state.getValue(FACING)
                    && level.getBlockEntity(pos) instanceof DeviceContainerEntity host
                    && cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(
                                    level.getBlockEntity(pos))
                            == null) {
                var inventory = host.devices();
                int slot = inventory.origin(row(pos, hit));
                var unit =
                        inventory.entries().stream()
                                .filter(entry -> entry.slot() == slot)
                                .findFirst();
                if (unit.isPresent()) {
                    var toRight = state.getValue(FACING).getClockWise();
                    double horizontal =
                            hit.getLocation()
                                            .subtract(pos.getCenter())
                                            .dot(
                                                    net.minecraft.world.phys.Vec3.atLowerCornerOf(
                                                            toRight.getNormal()))
                                    + .5;
                    var runtime = inventory.stationaryRuntime(unit.get().id());
                    if (!player.isShiftKeyDown() && horizontal < .38 && !runtime.selector().isEmpty()) {
                        runtime.operate(player);
                        host.devicesChanged();
                        player.displayClientMessage(Component.literal(runtime.selector()), true);
                        return InteractionResult.SUCCESS;
                    }
                }
            }
            EquipmentMenu.open(server, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        notifyPlacement(state, level, pos, old, moving);
    }

    static void notifyPlacement(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        if (level.isClientSide || moving || old.is(state.getBlock())) return;
        var block = level.getBlockEntity(pos);
        if (block == null) return;
        var owner = cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(block);
        if (owner != null) MountedCabDevices.invalidate(owner.getFirst().carriage(owner.getSecond()));
    }

    static void detachFromCarrier(DeviceContainerEntity host) {
        if (!(host instanceof BlockEntity be)) return;
        var owner = cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(be);
        if (owner == null) return;
        var carriage = owner.getFirst().carriage(owner.getSecond());
        var monitors = carriage.getSystem(MonitorModule.DEVICE);
        for (var entry : host.devices().entries())
            monitors.detachDevice(owner.getSecond(), entry.id());
        if (be.getBlockState().getBlock() instanceof DeviceContainer container
                && container.controls())
            carriage.getSystem(CabModule.DEVICE).removeCab(host.controlIdentity());
        MountedCabDevices.invalidate(carriage);
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var player = context.getPlayer();
        if (player == null
                || !player.mayBuild()
                || !(level.getBlockEntity(pos) instanceof DeviceContainerEntity host))
            return InteractionResult.PASS;
        if (!level.isClientSide) {
            detachFromCarrier(host);
            host.devices().closeRuntimes();
            ItemStack stack;
            if (layout.fixed() != null) stack = host.devices().remove(0);
            else {
                stack = new ItemStack(this);
                var tag = new CompoundTag();
                host.devices().writeDisconnected(tag, level.registryAccess());
                host.devices().takeLoose();
                var data = new CompoundTag();
                data.put("Rack", tag);
                stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
                for (int i = 0; i < deviceSlots(); i++) host.devices().remove(i);
            }
            level.removeBlock(pos, false);
            if (!stack.isEmpty()) player.getInventory().placeItemBackInInventory(stack);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!state.is(next.getBlock())
                && !moving
                && !level.isClientSide
                && level.getBlockEntity(pos) instanceof DeviceContainerEntity host) {
            detachFromCarrier(host);
            for (var loose : host.devices().takeLoose()) Block.popResource(level, pos, loose);
            for (int i = 0; i < deviceSlots(); i++)
                Block.popResource(level, pos, host.devices().remove(i));
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
