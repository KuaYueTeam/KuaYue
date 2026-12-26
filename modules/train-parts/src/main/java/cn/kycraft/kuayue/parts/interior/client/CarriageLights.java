package cn.kycraft.kuayue.parts.interior.client;

import cn.kycraft.kuayue.parts.interior.CarriageInterior;
import cn.kycraft.lattice.create.client.model.CreateSceneHosts;
import cn.kycraft.lattice.create.client.model.SableSceneHosts;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockShapeBindings;
import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.scene.SceneHost;
import cn.kycraft.lattice.scene.ScenePose;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import static cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.EXTERNAL_HINGE;
import static net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;

/** Client-only, bounded lighting for the baked rack models. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class CarriageLights {
    private static final int RADIUS = 10;
    private static final Map<Mount, EffectHandle<WorldLight>> active = new HashMap<>();
    private static final Map<AbstractContraptionEntity, SceneHost> hosts = new HashMap<>();
    private static final Map<AbstractContraptionEntity, Matrix4d> transforms = new HashMap<>();
    private static Method shadowMapSetter = findShadowMapSetter();
    private static ClientLevel level;
    private static int countdown;

    // Older supported Lattice builds cannot guarantee occlusion. Keep the baked rack only.
    private static Method findShadowMapSetter() {
        try {
            Method setter = WorldLight.class.getMethod("setShadowMapRequired", boolean.class);
            BlockShapeBindings.class.getMethod("authoredOcclusion", BlockState.class);
            return setter;
        } catch (NoSuchMethodException unavailable) {
            LogUtils.getLogger().info("Carriage lights disabled: Lattice lacks required shadow maps or panel occlusion");
            return null;
        }
    }

    private record Mount(AbstractContraptionEntity owner, LightSource source) {
    }

    // Keep only the nearest mounts, comparing in each owner's local space.
    private static final class Nearby {
        private record Candidate(Mount mount, double distance) {}
        private static final Comparator<Candidate> FARTHEST_FIRST =
                Comparator.comparingDouble(Candidate::distance).reversed();

        private final int budget;
        private final PriorityQueue<Candidate> candidates;

        Nearby(int budget) {
            this.budget = Math.max(0, budget);
            candidates = new PriorityQueue<>(Math.max(1, Math.min(this.budget, 64)), FARTHEST_FIRST);
        }

        void offer(AbstractContraptionEntity owner, Vec3 eye, LightSource source) {
            if (budget == 0) return;
            double distance = distanceToSurface(eye, source);
            if (distance > RADIUS * RADIUS) return;
            Candidate candidate = new Candidate(new Mount(owner, source), distance);
            if (candidates.size() < budget) {
                candidates.add(candidate);
                return;
            }
            if (distance >= candidates.peek().distance()) return;
            candidates.remove();
            candidates.add(candidate);
        }

        List<Mount> mounts() {
            List<Candidate> ordered = new ArrayList<>(candidates);
            ordered.sort(Comparator.comparingDouble(Candidate::distance));
            List<Mount> mounts = new ArrayList<>(ordered.size());
            for (Candidate candidate : ordered) mounts.add(candidate.mount());
            return mounts;
        }

        private static double distanceToSurface(Vec3 eye, LightSource source) {
            LightFrame frame = LightFrame.world(source);
            Vector3d offset = new Vector3d(eye.x, eye.y, eye.z).sub(frame.position());
            if (source.type() != LightSource.Type.AREA) return offset.lengthSquared();

            Vector3d u = frame.axisU().mul(source.width());
            Vector3d v = frame.axisV().mul(source.height());
            double uLengthSquared = u.lengthSquared();
            double vLengthSquared = v.lengthSquared();
            double x = uLengthSquared == 0 ? 0 : Math.clamp(offset.dot(u) / uLengthSquared, -0.5, 0.5);
            double y = vLengthSquared == 0 ? 0 : Math.clamp(offset.dot(v) / vLengthSquared, -0.5, 0.5);
            return offset.fma(-x, u).fma(-y, v).lengthSquared();
        }
    }

    /** Release only this feature’s handles when leaving a server. */
    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void reset() {
        for (EffectHandle<WorldLight> handle : active.values()) handle.remove();
        active.clear();
        hosts.clear();
        transforms.clear();
        level = null;
        countdown = 0;
    }

    /** Refresh nearby lamps every five ticks; disabling bypasses discovery immediately. */
    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (shadowMapSetter == null) return;
        Minecraft client = Minecraft.getInstance();
        if (level != null && level != client.level) reset();
        if (client.level == null || !CarriageInterior.lightsEnabled()
                || !WorldLights.ready()) {
            if (level != null) reset();
            return;
        }
        if (countdown-- > 0) return;
        countdown = 4;
        level = client.level;
        Vec3 camera = client.gameRenderer.getMainCamera().getPosition();
        Nearby nearby = new Nearby(CarriageInterior.lightBudget());
        collectBlocks(camera, nearby);
        hosts.clear();
        transforms.clear();
        for (AbstractContraptionEntity entity : level.getEntitiesOfClass(AbstractContraptionEntity.class,
                new AABB(camera, camera).inflate(RADIUS + 2))) {
            if (!entity.isReadyForRender() || entity.getContraption() == null) continue;
            RackLayout layout = new RackLayout();
            SceneHost host = SableSceneHosts.contraption(entity).orElseGet(() -> CreateSceneHosts.contraption(entity));
            ScenePose pose = host.pose(1);
            if (pose == null) continue;
            hosts.put(entity, host);
            Vec3 eye = pose.toLocal(camera);
            for (StructureBlockInfo info : entity.getContraption().getBlocks().values()) {
                if (CarriageInterior.isRack(info.state())) {
                    layout.add(info.pos(), info.state().getValue(FACING), info.state().getValue(EXTERNAL_HINGE));
                }
            }
            layout.emit(source -> nearby.offer(entity, eye, source));
        }
        List<Mount> mounts = nearby.mounts();
        active.entrySet().removeIf(entry -> {
            if (entry.getValue().isActive() && mounts.contains(entry.getKey())) return false;
            entry.getValue().remove();
            return true;
        });
        for (Mount mount : mounts) {
            if (active.containsKey(mount)) continue;
            EffectHandle<WorldLight> handle = WorldLights.spawn(level, mount.source);
            active.put(mount, handle);
            try {
                shadowMapSetter.invoke(handle.effect(), true);
            } catch (ReflectiveOperationException failure) {
                reset();
                shadowMapSetter = null;
                LogUtils.getLogger().error("Carriage lights disabled: cannot require shadow maps", failure);
                return;
            }
            if (mount.owner != null) update(mount, handle, 1);
        }
    }

    private static void collectBlocks(Vec3 camera, Nearby nearby) {
        BlockPos eye = BlockPos.containing(camera);
        RackLayout layout = new RackLayout();
        Set<BlockPos> visited = new HashSet<>();
        int radius = RADIUS + 2;
        for (int x = (eye.getX() - radius) >> 4; x <= (eye.getX() + radius) >> 4; x++) {
            for (int z = (eye.getZ() - radius) >> 4; z <= (eye.getZ() + radius) >> 4; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                int first = Math.max(0, level.getSectionIndex(eye.getY() - radius));
                int last = Math.min(chunk.getSections().length - 1, level.getSectionIndex(eye.getY() + radius));
                for (int i = first; i <= last; i++) {
                    LevelChunkSection section = chunk.getSection(i);
                    if (!section.maybeHas(CarriageInterior::isRack)) continue;
                    int y = level.getSectionYFromSectionIndex(i);
                    BlockPos min = new BlockPos(x << 4, y << 4, z << 4);
                    for (BlockPos pos : BlockPos.betweenClosed(min, min.offset(15, 15, 15))) {
                        BlockState state = section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
                        if (CarriageInterior.isRack(state) && pos.closerToCenterThan(camera, radius)
                                && !visited.contains(pos)) {
                            collectRackRun(layout, visited, pos.immutable(), state);
                        }
                    }
                }
            }
        }
        layout.emit(source -> nearby.offer(null, camera, source));
    }

    private static void collectRackRun(RackLayout layout, Set<BlockPos> visited, BlockPos seed, BlockState state) {
        Direction facing = state.getValue(FACING);
        addRack(layout, visited, seed, state);
        Direction axis = facing.getClockWise();
        extendRackRun(layout, visited, seed, axis, -1, facing);
        extendRackRun(layout, visited, seed, axis, 1, facing);
    }

    private static void extendRackRun(RackLayout layout, Set<BlockPos> visited, BlockPos seed,
                                      Direction axis, int step, Direction facing) {
        BlockPos pos = seed;
        while (true) {
            pos = pos.relative(axis, step);
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) return;
            BlockState state = chunk.getBlockState(pos);
            if (!CarriageInterior.isRack(state) || state.getValue(FACING) != facing) return;
            BlockPos rackPos = pos.immutable();
            if (!visited.add(rackPos)) return;
            layout.add(rackPos, facing, state.getValue(EXTERNAL_HINGE));
        }
    }

    private static void addRack(RackLayout layout, Set<BlockPos> visited, BlockPos pos, BlockState state) {
        if (visited.add(pos)) {
            layout.add(pos, state.getValue(FACING), state.getValue(EXTERNAL_HINGE));
        }
    }

    /** Interpolate moving lamps with their contraption before rendering. */
    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        if (active.isEmpty()) return;
        transforms.clear();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Map.Entry<Mount, EffectHandle<WorldLight>> entry : active.entrySet()) {
            if (entry.getKey().owner != null) update(entry.getKey(), entry.getValue(), partial);
        }
    }

    private static void update(Mount mount, EffectHandle<WorldLight> handle, float partial) {
        AbstractContraptionEntity owner = mount.owner;
        Matrix4d transform = transforms.get(owner);
        if (transform == null) {
            SceneHost host = hosts.get(owner);
            ScenePose pose = host == null || !owner.isReadyForRender() ? null : host.pose(partial);
            if (pose == null) {
                handle.remove();
                return;
            }
            // Match the exact interpolated pose used by Lattice's Create shadow provider.
            Vec3 origin = pose.origin();
            transform = new Matrix4d(pose.transform()).setTranslation(origin.x, origin.y, origin.z);
            transforms.put(owner, transform);
        }
        WorldLight light = handle.effect();
        light.frame(new LightFrame(mount.source, transform));
    }
}
