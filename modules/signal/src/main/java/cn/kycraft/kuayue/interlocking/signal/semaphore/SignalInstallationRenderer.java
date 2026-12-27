package cn.kycraft.kuayue.interlocking.signal.semaphore;

import cn.kycraft.kuayue.interlocking.signal.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;

import cn.kycraft.lattice.scene.SceneModels;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

import java.util.IdentityHashMap;
import java.util.Map;

/** A single Lattice scene for visible signal blocks in the current level. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class SignalInstallationRenderer<T extends SmartBlockEntity>
        implements BlockEntityRenderer<T> {
    private static final Map<SmartBlockEntity, Mounted> MODELS = new IdentityHashMap<>();
    private static SceneModels scene;
    private static ClientLevel current;
    private static long tick;

    private static final class Mounted {
        final SemaphoreModel model;
        SignalConfiguration configuration;
        String number;
        int yaw;
        Map<String, Integer> levels;
        long checked, visible;

        Mounted(SmartBlockEntity be, SignalConfiguration value, String signNumber) {
            if (scene == null) scene = SceneModels.open(current);
            var boxes = new CtrlboxDisplayModel();
            boxes.getCtrlBox().setRendered(false);
            boxes.getSmallCtrlBox().setRendered(false);
            boxes.getCtrlBox3().setRendered(false);
            configuration = value;
            number = signNumber;
            yaw = trackYaw(be);
            checked = tick;
            levels = be.getBehaviour(SignalConfigurationBehaviour.TYPE).levels();
            model =
                    new SemaphoreModel(
                            current,
                            be.getBlockPos().getBottomCenter(),
                            SignalInstallationDisplay.create(value, yaw, signNumber).levels(levels),
                            boxes,
                            scene);
        }

        void refresh(SmartBlockEntity be, SignalConfiguration value, String signNumber) {
            visible = tick;
            var behaviour = be.getBehaviour(SignalConfigurationBehaviour.TYPE);
            var currentLevels = behaviour.levels();
            boolean levelsChanged = !levels.equals(currentLevels);
            levels = currentLevels;
            boolean configChanged = !configuration.equals(value) || !number.equals(signNumber);
            if (!levelsChanged && !configChanged && tick - checked < 10) return;
            boolean checkYaw = configChanged || tick - checked >= 10;
            int heading = checkYaw ? trackYaw(be) : yaw;
            if (checkYaw) checked = tick;
            if (configChanged || heading != yaw) {
                yaw = heading;
                configuration = value;
                number = signNumber;
                model.update(
                        SignalInstallationDisplay.create(value, yaw, signNumber).levels(levels));
            } else if (levelsChanged) {
                model.updateLevels(levels);
            }
        }
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(
                SignalModule.STATION_ENTRY.getBlockEntity().getEntry(),
                context -> new SignalInstallationRenderer<>());
        event.registerBlockEntityRenderer(
                SignalModule.STATION_EXIT.getBlockEntity().getEntry(),
                context -> new SignalInstallationRenderer<>());
        event.registerBlockEntityRenderer(
                SignalModule.SHUNT_SIGNAL.getBlockEntity().getEntry(),
                context -> new SignalInstallationRenderer<>());
        event.registerBlockEntityRenderer(
                SignalModule.PASSING_SIGNAL.getBlockEntity().getEntry(),
                context -> new SignalInstallationRenderer<>());
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        tick++;
        current = Minecraft.getInstance().level;
        var it = MODELS.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var mounted = entry.getValue();
            if (entry.getKey().isRemoved()
                    || entry.getKey().getLevel() != current
                    || tick - mounted.visible > 40) {
                mounted.model.close();
                it.remove();
            } else mounted.model.tick();
        }
        if (MODELS.isEmpty() && scene != null) {
            scene.close();
            scene = null;
        }
    }

    private static int trackYaw(SmartBlockEntity be) {
        var target = be.getBehaviour(TrackTargetingBehaviour.TYPE);
        if (target == null || !target.hasValidTrack()) return 0;
        var loc = target.determineGraphLocation();
        if (loc == null) return 0;
        var edge = loc.graph.getConnection(loc.edge.map(loc.graph::locateNode));
        if (edge == null || edge.getLength() <= 0) return 0;
        // Create expects distance along the edge, not a fraction of its length.
        var tangent = edge.getDirectionAt(loc.position);
        return (int) Math.round(Math.toDegrees(Math.atan2(-tangent.x, tangent.z)));
    }

    @Override
    public void render(
            T be,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (current == null || be.getLevel() != current) return;
        var behaviour = be.getBehaviour(SignalConfigurationBehaviour.TYPE);
        if (behaviour == null) return;
        var value = behaviour.configuration();
        var signNumber = behaviour.number();
        var mounted = MODELS.get(be);
        if (mounted == null) {
            mounted = new Mounted(be, value, signNumber);
            MODELS.put(be, mounted);
        }
        mounted.refresh(be, value, signNumber);
    }

    @Override
    public AABB getRenderBoundingBox(T be) {
        return new AABB(be.getBlockPos()).inflate(1, 16, 1);
    }
}
