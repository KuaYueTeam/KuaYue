package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.kuayue.overhead_line.wire.*;
import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import java.util.*;
import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator.Replacement;
import org.joml.Matrix4f;

@EventBusSubscriber(modid="kuayue")
public final class EndWeight {
    public enum Mode { EMPTY, SINGLE, DUAL }
    public static final String MODEL = "models/block/overhead_line/end_weight.geo.obj";
    private static final Gson GSON = new Gson();
    private static final ResourceLocation DATA = ResourceLocation.parse("kuayue:end_weight.json");
    private static final ResourceLocation STONE = ResourceLocation.parse("kuayue:weight_unit");
    private static final ResourceLocation IRON = ResourceLocation.parse("kuayue:weight_unit_steel");
    private static final Set<OverheadModelBlockEntity> ACTIVE = Collections.newSetFromMap(new WeakHashMap<>());
    private static Tension.Equipment defaults() {
        try (var stream = EndWeight.class.getResourceAsStream("/data/kuayue/end_weight.json")) {
            return GSON.fromJson(new java.io.InputStreamReader(Objects.requireNonNull(stream)), Tension.Equipment.class);
        } catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
    }
    public static Tension.Equipment equipment = defaults();
    public static Tension.Equipment displayed = equipment;
    public static void receive(String json) {
        displayed=Objects.requireNonNull(GSON.fromJson(json,Tension.Equipment.class));
    }
    @SubscribeEvent
    public static void sync(net.neoforged.neoforge.event.OnDatapackSyncEvent event) {
        var packet=new cn.kycraft.kuayue.overhead_line.network.HangerEditNetwork.Equipment(GSON.toJson(equipment));
        event.getRelevantPlayers().forEach(player ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet));
    }
    public Tension.Equipment config = equipment;
    public final Group[] groups = {new Group(), new Group()};
    public interface Grounding {
        boolean grounded(net.minecraft.world.level.Level level, BlockPos pillar);
        default boolean attachmentGrounded(net.minecraft.world.level.Level level,BlockPos pillar) {
            return grounded(level,pillar);
        }
    }
    public interface StrainInsulator {
        default double mechanicalRatingN() { return equipment.insulator(); }
        boolean electricallyIsolated();
    }
    public Mode mode() {
        return mode(groups[0].connected, groups[1].connected);
    }

    public static Mode mode(boolean contact, boolean messenger) {
        return Mode.values()[(contact?1:0)+(messenger?1:0)];
    }

    /** A graph edge reduced to the wire kinds it can carry for each side. */
    record Link(OverheadLineWireKind kind, boolean contact, boolean messenger) {}

    /** Whether a single edge belongs to the requested side (0 contact, 1 messenger). */
    static boolean connects(Link link, int group) {
        return group == 0
                ? link.kind() == OverheadLineWireKind.ELECTRONIC_WIRE && link.contact()
                : link.kind() == OverheadLineWireKind.OVERHEAD_LINE_WIRE && link.messenger();
    }

    static boolean linked(Collection<Link> links, int group) {
        for (Link link : links) if (connects(link, group)) return true;
        return false;
    }

    /** Applies the per-side wiring state; a side without its own wire stays EMPTY. */
    static boolean begin(Group g, Collection<Link> links, int group) {
        g.connected = linked(links, group);
        if (!g.connected) {
            g.status = "EMPTY";
            return false;
        }
        return true;
    }

    public static final class Group {
        public int count;
        public boolean steel, connected;
        public double reference, bottom=-1.1875, actual, horizontal, sag, length, mass, up, down, opposite;
        public String status="EMPTY";
        public int recommended=-1;
        public float yaw;
        private transient double animated=Double.NaN;
        private transient double previous;
        public double animate(double time) {
            if (!Double.isFinite(animated) || time<previous) animated=bottom;
            else animated+=(bottom-animated)*(1-Math.exp(-.35*(time-previous)));
            previous=time;
            return animated;
        }
        ItemStack stack() {
            return new ItemStack(BuiltInRegistries.ITEM.get(steel?IRON:STONE),count);
        }
    }

    private static final float ROD_X = 15.5f / 16;
    private static final float ROD_HEIGHT = 19f / 16;
    private static final float TRAY = 1f / 16;

    static float outletHeight(int index) {
        return index == 0 ? .75f : 1.5f;
    }

    static float rodHeight(int index, double bottom) {
        return (float)Math.clamp(outletHeight(index) - bottom, TRAY, ROD_HEIGHT);
    }

    static float trayHeight(int index, double bottom) {
        return TRAY * (rodHeight(index, bottom) / ROD_HEIGHT);
    }

    public int capacity(int index) {
        // Leave three pixels below the pulley and one for the tray.
        double space = outletHeight(index) - groups[index].bottom - 3.0 / 16 - TRAY;
        return Math.clamp((int)Math.floor(space / config.thickness()), 0, config.capacity());
    }

    private Matrix4f outlet(int index) {
        float z = index == 0 ? -.375f : .375f;
        return new Matrix4f().translate(ROD_X, 0, z)
                .rotateY((float) Math.toRadians(groups[index].yaw)).translate(-ROD_X, 0, -z);
    }

    public Vec3 outletPoint(Vec3 point) {
        var p = outlet(point.z < 0 ? 0 : 1).transformPosition((float)point.x, (float)point.y,
                (float)point.z, new org.joml.Vector3f());
        return new Vec3(p.x, p.y, p.z);
    }

    private static OverheadModelLayer part(String name, Matrix4f pose) {
        return new OverheadModelLayer(ResourceLocation.fromNamespaceAndPath("kuayue",
                "models/block/overhead_line/" + name + ".geo.obj"), pose);
    }

    /** OBJ parts retain the parent coordinate system. Only the loose units have their own origin. */
    public List<OverheadModelLayer> layers(Matrix4f root, double time) {
        var layers = new ArrayList<OverheadModelLayer>();
        layers.add(part("end_weight_mount", root));
        for (int i = 0; i < 2; i++) {
            String side = i == 0 ? "contact" : "messenger";
            Group g = groups[i];
            layers.add(part("end_weight_outlet_" + side, new Matrix4f(root).mul(outlet(i))));
            float top = outletHeight(i);
            float bottom = (float)g.animate(time);
            float height = rodHeight(i, bottom);
            float lift = bottom + height;
            float scale = height / ROD_HEIGHT;
            layers.add(part("end_weight_lift_" + side, new Matrix4f(root)
                    .translate(0, lift, 0).scale(1, scale, 1)));
            if (lift < top)
                layers.add(part("end_weight_rope_" + side, new Matrix4f(root)
                        .translate(0, lift, 0).scale(1, (top - lift) / top, 1)));
            for (int n = 0; n < g.count; n++) {
                float y = bottom + trayHeight(i, bottom) + (float)(n * config.thickness());
                layers.add(part(g.steel ? "weight_unit_steel" : "weight_unit",
                        new Matrix4f(root).translate(ROD_X, y, i == 0 ? -.375f : .375f)
                                .scale((float)(config.diameter() / .375), (float)(16 * config.thickness()),
                                        (float)(config.diameter() / .375))));
            }
        }
        return layers;
    }

    public void save(CompoundTag tag, boolean sync) {
        CompoundTag data=new CompoundTag();
        data.putInt("Version",1);
        if (sync) data.putString("Equipment",GSON.toJson(config));
        for (int i=0;i<2;i++) data.putString(i==0?"Contact":"Messenger",GSON.toJson(groups[i]));
        tag.put("EndWeight",data);
    }

    public void load(CompoundTag tag) {
        CompoundTag data=tag.getCompound("EndWeight");
        if (data.getInt("Version")!=1) return;
        if (data.contains("Equipment")) config=GSON.fromJson(data.getString("Equipment"),Tension.Equipment.class);
        for (int i=0;i<2;i++) {
            Group g=GSON.fromJson(data.getString(i==0?"Contact":"Messenger"),Group.class);
            if (g==null || g.count<0 || g.count>64 || !Double.isFinite(g.bottom+g.reference)) continue;
            g.animated=Math.max(groups[i].animated, g.bottom - g.down);
            g.previous=groups[i].previous;
            groups[i]=g;
        }
    }

    @SubscribeEvent
    public static void reload(AddReloadListenerEvent event) {
        event.addListener((ResourceManagerReloadListener) manager -> {
            try (var reader=manager.openAsReader(DATA)) {
                equipment=Objects.requireNonNull(GSON.fromJson(reader,Tension.Equipment.class));
                invalidate();
            } catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
        });
    }
    public static void invalidate() { CACHE.clear(); ACTIVE.forEach(EndWeight::schedule); }
    public static void schedule(OverheadModelBlockEntity be) {
        if (be.getLevel() instanceof ServerLevel level && !be.isRemoved() && level.hasChunkAt(be.getBlockPos()))
            level.scheduleTick(be.getBlockPos(),be.getBlockState().getBlock(),1);
    }
    public static void watch(OverheadModelBlockEntity be) {
        if (be.weight!=null && be.getLevel() instanceof ServerLevel level) {
            ACTIVE.add(be);
            CACHE.remove(level);
            schedule(be);
        }
    }
    public static void forget(OverheadModelBlockEntity be) {
        if (be.weight!=null) WeightCell.publish(be,true);
        if (be.getLevel() instanceof ServerLevel) ACTIVE.remove(be);
    }
    @SubscribeEvent
    public static void place(net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent event) { terrain(event); }
    @SubscribeEvent
    public static void broken(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event) { terrain(event); }
    private static void terrain(net.neoforged.neoforge.event.level.BlockEvent event) {
        if (!(event instanceof net.neoforged.neoforge.event.level.BlockEvent.BreakEvent ||
                event instanceof net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent)) return;
        for (var be:ACTIVE) if (event.getLevel()==be.getLevel() &&
                Math.abs(be.getBlockPos().getX()-event.getPos().getX())<=4 &&
                Math.abs(be.getBlockPos().getZ()-event.getPos().getZ())<=4) schedule(be);
    }
    @SubscribeEvent
    public static void loaded(net.neoforged.neoforge.event.level.ChunkEvent.Load event) { chunks(event); }
    @SubscribeEvent
    public static void unloaded(net.neoforged.neoforge.event.level.ChunkEvent.Unload event) { chunks(event); }
    private static void chunks(net.neoforged.neoforge.event.level.ChunkEvent event) {
        if (event.getLevel() instanceof ServerLevel level && CACHE.containsKey(level)) {
            var chunk=event.getChunk().getPos();
            if (CACHE.get(level).keySet().stream().anyMatch(p->chunk.equals(new net.minecraft.world.level.ChunkPos(p))))
                invalidate();
        }
    }

    public static boolean conflicts(net.minecraft.world.level.Level level,BlockPos pos,
                                    net.minecraft.world.level.block.state.BlockState state,
                                    OverheadModelPose.Adjustment edit) {
        var pose=((ModelledOverheadSupportBlock)state.getBlock()).modelPose(state,edit);
        for (int i=0;i<2;i++) {
            double z=i==0?-.375:.375;
            double top=i==0?.75:1.5;
            if (WeightCell.conflicts(level,pos,pose.transformBounds(
                    new AABB(.5,top-.19,z-.12,2.40,top+.19,z+.12)).move(pos))) return true;
            Vec3 p=pose.toWorld(pos,new Vec3(15.5/16,0,z));
            double r=equipment.diameter()/2;
            if (WeightCell.conflicts(level,pos,new AABB(p.x-r,p.y,p.z-r,p.x+r,p.y+top,p.z+r))) return true;
        }
        return false;
    }

    public static Vec3 point(OverheadModelBlockEntity be,int i) {
        var block=(ModelledOverheadSupportBlock)be.getBlockState().getBlock();
        return block.modelPose(be.getBlockState(),be.effectiveModelAdjustment()).toWorld(be.getBlockPos(),
                new Vec3(15.5/16,0,i==0?-.375:.375));
    }

    public String description(int i) {
        Group g=groups[i];
        var w=i==0?config.contact():config.messenger();
        double unit=g.steel?config.iron():config.stone();
        int n=Math.clamp((int)Math.floor((w.target()/Tension.G/config.ratio()-config.rod()-config.tray())/unit),0,config.capacity()-1);
        String recommendation=g.recommended>=0?""+g.recommended:!g.connected?"–":
                "无解(容量/载荷/行程) "+n+"→"+Math.round(config.ideal(g.steel,n))+" / "+(n+1)+"→"+Math.round(config.ideal(g.steel,n+1))+"N";
        return String.format(java.util.Locale.ROOT,
                "%s %s %s %s %d/建议%s  %.1f×%d=%.1f + %.1f=%.1f kg  K%.2f%n理论/实际/额定/对端 %.0f/%.0f/%.0f/%.0f N  线 %.1f kg %.1f m 弧垂 %.2f m 离地 ↑ ↓ %.2f %.2f %.2f m",
                i==0?"接触线":"承力索",mode(),g.status,g.steel?"铁":"石",g.count,recommendation,
                unit,g.count,unit*g.count,config.rod()+config.tray(),config.mass(g.steel,g.count),config.ratio(),
                config.ideal(g.steel,g.count),g.actual,w.target(),g.opposite,g.mass,g.length,g.sag,g.down,g.up,g.down);
    }

    public void drop(ServerLevel level,BlockPos pos) {
        for (Group g:groups) if (g.count>0) {
            ItemStack out=g.stack();
            g.count=0;
            Block.popResource(level,pos,out);
        }
    }
    @SubscribeEvent
    public static void use(PlayerInteractEvent.RightClickBlock event) {
        var level=event.getLevel();
        var player=event.getEntity();
        var pos=event.getPos();
        var remote=WeightCell.hit(level,pos,event.getHitVec().getLocation());
        if (remote!=null) pos=remote.be().getBlockPos();
        if (!(level.getBlockEntity(pos) instanceof OverheadModelBlockEntity be) || be.weight==null
                || player.isSpectator() || !player.mayBuild() || !level.mayInteract(player,pos)) return;
        var stack=event.getItemStack();
        var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
        boolean remove=stack.isEmpty() && player.isShiftKeyDown();
        if (!remove && !STONE.equals(id) && !IRON.equals(id)) return;
        Vec3 hit=event.getHitVec().getLocation();
        if (!level.isClientSide) {
            var eye=player.getEyePosition();
            var trace=level.clip(new net.minecraft.world.level.ClipContext(eye,
                    eye.add(hit.subtract(eye).scale(1.001)),net.minecraft.world.level.ClipContext.Block.OUTLINE,
                    net.minecraft.world.level.ClipContext.Fluid.NONE,player));
            if (trace.getType()!=HitResult.Type.BLOCK || !trace.getBlockPos().equals(event.getPos())
                    || trace.getLocation().distanceToSqr(hit)>.04) {
                event.setCanceled(true);
                return;
            }
        }
        if (player.getEyePosition().distanceTo(hit)>player.blockInteractionRange()+.1) return;
        int i=remote!=null?remote.group():hit.distanceToSqr(point(be,0))<=hit.distanceToSqr(point(be,1))?0:1;
        var g=be.weight.groups[i];
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide));
        if (level.isClientSide) return;
        if (be.lastWeightAction==level.getGameTime() && player.getUUID().equals(be.lastWeightPlayer)) return;
        be.lastWeightPlayer=player.getUUID();
        be.lastWeightAction=level.getGameTime();
        if (remove) {
            if (g.count==0) return;
            ItemStack out=g.stack().copyWithCount(1);
            g.count--;
            if (!player.getInventory().add(out)) player.drop(out,false);
        } else {
            boolean steel=IRON.equals(id);
            if (g.count>0 && g.steel!=steel || !stack.getComponentsPatch().isEmpty()) return;
            int limit=be.weight.capacity(i);
            int target=equipment.recommend(i==0?equipment.contact():equipment.messenger(),steel);
            if (player.isShiftKeyDown() && g.connected && target>g.count) limit=Math.min(limit,target);
            int n=Math.min(limit-g.count,player.isShiftKeyDown()?(player.isCreative()?limit:stack.getCount()):1);
            if (n<=0) return;
            g.steel=steel;
            g.count+=n;
            stack.consume(n,player);
        }
        be.weight.refreshPending=true;
        be.setChanged();
        invalidate();
        level.sendBlockUpdated(pos,be.getBlockState(),be.getBlockState(),2);
    }

    private transient boolean refreshPending;

    /** Physical attachment identity on a support for one counterweight side. */
    record AnchorKey(int group, BlockPos pos, String bone) {}
    /** One directed side graph edge; shared {@code id} pairs the forward and reverse traversals. */
    record SideEdge(Object id, AnchorKey to, OverheadLineConnection link, boolean loaded, Vec3 delta, int drops) {}
    @FunctionalInterface
    interface GeometryLookup {
        OverheadLineAnchors.Resolved resolve(OverheadLineEndpoint endpoint, OverheadLineWireKind kind);
    }
    record Stop(boolean stop, boolean doubleEnd, double opposite) {
        static final Stop STOP = new Stop(true, false, 0);
        static final Stop CONTINUE = new Stop(false, false, 0);
    }
    record Walk(String status, List<OverheadLineConnection> path, List<Tension.Span> spans,
                double spacing, Vec3 firstDelta, boolean doubleEnd, double opposite) {}

    private static AnchorKey key(int group, OverheadLineEndpoint endpoint) {
        String bone = group == 0
                ? (endpoint.contactBone() != null ? endpoint.contactBone() : endpoint.bone())
                : endpoint.bone();
        return new AnchorKey(group, endpoint.blockPos(), OverheadLineAnchors.canonicalBone(bone));
    }

    /**
     * Builds one side's physical-anchor graph. Nodes are attachment bones (so the left and right
     * C/C2 hangers stay independent), and every span is its own undirected edge. Wire existence is
     * kept separate from loaded geometry: a named span to an unloaded chunk still appears in the
     * graph with {@code loaded=false} instead of disappearing.
     */
    static Map<AnchorKey, List<SideEdge>> buildGraph(Collection<OverheadLineConnection> lines, int group,
                                                      GeometryLookup lookup, Set<OverheadLineConnection> paired) {
        Map<AnchorKey, List<SideEdge>> edges = new HashMap<>();
        for (var link : lines) {
            if (!link.from().named() || !link.to().named()) continue;
            boolean single = WirePairs.contact(link);
            boolean carries = group == 0 ? single : link.kind() == OverheadLineWireKind.OVERHEAD_LINE_WIRE;
            if (!carries) continue;
            var fromKey = key(group, link.from());
            var toKey = key(group, link.to());
            var a = lookup.resolve(link.from(), link.kind());
            var b = lookup.resolve(link.to(), link.kind());
            boolean loaded = a != null && b != null && a.primary() != null && b.primary() != null
                    && !(group == 1 && (a.contactOnly() || b.contactOnly()));
            Vec3 delta = loaded ? b.primary().subtract(a.primary()) : null;
            int drops = 0;
            if (loaded && link.installation() != null) {
                drops = OverheadLineAnchors.Span.between(a, b).restore(link.installation()).droppers().size();
                if (single && paired.contains(link)) {
                    var pins = new cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Endpoints(
                            a.primary(), b.primary(), a.primary(), b.primary());
                    drops = cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.dropperStations(pins).size();
                }
            }
            Object id = new Object();
            edges.computeIfAbsent(fromKey, k -> new ArrayList<>())
                    .add(new SideEdge(id, toKey, link, loaded, delta, drops));
            edges.computeIfAbsent(toKey, k -> new ArrayList<>())
                    .add(new SideEdge(id, fromKey, link, loaded, delta == null ? null : delta.reverse(), drops));
        }
        return edges;
    }

    private static AnchorKey startNode(Map<AnchorKey, List<SideEdge>> graph, int group, BlockPos pos) {
        var expected = new AnchorKey(group, pos, group == 0 ? OverheadLineAnchors.CONTACT_BONE
                : OverheadLineAnchors.MESSENGER_BONE);
        if (graph.containsKey(expected)) return expected;
        return graph.keySet().stream()
                .filter(node -> node.group() == group && node.pos().equals(pos))
                .sorted(Comparator.comparing(AnchorKey::bone))
                .findFirst().orElse(expected);
    }

    /** Follows one side from the counterweight along physical anchors and unique edge identities. */
    static Walk walk(Map<AnchorKey, List<SideEdge>> graph, AnchorKey start, int group,
                     java.util.function.Function<AnchorKey, Stop> terminal) {
        List<OverheadLineConnection> path = new ArrayList<>();
        List<Tension.Span> spans = new ArrayList<>();
        Set<AnchorKey> visited = new HashSet<>();
        double spacing = Double.POSITIVE_INFINITY;
        Vec3 firstDelta = null;
        AnchorKey at = start;
        Object previousEdge = null;
        while (true) {
            if (!visited.add(at) || visited.size() > 512)
                return new Walk("LOOP", path, spans, spacing, firstDelta, false, 0);
            SideEdge next = null;
            for (SideEdge edge : graph.getOrDefault(at, List.of())) {
                if (edge.id == previousEdge) continue;
                if (next != null) return new Walk("BRANCH", path, spans, spacing, firstDelta, false, 0);
                next = edge;
            }
            if (next == null) {
                if (!spans.isEmpty())
                    return new Walk(null, path, spans, spacing, firstDelta, false, 0);
                return new Walk("OPEN", path, spans, spacing, firstDelta, false, 0);
            }
            if (!next.loaded)
                return new Walk("UNLOADED", path, spans, spacing, firstDelta, false, 0);
            Vec3 v = next.delta;
            if (firstDelta == null) firstDelta = v;
            path.add(next.link);
            spans.add(new Tension.Span(v.horizontalDistance(), v.y));
            if (group == 0) spacing = Math.min(spacing, v.horizontalDistance() / (next.drops + 1));
            previousEdge = next.id;
            at = next.to;
            Stop stop = terminal.apply(at);
            if (stop.stop())
                return new Walk(null, path, spans, spacing, firstDelta, stop.doubleEnd(), stop.opposite());
        }
    }

    private static final Map<ServerLevel, Map<Integer, Map<AnchorKey, List<SideEdge>>>> CACHE =
            new WeakHashMap<>();
    private static Map<Integer, Map<AnchorKey, List<SideEdge>>> graph(ServerLevel level) {
        return CACHE.computeIfAbsent(level, l -> {
            var lines = OverheadLineSavedData.STORAGE.get(l.dimension()).connections(l.dimension()).toList();
            GeometryLookup lookup = (endpoint, kind) -> OverheadLineAnchors.resolveLoaded(l, endpoint, kind);
            var paired = new HashSet<>(WirePairs.match(lines, (endpoint, kind) -> {
                var resolved = OverheadLineAnchors.resolveLoaded(l, endpoint, kind);
                return resolved == null ? null : resolved.primary();
            }).values());
            Map<Integer, Map<AnchorKey, List<SideEdge>>> graphs = new HashMap<>();
            graphs.put(0, buildGraph(lines, 0, lookup, paired));
            graphs.put(1, buildGraph(lines, 1, lookup, paired));
            return graphs;
        });
    }

    public void update(ServerLevel level,OverheadModelBlockEntity be) {
        String before=GSON.toJson(this);
        config=equipment;
        // Consume once: persisting new lengths schedules another equipment update.
        boolean refresh=refreshPending;
        refreshPending=false;
        Map<OverheadLineConnection,Replacement> changes=new LinkedHashMap<>();
        for (int i=0;i<2;i++) {
            List<OverheadLineConnection> path=new ArrayList<>();
            calculate(level,be,i,path);
            Group g=groups[i];
            if (!refresh || !Tension.refreshable(g.actual)) continue;
            for (var link:path) {
                var old=link.installation();
                if (old==null) continue;
                var next=link;
                // Legacy compound links retain their stored dropper layout and both lengths.
                if (link.from().contactBone()==null && !link.straight()) {
                    var a=OverheadLineAnchors.resolveLoaded(level,link.from(),link.kind());
                    var b=OverheadLineAnchors.resolveLoaded(level,link.to(),link.kind());
                    if (a==null || b==null) continue;
                    var v=b.primary().subtract(a.primary());
                    double rest=Tension.restLength(new Tension.Span(v.horizontalDistance(),v.y),
                            g.horizontal,link.material().linearDensity(),link.material().axialStiffness());
                    if (!Double.isFinite(rest)) continue;
                    try {
                        next=new OverheadLineConnection(link.from(),link.to(),link.kind(),link.material(),
                                false,link.wireDia(),new Installation(rest,0,List.of()));
                    } catch (IllegalArgumentException invalidLength) {
                        continue;
                    }
                }
                if (!next.equals(link)) changes.put(link,new Replacement(link,next));
            }
        }
        if (!changes.isEmpty()) {
            OverheadLineSync.replaceAll(level,List.copyOf(changes.values()));
        }
        WeightCell.publish(be,false);
        if (!before.equals(GSON.toJson(this))) {
            be.setChanged();
            level.sendBlockUpdated(be.getBlockPos(),be.getBlockState(),be.getBlockState(),2);
        }
    }
    private void calculate(ServerLevel level,OverheadModelBlockEntity be,int i,List<OverheadLineConnection> path) {
        Group g=groups[i];
        Vec3 p=point(be,i);
        int y=be.getBlockPos().getY();
        double ceiling=p.y+outletHeight(i)-ROD_HEIGHT;
        var edit=be.hangerAdjustment();
        double floor=edit.setting(i==0?"heightC":"heightM");
        double ground=edit.setting(i==0?"measureC":"measureM")==1 ?
                ground(level,p,Math.max(p.y,ceiling),be.getBlockPos()):y-3;
        double range=Math.max(0,Math.min(config.travel(),ceiling-ground));
        // Limit the hanging length when there is no floor within the equipment's travel.
        ground=Math.max(ground,ceiling-config.travel());
        g.bottom=ground-y;
        // A newly placed floor must not be crossed during interpolation.
        if (Double.isFinite(g.animated)) g.animated=Math.max(g.animated,g.bottom);
        g.yaw=0;
        g.up=range;
        g.down=g.actual=g.horizontal=g.mass=g.sag=g.length=g.opposite=0;
        g.recommended=-1;
        g.status="EMPTY";
        var graph=graph(level).getOrDefault(i,Map.of());
        AnchorKey at=startNode(graph,i,be.getBlockPos());
        var edges=graph.getOrDefault(at,List.of());
        List<Link> wires=new ArrayList<>(edges.size());
        for (SideEdge edge:edges) wires.add(new Link(edge.link.kind(),i==0,i==1));
        if (!begin(g,wires,i)) { g.reference=0; g.yaw=0; return; }
        boolean active=edit.setting(i==0?"activeC":"activeM")==1;
        g.connected=active;
        var walk=walk(graph,at,i,node->{
            BlockPos pos=node.pos();
            if (!level.hasChunkAt(pos))
                return new Stop(false,false,0);
            if (level.getBlockEntity(pos) instanceof OverheadModelBlockEntity other && other.weight!=null) {
                if (other.hangerAdjustment().setting(i==0?"activeC":"activeM")==0) return Stop.STOP;
                Group end=other.weight.groups[i];
                return new Stop(true,true,config.ideal(end.steel,end.count));
            }
            var id=BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
            if (id.getNamespace().equals("kuayue") && Set.of("fixed_anchor","center_anchor").contains(id.getPath()))
                return Stop.STOP;
            return Stop.CONTINUE;
        });
        if (walk.status()!=null) { g.status=walk.status(); return; }
        Vec3 first=walk.firstDelta();
        if (first!=null) {
            double yaw=-Math.toDegrees(Math.atan2(first.z,first.x));
            var support=(ModelledOverheadSupportBlock)be.getBlockState().getBlock();
            g.yaw=edit.setting("auto")==1?(float)Math.clamp(net.minecraft.util.Mth.wrapDegrees(
                    yaw+support.modelYaw(be.getBlockState())+be.effectiveModelAdjustment().yawDegrees()),-12,12):0;
        }
        path.addAll(walk.path());
        List<Tension.Span> spans=walk.spans();
        double spacing=walk.spacing();
        boolean doubleEnd=walk.doubleEnd();
        g.opposite=walk.opposite();
        var wire=i==0?config.contact():config.messenger();
        double ideal=active?config.ideal(g.steel,g.count):doubleEnd?g.opposite:wire.target();
        if (range>0 && active) g.recommended=config.recommend(wire,g.steel);
        if (doubleEnd && Math.abs(g.opposite-ideal)>.01) { g.status="UNBALANCED / CENTER"; return; }
        double kg=wire.kgM()+(i==1?config.contact().kgM():0);
        var result=Tension.solve(spans,ideal,kg,spacing);
        if (result==null) { g.status="GEOMETRY"; return; }
        g.length=result.length();
        g.sag=result.sag();
        g.mass=g.length*wire.kgM();
        if (!active) {
            g.actual=ideal;
            g.horizontal=result.horizontal();
            g.status="FIXED";
            return;
        }
        if (g.reference<=0) g.reference=g.length/(1+wire.target()/wire.ea());
        double h=Tension.height(floor,config.ratio(),g.reference,g.length,ideal,wire,0);
        g.down=Math.clamp(h,0,range);
        g.up=range-g.down;
        g.bottom+=g.down;
        if (range<=0) g.status="BLOCKED";
        else if (h<=0) g.status="GROUND";
        else if (h>=range) g.status="LIMIT";
        else {
            g.actual=ideal;
            g.horizontal=result.horizontal();
            g.status=ideal<wire.min()?"LOW":ideal>Math.min(wire.max(),Math.min(config.rating(),config.insulator()))?"HIGH":"OK";
        }
        if (doubleEnd) g.status+=" / CENTER";
    }

    private double ground(ServerLevel level,Vec3 p,double ceiling,BlockPos owner) {
        double r=config.diameter()/2;
        int minY=Math.max(level.getMinBuildHeight(),(int)Math.floor(ceiling-config.travel()));
        for (int y=(int)Math.floor(ceiling);y>=minY;y--) {
            double best=Double.NEGATIVE_INFINITY;
            for (int x=(int)Math.floor(p.x-r);x<=Math.floor(p.x+r);x++)
                for (int z=(int)Math.floor(p.z-r);z<=Math.floor(p.z+r);z++) {
                    BlockPos pos=new BlockPos(x,y,z);
                    if (pos.equals(owner)) continue;
                    if (!level.hasChunkAt(pos)) return ceiling;
                    if (level.getBlockState(pos).getBlock() instanceof WeightCell) continue;
                    for (AABB b:level.getBlockState(pos).getCollisionShape(level,pos).toAabbs())
                        if (x+b.maxX>p.x-r && x+b.minX<p.x+r && z+b.maxZ>p.z-r && z+b.minZ<p.z+r)
                            best=Math.max(best,y+b.maxY);
                }
            if (Double.isFinite(best)) return best;
        }
        return Math.max(level.getMinBuildHeight(),ceiling-config.travel());
    }
}
