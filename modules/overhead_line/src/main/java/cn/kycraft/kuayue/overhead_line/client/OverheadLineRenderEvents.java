package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.render.CachedCurveRenderer;
import cn.kycraft.kuayue.overhead_line.render.RenderCurve;
import cn.kycraft.kuayue.overhead_line.render.WireMeshGenerator;
import cn.kycraft.kuayue.overhead_line.wire.ContactLines;
import cn.kycraft.kuayue.overhead_line.wire.IceUpdate;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineSync;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWirePlan;
import cn.kycraft.kuayue.overhead_line.wire.WireDroppers;
import cn.kycraft.kuayue.overhead_line.wire.WirePairs;
import cn.kycraft.kuayue.overhead_line.wire.WirePreviewNetwork;
import cn.kycraft.kuayue.overhead_line.wire.WireWeather;
import cn.kycraft.lattice.content.line.LineView;
import cn.kycraft.lattice.content.line.client.LineRenderers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class OverheadLineRenderEvents {
    private static final Map<OverheadLineConnection, InstalledWire> WIRES = new HashMap<>();
    private static ClientLevel renderedLevel;
    private static final Map<OverheadLineConnection, Droppers> DROPPERS = new HashMap<>();
    private static final java.util.Set<BlockPos> COMMITTED_HANGERS = new java.util.HashSet<>();
    // Packet handlers may run off the render thread; the next client tick drops these entries
    // before rendering, releasing both the old simulation and its generated mesh cache.
    private static final java.util.Set<OverheadLineConnection> REPLACED_WIRES =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final PairingCache PAIRING = new PairingCache();

    /** Pairing result cache keyed by the client connection revision and explicit pose invalidations. */
    static final class PairingCache {
        private Map<OverheadLineConnection, OverheadLineConnection> pairs = Map.of();
        private long revision = -1;
        private boolean dirty = true;

        void invalidate() { dirty = true; }

        void reset() {
            pairs = Map.of();
            revision = -1;
            dirty = true;
        }

        Map<OverheadLineConnection, OverheadLineConnection> get(long currentRevision,
                java.util.function.Supplier<Map<OverheadLineConnection, OverheadLineConnection>> compute) {
            if (dirty || revision != currentRevision) {
                pairs = compute.get();
                revision = currentRevision;
                dirty = false;
            }
            return pairs;
        }
    }

    private OverheadLineRenderEvents() {}

    /** Installs the watched-chunk ice receiver on the physical client. */
    @SubscribeEvent
    public static void registerIce(RegisterPayloadHandlersEvent event) {
        IceUpdate.onUpdate(ContactIceClient::receive);
    }

    /** Called after a final world-BE snapshot, never by GUI draft/slider changes. */
    public static void hangerCommitted(Level level, BlockPos pos) {
        if (level == Minecraft.getInstance().level) {
            COMMITTED_HANGERS.add(pos.immutable());
            PAIRING.invalidate();
        }
    }

    /** Called when the server replaces a connection's stored installation. */
    public static void wireReplaced(OverheadLineConnection previous) {
        REPLACED_WIRES.add(previous);
        PAIRING.invalidate();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (renderedLevel != level) {
            clearGeometry();
            renderedLevel = level;
        }
        if (level == null || minecraft.isPaused() || !level.tickRateManager().runsNormally()) return;

        var connections = OverheadLineSync.clientConnections();
        WIRES.keySet().retainAll(connections);
        if (!REPLACED_WIRES.isEmpty()) {
            WIRES.keySet().removeAll(REPLACED_WIRES);
            REPLACED_WIRES.clear();
        }
        // Forget only spans attached to a committed support. Their next construction uses the
        // final bone anchors and the original immutable installation, with no drag velocities.
        if (!COMMITTED_HANGERS.isEmpty()) {
            WIRES.keySet().removeIf(link -> COMMITTED_HANGERS.contains(link.from().blockPos())
                    || COMMITTED_HANGERS.contains(link.to().blockPos()));
            COMMITTED_HANGERS.clear();
        }
        // Resolve every named endpoint at most once per tick; pairing reuses these anchors.
        var anchorCache = new HashMap<OverheadLineEndpoint, Vec3>();
        var renderable = new ArrayList<OverheadLineConnection>();
        for (var link : connections) {
            var installation = link.installation();
            if (installation == null) {
                WIRES.remove(link);
                continue;
            }
            var from = OverheadLineAnchors.resolveLoaded(level, link.from(), link.kind());
            var to = OverheadLineAnchors.resolveLoaded(level, link.to(), link.kind());
            anchorCache.put(link.from(), from == null ? null : from.primary());
            anchorCache.put(link.to(), to == null ? null : to.primary());
            if (from == null || to == null) {
                WIRES.remove(link);
                continue;
            }
            renderable.add(link);
            // Every connection gets its own render plan, independent of same-arm pairing.
            var plan = OverheadLineWirePlan.of(link, from, to);
            if (plan == null) {
                // The installation is retained. Resume drawing when both poses resolve to valid pins.
                WIRES.remove(link);
                continue;
            }
            try {
                var installed = WIRES.get(link);
                if (installed != null && installed.plan.material() == plan.material()) {
                    installed.span.tick(plan.pins());
                    installed.plan = plan;
                } else {
                    var span = new WireSpanSimulation(plan.pins(), plan.installation(), plan.material(), link.straight());
                    installed = new InstalledWire(span, plan, link);
                    WIRES.put(link, installed);
                }
                installed.weather(level);
            } catch (IllegalArgumentException invalidPose) {
                WIRES.remove(link);
            }
        }
        ContactIceClient.endTick();
        // Pairing only feeds dropper geometry; it never filters WIRES above. Cache the pairing
        // by connection revision and support-pose commits; unloaded endpoints wait for reload.
        var pairs = PAIRING.get(OverheadLineSync.clientRevision(), () -> WirePairs.match(renderable,
                (endpoint, kind) -> {
                    if (anchorCache.containsKey(endpoint)) return anchorCache.get(endpoint);
                    var resolved = OverheadLineAnchors.resolveLoaded(level, endpoint, kind);
                    Vec3 value = resolved == null ? null : resolved.primary();
                    anchorCache.put(endpoint, value);
                    return value;
                }));
        DROPPERS.keySet().retainAll(pairs.keySet());
        pairs.forEach((top, bottom) -> {
            var upper = WIRES.get(top);
            var lower = WIRES.get(bottom);
            if (upper != null && lower != null) {
                var old = DROPPERS.get(top);
                if (old == null || old.upper != upper || old.lower != lower) {
                    DROPPERS.put(top, new Droppers(upper, lower, top.wireDia()));
                }
            } else DROPPERS.remove(top);
        });
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null || level != renderedLevel || WIRES.isEmpty()) return;

        double partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var buffers = minecraft.renderBuffers().bufferSource();
        var type = CachedCurveRenderer.renderType();
        var pose = event.getPoseStack().last();
        var camera = event.getCamera().getPosition();
        var frustum = event.getFrustum();
        boolean drew = false;
        try {
            for (var pair : DROPPERS.values()) {
                for (var curve : pair.meshes(partialTick)) {
                    if (!frustum.isVisible(curve.bounds())) continue;
                    drew = true;
                    CachedCurveRenderer.render(curve, pose, buffers.getBuffer(type), camera, level);
                }
            }
            for (var entry : WIRES.entrySet()) {
                for (var curve : entry.getValue().meshes(entry.getKey(), partialTick)) {
                    if (!frustum.isVisible(curve.bounds())) continue;
                    drew = true;
                    CachedCurveRenderer.render(curve, pose, buffers.getBuffer(type), camera, level);
                }
            }
        } finally {
            if (drew) buffers.endBatch(type);
        }
        boolean fittings = false;
        for (var entry : WIRES.entrySet()) {
            for (var mark : entry.getValue().runners) {
                if (!frustum.isVisible(new AABB(mark.point(), mark.point()).inflate(1.1))) continue;
                PhaseInsulatorRenderer.render(level, event.getPoseStack(), buffers.getBuffer(RenderType.cutout()),
                        camera, mark, entry.getKey().wireDia() / 2);
                fittings = true;
            }
        }
        if (fittings) buffers.endBatch(RenderType.cutout());
        boolean ice = false;
        for (var entry : WIRES.entrySet()) {
            var wire = entry.getValue();
            if (wire.primaryIce == null && wire.contactIce == null) continue;
            var geometry = wire.meshedGeometry;
            double radius = entry.getKey().wireDia() / 2;
            if (wire.primaryIce != null && wire.primaryIce.visible() && frustum.isVisible(wire.curves.getFirst().bounds().expandTowards(0, -.75, 0))) {
                wire.primaryIce.render(level, pose, buffers.getBuffer(WireIcicles.renderType()), camera,
                        partialTick, geometry.primary(), radius);
                ice = true;
            }
            if (wire.contactIce != null && wire.contactIce.visible()
                    && frustum.isVisible(wire.curves.get(1).bounds().expandTowards(0, -.75, 0))) {
                wire.contactIce.render(level, pose, buffers.getBuffer(WireIcicles.renderType()), camera,
                        partialTick, geometry.contact(), radius);
                ice = true;
            }
        }
        if (ice) buffers.endBatch(WireIcicles.renderType());
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == renderedLevel) {
            ContactIceClient.clear();
            clearGeometry();
        }
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        chunkChanged(event);
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() == renderedLevel) ContactIceClient.unload(event.getChunk().getPos().toLong());
        chunkChanged(event);
    }

    private static void chunkChanged(ChunkEvent event) {
        if (event.getLevel() == renderedLevel) PAIRING.invalidate();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ContactIceClient.clear();
        OverheadLineSync.clearClient();
        clearGeometry();
    }

    private static void clearGeometry() {
        WIRES.clear();
        DROPPERS.clear();
        COMMITTED_HANGERS.clear();
        REPLACED_WIRES.clear();
        PAIRING.reset();
        WirePreviewNetwork.clearClient();
        renderedLevel = null;
    }

    private static final class Droppers {
        private final InstalledWire upper, lower;
        private final double diameter;
        private WireSpanSimulation.Geometry lastUpper, lastLower;
        private List<RenderCurve> curves;

        Droppers(InstalledWire upper, InstalledWire lower, double diameter) {
            this.upper = upper;
            this.lower = lower;
            this.diameter = diameter;
        }

        List<RenderCurve> meshes(double partialTick) {
            var a = upper.span.interpolate(partialTick);
            var b = lower.span.interpolate(partialTick);
            if (a == lastUpper && b == lastLower) return curves;
            var top = a.primary();
            var bottom = b.primary();
            curves = new ArrayList<>();
            for (var segment : WireDroppers.segments(top, bottom)) {
                curves.add(WireMeshGenerator.generate(List.of(segment.from(), segment.to()),
                        OverheadLineMaterial.STEEL_WIRE.color(), diameter));
            }
            lastUpper = a;
            lastLower = b;
            return curves;
        }
    }

    private static final class InstalledWire {
        private final WireSpanSimulation span;
        private OverheadLineWirePlan plan;
        private WireSpanSimulation.Geometry meshedGeometry;
        private List<RenderCurve> curves;

        private final UUID carrier;
        private List<LineView.Mark> syncedMarks = List.of(), runners = List.of();
        private final long seed;
        private WireIcicles primaryIce, contactIce;

        private InstalledWire(WireSpanSimulation span, OverheadLineWirePlan plan, OverheadLineConnection link) {
            this.plan = plan;
            this.span = span;
            carrier = ContactLines.carries(link) ? ContactLines.id(link) : null;
            seed = link.from().blockPos().asLong() ^ Long.rotateLeft(link.to().blockPos().asLong(), 29)
                    ^ link.from().bone().hashCode() * 31L ^ link.kind().id().hashCode();
        }

        private void weather(ClientLevel level) {
            long time = level.getGameTime();
            var geometry = span.current();
            boolean combined = plan.pins().railway();
            if (carrier != null) {
                var contact = combined ? contactIce : primaryIce;
                var hits = ContactIceClient.broken(carrier);
                if (contact != null && !hits.isEmpty())
                    contact.breakRoots(hits, root -> WireIcicles.shards(level, root));
            }
            if ((time + seed) % WireIcicles.INTERVAL != 0) return;
            if (carrier != null) {
                var points = combined ? geometry.contact() : geometry.primary();
                var words = ContactIceClient.words(carrier);
                var contact = combined ? contactIce : primaryIce;
                // The server divides the settled arc into slots. Reuse that exact shape after a reload.
                if (contact == null && !words.isEmpty() && span.isSleeping()) contact = new WireIcicles(carrier, points);
                if (contact != null) {
                    contact.follow(time, points, words);
                    if (words.isEmpty() && !contact.visible()) contact = null;
                }
                if (combined) contactIce = contact;
                else primaryIce = contact;
            }
            // Messenger and non-contact cables retain their own unswept weather animation.
            if (carrier == null || combined) {
                if (primaryIce == null) {
                    if (!level.isRaining()) return;
                    primaryIce = new WireIcicles(plan.pins().from(), plan.pins().to(), seed);
                }
                primaryIce.update(time, geometry.primary(), pos -> WireWeather.snowing(level, pos));
                if (!level.isRaining() && !primaryIce.visible()) primaryIce = null;
            }
        }

        private List<RenderCurve> meshes(OverheadLineConnection link, double partialTick) {
            var geometry = span.interpolate(partialTick);
            var marks = carrier == null ? List.<LineView.Mark>of() : LineRenderers.marks(carrier);
            if (geometry != meshedGeometry || marks != syncedMarks) {
                if (marks != syncedMarks) {
                    syncedMarks = marks;
                    runners = marks.stream().filter(PhaseInsulatorRenderer::isRunner).toList();
                }
                var meshes = new ArrayList<RenderCurve>(2 + geometry.droppers().size());
                double wireDia = link.wireDia();
                for (var cable : plan.cables()) {
                    if (cable.contact()) {
                        // The contact cable only exists for a combined messenger+contact span.
                        if (geometry.contact().isEmpty()) continue;
                        meshes.add(WireMeshGenerator.generate(geometry.contact(), cable.material().color(), wireDia));
                        var droppers = plan.installation().droppers();
                        for (int i = 0; i < geometry.droppers().size(); i++) {
                            meshes.add(WireMeshGenerator.generate(dropperPath(geometry.droppers().get(i), droppers.get(i)),
                                    OverheadLineMaterial.STEEL_WIRE.color(), wireDia));
                        }
                    } else {
                        meshes.add(WireMeshGenerator.generate(geometry.primary(), cable.material().color(), wireDia));
                    }
                }
                int contact = plan.pins().railway() ? 1 : 0;
                for (var runner : runners) {
                    meshes.set(contact, WireMeshGenerator.cut(meshes.get(contact), runner.point(), runner.direction(),
                            PhaseInsulatorRenderer.SOCKET_OFFSET));
                }
                curves = meshes;
                meshedGeometry = geometry;
            }
            return curves;
        }
    }

    private static List<Vec3> dropperPath(WireSpanSimulation.Segment segment, WireSpanSimulation.Dropper installed) {
        Vec3 from = segment.from();
        Vec3 to = segment.to();
        Vec3 delta = to.subtract(from);
        double distance = delta.length();
        double slack = installed.length() - distance;
        if (slack < 1.0e-4) return List.of(from, to);

        // Give a slack dropper a fold with its two legs adding up to the stored length.
        Vec3 bend = new Vec3(1, 0, 0);
        if (distance > 1.0e-8) {
            Vec3 tangent = delta.scale(1 / distance);
            if (Math.abs(tangent.y) < 0.9999) {
                bend = new Vec3(0, -1, 0).add(tangent.scale(tangent.y)).normalize();
            } else {
                bend = bend.subtract(tangent.scale(tangent.x)).normalize();
            }
        }
        double height = 0.5 * Math.sqrt(slack * (installed.length() + distance));
        return List.of(from, from.lerp(to, 0.5).add(bend.scale(height)), to);
    }
}
