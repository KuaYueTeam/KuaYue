package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;

import java.util.*;

/** Empty cells occupied by moving parts. Never replace a player block, fluid or unloaded cell. */
public final class WeightCell extends Block {
    record Part(BlockPos owner,AABB box) {}
    public record Hit(OverheadModelBlockEntity be,int group) {}
    // Integrated clients and servers update their indices on separate threads.
    private static final Map<BlockGetter,Map<BlockPos,List<Part>>> INDEX =
            Collections.synchronizedMap(new WeakHashMap<>());

    public WeightCell(Properties properties) {
        super(properties.noOcclusion().dynamicShape().noLootTable().strength(2,3600000)
                .pushReaction(PushReaction.BLOCK).replaceable().isViewBlocking((s,l,p)->false));
    }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

    private static List<Part> parts(BlockGetter level,BlockPos pos) {
        return INDEX.getOrDefault(level,Map.of()).getOrDefault(pos,List.of());
    }
    // Several independent assemblies can occupy a cell. Use the nearest ray hit,
    // never the insertion order, and do not redirect a stale hit to another block.
    static BlockPos miningOwner(List<Part> entries, Vec3 eye, Vec3 end) {
        BlockPos owner = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (Part part : entries) {
            Vec3 hit = part.box.contains(eye) ? eye : part.box.clip(eye, end).orElse(null);
            if (hit == null) continue;
            double distance = eye.distanceToSqr(hit);
            if (distance < nearest) {
                nearest = distance;
                owner = part.owner;
            }
        }
        return owner;
    }

    private static BlockPos miningOwner(BlockGetter level, BlockPos pos, Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1).scale(player.blockInteractionRange() + .1));
        BlockPos owner = miningOwner(parts(level, pos), eye, end);
        if (owner == null || !player.level().hasChunkAt(owner)
                || !(level.getBlockEntity(owner) instanceof OverheadModelBlockEntity be)
                || be.weight == null || level.getBlockState(owner).getBlock() instanceof WeightCell) return null;
        return owner;
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        BlockPos owner = miningOwner(level, pos, player);
        return owner == null ? 0 : level.getBlockState(owner).getDestroyProgress(player, level, owner);
    }

    static void breakOwner(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        BlockPos owner = miningOwner(level, pos, player);
        if (owner != null && level.mayInteract(player, owner)) {
            player.gameMode.destroyBlock(owner);
        }
    }

    public static Hit hit(Level level,BlockPos pos,Vec3 at) {
        for (Part part:parts(level,pos)) {
            if (part.box.inflate(.001).contains(at) && level.hasChunkAt(part.owner)
                    && level.getBlockEntity(part.owner) instanceof OverheadModelBlockEntity be && be.weight!=null)
                return new Hit(be, EndWeight.point(be, 1).distanceToSqr(at)
                        < EndWeight.point(be, 0).distanceToSqr(at) ? 1 : 0);
        }
        return null;
    }

    static VoxelShape shape(List<Part> entries, BlockPos pos) {
        if (entries.isEmpty()) return Shapes.empty();
        var cell = new AABB(pos);
        VoxelShape out = Shapes.empty();
        for (Part part : entries) {
            var clipped = part.box().intersect(cell);
            if (!(clipped.getXsize() > 1.0e-7 && clipped.getYsize() > 1.0e-7 && clipped.getZsize() > 1.0e-7))
                continue;
            out = Shapes.joinUnoptimized(out,
                    Shapes.create(clipped.move(-pos.getX(), -pos.getY(), -pos.getZ())), BooleanOp.OR);
        }
        return out;
    }

    public static VoxelShape shape(BlockGetter level,BlockPos pos,boolean collision) {
        return shape(parts(level,pos), pos);
    }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
        return Shapes.empty();
    }
    @Override protected VoxelShape getCollisionShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
        return Shapes.empty();
    }

    // The persisted cell itself is the cleanup record, including for saves predating this index.
    static void recover(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk) {
        chunk.findBlocks(state -> state.getBlock() instanceof WeightCell,
                (pos, state) -> level.scheduleTick(pos.immutable(), state.getBlock(), 20));
    }

    @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
        // end_weight_cell is retired: remove any legacy cell that survived an old save.
        level.removeBlock(pos,false);
    }

    static boolean orphaned(List<Part> indexed, java.util.function.BooleanSupplier restore) {
        return indexed.isEmpty() && !restore.getAsBoolean();
    }

    private static final Map<BlockGetter, Map<BlockPos, Set<BlockPos>>> OWNED =
            Collections.synchronizedMap(new WeakHashMap<>());

    static void publish(OverheadModelBlockEntity be,boolean remove) {
        Level level=be.getLevel();
        if (level==null || be.weight==null) return;
        var index=INDEX.computeIfAbsent(level,k->new java.util.concurrent.ConcurrentHashMap<>());
        var reverse=OWNED.computeIfAbsent(level,k->new HashMap<>());
        var owner=be.getBlockPos();
        var old=reverse.getOrDefault(owner, Set.of());
        for (var pos:old) index.get(pos).removeIf(part->part.owner.equals(owner));
        Set<BlockPos> current = new HashSet<>();
        if (remove) reverse.remove(owner);
        else {
            add(index, owner, WeightGeometry.bounds(be, Double.NaN), current);
            reverse.put(owner, current);
        }
        for (BlockPos pos:old) if (index.get(pos).isEmpty()) {
            index.remove(pos);
            if (level instanceof ServerLevel server && server.hasChunkAt(pos)
                    && server.getBlockState(pos).getBlock() instanceof WeightCell cell)
                server.scheduleTick(pos,cell,2);
        }
        if (!remove && level instanceof ServerLevel server) {
            // end_weight_cell blocks are retired; clean up any legacy placement instead of expanding the owner selection shape.
            var cleanup = new HashSet<>(old);
            cleanup.addAll(current);
            for (BlockPos pos : cleanup) {
                if (server.hasChunkAt(pos) && server.getBlockState(pos).getBlock() instanceof WeightCell)
                    server.removeBlock(pos,false);
            }
        }
    }
    static boolean conflicts(Level level,BlockPos owner,AABB bounds) {
        return conflicts(level, owner, bounds, null);
    }

    static boolean conflicts(Level level,BlockPos owner,AABB bounds,BlockPos ignoredBlock) {
        for (BlockPos cursor:BlockPos.betweenClosed(BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ),
                BlockPos.containing(bounds.maxX,bounds.maxY,bounds.maxZ))) {
            if (!level.hasChunkAt(cursor)) return true;
            for (var part:parts(level,cursor))
                if (!owner.equals(part.owner) && part.box.intersects(bounds)) return true;
            if (owner.equals(cursor) || (ignoredBlock != null && ignoredBlock.equals(cursor))) continue;
            var state=level.getBlockState(cursor);
            if (state.getBlock() instanceof WeightCell) continue;
            for (AABB box:state.getCollisionShape(level,cursor).toAabbs())
                if (box.move(cursor).intersects(bounds)) return true;
        }
        return false;
    }

    static void add(Map<BlockPos,List<Part>> index,BlockPos owner,AABB raw) {
        add(index, owner, raw, new HashSet<>());
    }

    static void add(Map<BlockPos,List<Part>> index,BlockPos owner,AABB raw,Set<BlockPos> current) {
        AABB bounds=raw;
        double lo=bounds.minY,hi=bounds.maxY;
        if (!(hi>lo && hi-lo<1024)) return;
        for (BlockPos cursor:BlockPos.betweenClosed(BlockPos.containing(bounds.minX,lo,bounds.minZ),
                BlockPos.containing(bounds.maxX,hi,bounds.maxZ))) {
            var pos=cursor.immutable();
            var cell=new AABB(pos);
            if (!bounds.intersects(cell)) continue;
            current.add(pos);
            index.computeIfAbsent(pos,k->new java.util.concurrent.CopyOnWriteArrayList<>())
                    .add(new Part(owner,bounds.intersect(cell)));
        }
    }
}
