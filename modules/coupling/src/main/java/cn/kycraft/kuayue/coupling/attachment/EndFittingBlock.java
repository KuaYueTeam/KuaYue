package cn.kycraft.kuayue.coupling.attachment;

import cn.kycraft.kuayue.coupling.conductor.ConductorCandidateRegistry;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

public final class EndFittingBlock extends Block implements EntityBlock, IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty DUAL = BooleanProperty.create("dual");
    public static final BooleanProperty LINKED = BooleanProperty.create("linked");
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    public static final BooleanProperty OTHER_OPEN = BooleanProperty.create("other_open");
    public final TrainLine line;
    Item single;

    public EndFittingBlock(TrainLine line) {
        super(Properties.of().strength(2).noOcclusion().noLootTable().sound(SoundType.METAL));
        this.line = line;
        registerDefaultState(
                defaultBlockState()
                        .setValue(FACING, Direction.NORTH)
                        .setValue(DUAL, false)
                        .setValue(LINKED, false)
                        .setValue(OPEN, !line.electrical())
                        .setValue(OTHER_OPEN, !line.electrical()));
    }

    @Override
    public ItemStack getCloneItemStack(
            BlockState state, HitResult hit, LevelReader level, BlockPos pos, Player player) {
        if (level.getBlockEntity(pos) instanceof FittingEntity mount) {
            var port = mount.port(aimed(state, pos, hit.getLocation()));
            if (port != null) return item(port);
        }
        return new ItemStack(single);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, DUAL, LINKED, OPEN, OTHER_OPEN);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FittingEntity(pos, state);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation r) {
        return state.setValue(FACING, r.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror m) {
        return rotate(state, m.getRotation(state.getValue(FACING)));
    }

    public static EndFittingBlock of(TrainLine line) {
        return (EndFittingBlock) BuiltInRegistries.BLOCK.get(line.id());
    }

    public static boolean accepts(BlockState existing, TrainLine line) {
        return existing.getBlock() instanceof EndFittingBlock block && block.line.fits(line);
    }

    private static ItemStack item(EndPort port) {
        return new ItemStack(of(port.line()).single);
    }

    public static boolean supported(Level level, BlockPos pos, TrainLine line) {
        var state = level.getBlockState(pos);
        return !state.isAir()
                && !state.liquid()
                && !(state.getBlock() instanceof EndFittingBlock)
                && (!line.mechanical()
                        || EndLayout.of(state) == null
                                && ConductorCandidateRegistry.getProvider(state) == null);
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext c) {
        var direction = state.getValue(FACING);
        var shape = halfShape(direction);
        return state.getValue(DUAL) ? Shapes.or(shape, halfShape(direction.getOpposite())) : shape;
    }

    private VoxelShape halfShape(Direction out) {
        double length = line.mechanical() ? 8 : line.valve() ? 6.5 : 4.5;
        double a = out.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 0 : 16 - length;
        double b = a + length;
        double bottom = line.valve() ? 0 : 5;
        return out.getAxis() == Direction.Axis.X
                ? box(a, bottom, 5, b, 12, 11)
                : box(5, bottom, a, 11, 12, b);
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            Direction side,
            BlockState neighbor,
            LevelAccessor level,
            BlockPos pos,
            BlockPos other) {
        if (side.getAxis() == state.getValue(FACING).getAxis()) level.scheduleTick(pos, this, 1);
        return state;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        var facing = state.getValue(FACING);
        for (var side : new Direction[] {facing, facing.getOpposite()}) {
            if (!(level.getBlockEntity(pos) instanceof FittingEntity mount)) break;
            var port = mount.port(side);
            if (port != null && !supported(level, pos.relative(side.getOpposite()), port.line())) {
                mount.take(side, false);
                popResource(level, pos, item(port));
            } else if (FittingEntity.cleanOrphan(
                    port,
                    mount.port(side.getOpposite()),
                    () -> popResource(level, pos, new ItemStack(EndFittings.CABLE.get())))) {
                mount.portsChanged();
            }
        }
    }

    public static Direction aimed(BlockState state, BlockPos pos, Vec3 hit) {
        var face = state.getValue(FACING);
        return state.getValue(DUAL)
                        && hit.subtract(Vec3.atCenterOf(pos))
                                        .dot(Vec3.atLowerCornerOf(face.getNormal()))
                                > 0
                ? face.getOpposite()
                : face;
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
        if (hand == InteractionHand.MAIN_HAND
                && !line.mechanical()
                && stack.is(EndFittings.CABLE.get())) {
            if (!l.isClientSide)
                PortInteraction.operate(
                        player, SocketHit.fixed(l, p, aimed(s, p, hit.getLocation()), hit.getLocation()));
            return ItemInteractionResult.sidedSuccess(l.isClientSide);
        }
        return stack.isEmpty()
                ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
                : ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (line.mechanical()) return InteractionResult.PASS;
        if (!level.isClientSide)
            PortInteraction.operate(
                    player, SocketHit.fixed(level, pos, aimed(state, pos, hit.getLocation()), hit.getLocation()));
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static Component name(EndPort port) {
        return Component.translatable("block.kuayue." + port.line().id().getPath());
    }

    public static Component status(EndPort port, EndPort other) {
        boolean joined = port.coupled(other);
        var msg = name(port).copy();
        if (joined && !port.line().equals(other.line())) {
            msg.append(" ↔ ").append(name(other));
            msg.append(
                    Component.translatable(
                            port.line().valve()
                                    ? "gui.kuayue.end_fitting.crossed"
                                    : "gui.kuayue.end_fitting.inactive"));
        } else
            msg.append(
                    Component.translatable(
                            joined
                                    ? "gui.kuayue.end_fitting.joined"
                                    : "gui.kuayue.end_fitting.detached"));
        if (port.line().valve()) {
            msg.append(
                    Component.translatable(
                            port.open()
                                    ? "gui.kuayue.end_fitting.open"
                                    : "gui.kuayue.end_fitting.closed"));
            if (joined && !other.open())
                msg.append(Component.translatable("gui.kuayue.end_fitting.peer_closed"));
        }
        if (port.line().electrical() && !joined)
            msg.append(
                    Component.translatable(
                            port.exposed()
                                    ? "gui.kuayue.end_fitting.cover_open"
                                    : "gui.kuayue.end_fitting.cover_closed"));
        return msg;
    }

    @Override
    public InteractionResult onWrenched(BlockState s, UseOnContext context) {
        if (!line.mechanical()) return InteractionResult.PASS;
        return onSneakWrenched(s, context);
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState s, UseOnContext context) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        if (!level.isClientSide
                && context.getPlayer() != null
                && level.getBlockEntity(pos) instanceof FittingEntity mount) {
            var port = mount.take(aimed(s, pos, context.getClickLocation()), false);
            if (port != null)
                context.getPlayer().getInventory().placeItemBackInInventory(item(port));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static void dropCable(Level level, BlockPos pos, EndPort... ports) {
        if (level.isClientSide) return;
        for (var port : ports) {
            if (port == null) continue;
            int cables = port.drainRefundableCables();
            for (int i = 0; i < cables; i++) {
                popResource(level, pos, new ItemStack(EndFittings.CABLE.get()));
            }
        }
    }

    @Override
    protected void onRemove(
            BlockState s, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!s.is(next.getBlock())
                && !level.isClientSide
                && !moving
                && level.getBlockEntity(pos) instanceof FittingEntity mount) {
            var dir = s.getValue(FACING);
            dropCable(level, pos, mount.port(dir), mount.port(dir.getOpposite()));
            for (var face : new Direction[] {dir, dir.getOpposite()})
                if (mount.port(face) != null) popResource(level, pos, item(mount.port(face)));
        }
        super.onRemove(s, level, pos, next, moving);
    }
}
