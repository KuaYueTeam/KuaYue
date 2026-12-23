package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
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
    private record Part(BlockPos owner,int group,AABB box,boolean solid) {}
    public record Hit(OverheadModelBlockEntity be,int group) {}
    // Integrated clients and servers update their indices on separate threads.
    private static final Map<BlockGetter,Map<BlockPos,List<Part>>> INDEX =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final ResourceLocation ID=ResourceLocation.parse("kuayue:end_weight_cell");

    public WeightCell(Properties properties) {
        super(properties.noOcclusion().dynamicShape().noLootTable().strength(-1,3600000)
                .pushReaction(PushReaction.BLOCK).replaceable().isViewBlocking((s,l,p)->false));
    }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

    private static List<Part> parts(BlockGetter level,BlockPos pos) {
        return INDEX.getOrDefault(level,Map.of()).getOrDefault(pos,List.of());
    }
    public static Hit hit(Level level,BlockPos pos,Vec3 at) {
        for (Part part:parts(level,pos)) {
            if (part.box.inflate(.001).contains(at) && level.hasChunkAt(part.owner)
                    && level.getBlockEntity(part.owner) instanceof OverheadModelBlockEntity be && be.weight!=null)
                return new Hit(be,part.group);
        }
        return null;
    }

    public static VoxelShape shape(BlockGetter level,BlockPos pos,boolean collision) {
        VoxelShape out=Shapes.empty();
        for (Part part:parts(level,pos)) if (!collision || part.solid)
            out=Shapes.or(out,Shapes.create(part.box.move(-pos.getX(),-pos.getY(),-pos.getZ())));
        return out;
    }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
        return shape(level,pos,false);
    }
    @Override protected VoxelShape getCollisionShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
        return shape(level,pos,true);
    }

    @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
        if (parts(level,pos).isEmpty()) level.removeBlock(pos,false);
    }

    static void publish(OverheadModelBlockEntity be,boolean remove) {
        Level level=be.getLevel();
        if (level==null || be.weight==null) return;
        var index=INDEX.computeIfAbsent(level,k->new java.util.concurrent.ConcurrentHashMap<>());
        var owner=be.getBlockPos();
        Set<BlockPos> old=new HashSet<>();
        index.forEach((pos,list)->{
            if (list.removeIf(part->part.owner.equals(owner))) old.add(pos);
        });
        if (!remove) for (int i=0;i<2;i++) {
            var group=be.weight.groups[i];
            // Empty rods are visible and must accept the first weight.
            var p=EndWeight.point(be,i);
            double y=owner.getY()+group.bottom;
            double r=be.weight.config.diameter()/2;
            double height=EndWeight.rodHeight(i,group.bottom);
            add(index,owner,i,p,y,y+EndWeight.trayHeight(i,group.bottom)+group.count*be.weight.config.thickness(),r,true);
            add(index,owner,i,p,y,y+height,.038,true);
            add(index,owner,i,p,y+height,p.y+EndWeight.outletHeight(i),.035,false);
        }
        for (BlockPos pos:old) if (index.get(pos).isEmpty()) {
            index.remove(pos);
            if (level instanceof ServerLevel server && server.hasChunkAt(pos)
                    && server.getBlockState(pos).getBlock() instanceof WeightCell cell)
                server.scheduleTick(pos,cell,2);
        }
        if (!remove && level instanceof ServerLevel server) {
            Block cell=BuiltInRegistries.BLOCK.get(ID);
            for (var entry:index.entrySet()) {
                var pos=entry.getKey();
                if (entry.getValue().stream().anyMatch(part->part.owner.equals(owner)) && server.hasChunkAt(pos)
                        && server.getBlockState(pos).isAir() && cell instanceof WeightCell)
                    server.setBlock(pos,cell.defaultBlockState(),Block.UPDATE_CLIENTS);
            }
        }
    }
    static boolean conflicts(Level level,BlockPos owner,AABB bounds) {
        for (BlockPos cursor:BlockPos.betweenClosed(BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ),
                BlockPos.containing(bounds.maxX,bounds.maxY,bounds.maxZ))) {
            if (!level.hasChunkAt(cursor)) return true;
            for (var part:parts(level,cursor))
                if (!owner.equals(part.owner) && part.box.intersects(bounds)) return true;
            if (owner.equals(cursor)) continue;
            var state=level.getBlockState(cursor);
            if (state.getBlock() instanceof WeightCell) continue;
            for (AABB box:state.getCollisionShape(level,cursor).toAabbs())
                if (box.move(cursor).intersects(bounds)) return true;
        }
        return false;
    }

    private static void add(Map<BlockPos,List<Part>> index,BlockPos owner,int i,Vec3 p,
                            double lo,double hi,double r,boolean solid) {
        if (!(hi>lo && hi-lo<1024)) return;
        AABB bounds=new AABB(p.x-r,lo,p.z-r,p.x+r,hi,p.z+r);
        for (BlockPos cursor:BlockPos.betweenClosed(BlockPos.containing(bounds.minX,lo,bounds.minZ),
                BlockPos.containing(bounds.maxX,hi,bounds.maxZ))) {
            var pos=cursor.immutable();
            if (!bounds.intersects(new AABB(pos))) continue;
            index.computeIfAbsent(pos,k->new java.util.concurrent.CopyOnWriteArrayList<>()).add(new Part(owner,i,bounds.intersect(new AABB(pos)),solid));
        }
    }
}
