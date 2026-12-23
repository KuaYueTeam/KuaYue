package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.*;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

import java.util.*;

/** Two blocks, one wiring origin and one independently stored service catalogue. */
final class ServerRackBlock extends HorizontalDirectionalBlock implements EntityBlock {
    static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    static final IntegerProperty LIGHTS = IntegerProperty.create("lamps", 0, 3);
    private static final String SERVICE = "dmis";

    ServerRackBlock() {
        this(
                Properties.of()
                        .strength(3)
                        .noOcclusion()
                        .noLootTable()
                        .pushReaction(PushReaction.BLOCK));
    }

    private ServerRackBlock(Properties props) {
        super(props);
        registerDefaultState(
                stateDefinition
                        .any()
                        .setValue(HALF, DoubleBlockHalf.LOWER)
                        .setValue(FACING, Direction.NORTH)
                        .setValue(LIGHTS, 1));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return simpleCodec(ServerRackBlock::new);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, HALF, LIGHTS);
    }

    private static BlockPos origin(BlockState s, BlockPos pos) {
        return s.getValue(HALF) == DoubleBlockHalf.LOWER ? pos : pos.below();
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
    public BlockState getStateForPlacement(BlockPlaceContext c) {
        var l = c.getLevel();
        var p = c.getClickedPos();
        var tag = c.getItemInHand().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String originDim = tag.getString("Dim");
        if (!originDim.isEmpty() && !originDim.equals(l.dimension().location().toString())) {
            if (!l.isClientSide && c.getPlayer() != null) {
                say(c.getPlayer(), "服务器机柜暂不支持跨维度搬运");
            }
            return null;
        }
        if (l.isOutsideBuildHeight(p.above())
                || !l.getBlockState(p.above()).canBeReplaced(c)
                || TicketOfficeComputer.occupiedByTower(l, p)
                || TicketOfficeComputer.occupiedByTower(l, p.above())) return null;
        return defaultBlockState().setValue(FACING, c.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(Level l, BlockPos p, BlockState s, LivingEntity who, ItemStack item) {
        if (!(l instanceof ServerLevel world)) return;
        var tag = item.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String originDim = tag.getString("Dim");
        if (!originDim.isEmpty() && !originDim.equals(world.dimension().location().toString())) {
            if (who instanceof Player player) {
                say(player, "服务器机柜暂不支持跨维度搬运");
                if (!player.isCreative()) {
                    var restored = item.copyWithCount(1);
                    if (!player.addItem(restored)) player.drop(restored, false);
                }
            } else {
                popResource(world, p, item.copyWithCount(1));
            }
            world.removeBlock(p, false);
            return;
        }
        var transfer =
                tag.hasUUID("Rack") && tag.hasUUID("Move")
                        ? new ServerRacks.Transfer(tag.getUUID("Rack"), tag.getUUID("Move"))
                        : null;
        var r =
                ServerRacks.get(world)
                        .place(p, who == null ? new UUID(0, 0) : who.getUUID(), transfer);
        if (item.has(DataComponents.CUSTOM_NAME)) {
            String name = item.getHoverName().getString().strip();
            if (!name.isEmpty() && name.length() <= 48) r.rename(name);
        }
        l.setBlock(p.above(), s.setValue(HALF, DoubleBlockHalf.UPPER), 3);
    }

    private ItemStack transferItem(ServerLevel world, ServerRacks.Rack rack) {
        var item = new ItemStack(this);
        var transfer = rack.transfer();
        String dim = world.dimension().location().toString();
        CustomData.update(
                DataComponents.CUSTOM_DATA,
                item,
                t -> {
                    t.putUUID("Rack", transfer.id());
                    t.putUUID("Move", transfer.token());
                    t.putString("Dim", dim);
                });
        return item;
    }

    @Override
    public BlockState playerWillDestroy(Level l, BlockPos pos, BlockState s, Player player) {
        if (l instanceof ServerLevel world && player.isCreative()) {
            var book = ServerRacks.get(world);
            var r = book.at(pos);
            if (r != null) {
                var base = r.position();
                DeviceLinks.unlinkAll(l, base, r.wires());
                book.purge(world, r);
                var other = pos.equals(base) ? base.above() : base;
                if (l.getBlockState(other).is(this)) l.removeBlock(other, false);
            }
        }
        return super.playerWillDestroy(l, pos, s, player);
    }

    @Override
    protected void onRemove(BlockState s, Level l, BlockPos p, BlockState next, boolean moving) {
        if (!s.is(next.getBlock()) && l instanceof ServerLevel world) {
            var book = ServerRacks.get(world);
            var r = book.at(p);
            if (r != null) {
                var base = r.position();
                popResource(l, p, transferItem(world, r));
                DeviceLinks.unlinkAll(l, base, r.wires());
                book.remove(r);
                var other = p.equals(base) ? base.above() : base;
                if (l.getBlockState(other).is(this)) l.removeBlock(other, false);
            }
        }
        super.onRemove(s, l, p, next, moving);
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack,
            BlockState s,
            Level l,
            BlockPos p,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        if (!stack.is(ComputerHardware.SERVER_DISC.get()))
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (l instanceof ServerLevel world && l.getBlockEntity(origin(s, p)) instanceof Tile tile) {
            var r = ServerRacks.get(world).at(p);
            if (r == null || !r.permits(player.getUUID(), "admin") || player.isSpectator())
                say(player, "仅机柜管理员可安装服务");
            else if (player.isShiftKeyDown() && !r.installed().contains(SERVICE))
                say(player, "未安装 DMIS 中心系统");
            else if (player.isShiftKeyDown() && r.running(SERVICE)) say(player, "请先停机再卸载");
            else if (!player.getUUID().equals(tile.confirm)
                    || world.getGameTime() >= tile.deadline
                    || tile.removing != player.isShiftKeyDown()) {
                tile.removing = player.isShiftKeyDown();
                tile.confirm = player.getUUID();
                tile.deadline = world.getGameTime() + 160;
                say(
                        player,
                        tile.removing
                                ? "DMIS 中心系统 1.0 · 再次潜行使用安装盘确认卸载，保留原有数据"
                                : "DMIS 中心系统 1.0 · 再次使用安装盘确认安装，保留原有数据");
            } else if (tile.removing) {
                tile.confirm = null;
                r.uninstall(SERVICE);
                say(player, r.name() + " · DMIS 已卸载，数据已保留");
            } else {
                tile.confirm = null;
                r.install(SERVICE);
                say(player, r.name() + " · 已安装 DMIS 中心系统，潜行空手右击可启停");
            }
        }
        return ItemInteractionResult.sidedSuccess(l.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState s, Level l, BlockPos p, Player player, BlockHitResult hit) {
        if (l instanceof ServerLevel world) {
            var r = ServerRacks.get(world).at(p);
            if (r == null) return InteractionResult.PASS;
            if (player.isShiftKeyDown()
                    && !player.isSpectator()
                    && r.permits(player.getUUID(), "admin")
                    && r.installed().contains(SERVICE)) r.power(SERVICE, !r.running(SERVICE));
            say(
                    player,
                    r.name()
                            + " · "
                            + (r.installed().isEmpty()
                                    ? "未安装服务，请使用安装盘"
                                    : "DMIS "
                                            + (r.running(SERVICE) ? "运行中" : "已停止")
                                            + " · 潜行空手右击启停")
                            + " · 手接 "
                            + r.wires().size()
                            + " 台");
        }
        return InteractionResult.sidedSuccess(l.isClientSide);
    }

    private static void say(Player player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos p, BlockState state) {
        return new Tile(p, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState s, BlockEntityType<T> type) {
        if (level.isClientSide
                || s.getValue(HALF) == DoubleBlockHalf.UPPER
                || type != ComputerHardware.RACK_TILE.get()) return null;
        return (l, p, state, t) -> {
            if (l.getGameTime() % 5 != 0) return;
            var r = ServerRacks.get((ServerLevel) l).at(p);
            int lamp = r == null ? 0 : !r.running(SERVICE) ? 1 : r.busy(l.getGameTime()) ? 3 : 2;
            if (lamp != state.getValue(LIGHTS)) l.setBlock(p, state.setValue(LIGHTS, lamp), 2);
        };
    }

    static final class Tile extends BlockEntity implements DeviceLinkEndpoint {
        private boolean removing;
        private UUID confirm;
        private long deadline;

        Tile(BlockPos pos, BlockState state) {
            super(ComputerHardware.RACK_TILE.get(), pos, state);
        }

        private ServerRacks.Rack rack() {
            return level instanceof ServerLevel world
                    ? ServerRacks.get(world).at(worldPosition)
                    : null;
        }

        @Override
        public BlockPos wireOrigin(BlockPos hit) {
            return origin(getBlockState(), worldPosition);
        }

        @Override
        public BlockPos wireUpper(BlockPos origin) {
            return origin.above();
        }

        public Role linkRole() {
            return Role.SERVER_RACK;
        }

        public String linkLabel() {
            var r = rack();
            return r == null ? linkRole().title : r.name();
        }

        public boolean canLinkTo(DeviceLinkEndpoint other) {
            return other != null && other.linkRole() == Role.COMPUTER;
        }

        public boolean toggleLink(BlockPos pos, DeviceLinkEndpoint other) {
            var r = rack();
            if (r == null) return false;
            boolean add = !r.wires().contains(pos);
            r.wire(pos, add);
            return add;
        }

        public void unlink(BlockPos pos) {
            var r = rack();
            if (r != null) r.wire(pos, false);
        }

        public Collection<BlockPos> linkedPositions() {
            var r = rack();
            return r == null ? List.of() : r.wires();
        }
    }
}
