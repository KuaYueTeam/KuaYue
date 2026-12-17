package cn.kycraft.kuayue.parts.locomotives.dfh;

import cn.kycraft.kuayue.parts.core.panel.proxy.PanelBooleanClipProxy;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelProxy;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.BbModelAnimation;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationLibrary;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ControlEvaluationRequest;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ControlFrame;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ControllerCheckpoint;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackBoundaryPolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackCommand;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackTimeResolution;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RuntimeController;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ScopedPlaybackCommandApplier;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetEvaluationContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetOutputEvaluator;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyControllerPort;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Dual-clip playback proxy for the DFH2 right cab door and corridor door block.
 * Independently drives both the side door ("侧门") and corridor door ("走廊门") clips
 * and blends their non-overlapping bone poses into a single PoseOutput each frame.
 */
public final class DFH2CabRightDoorProxy {
    private static final String SIDE_CLIP = "侧门";
    private static final String CORRIDOR_CLIP = "走廊门";
    private static final String SIDE_PREFIX = "dfh2_cab_side_door";
    private static final String CORRIDOR_PREFIX = "dfh2_cab_corridor_door";

    private DFH2CabRightDoorProxy() {
    }

    public static ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void> create(
            TrainPanelProxyBlockEntity element,
            BooleanProperty sideOpenProperty,
            BooleanProperty corridorOpenProperty
    ) {
        ProxyModelProxy.CompositionBuilder builder = ProxyModelProxy.builder(element);
        Supplier<@Nullable ModelInstance> model = builder.modelInstance();

        PanelBooleanClipProxy.PlaybackPolicy sidePolicy =
                PanelBooleanClipProxy.playback(model, sideOpenProperty, SIDE_CLIP, SIDE_PREFIX);
        PanelBooleanClipProxy.PlaybackPolicy corridorPolicy =
                PanelBooleanClipProxy.playback(model, corridorOpenProperty, CORRIDOR_CLIP, CORRIDOR_PREFIX);

        RuntimeController<Void> combinedController = new RuntimeController<>() {
            @Override
            public ControllerCheckpoint beginStep() {
                ControllerCheckpoint first = sidePolicy.controller().controller().beginStep();
                ControllerCheckpoint second = corridorPolicy.controller().controller().beginStep();
                return new ControllerCheckpoint() {
                    @Override
                    public void rollback() {
                        first.rollback();
                        second.rollback();
                    }

                    @Override
                    public void commit() {
                        first.commit();
                        second.commit();
                    }
                };
            }

            @Override
            public ControlFrame<Void> evaluate(ControlEvaluationRequest<Void> request) {
                ControlFrame<Void> first = sidePolicy.controller().controller().evaluate(request);
                ControlFrame<Void> second = corridorPolicy.controller().controller().evaluate(request);
                List<PlaybackCommand> commands = new ArrayList<>(
                        first.commands().size() + second.commands().size());
                commands.addAll(first.commands());
                commands.addAll(second.commands());
                return new ControlFrame<>(null, commands, List.of());
            }
        };

        ProxyControllerPort<ProxyModelInput, Void> port = new ProxyControllerPort<>() {
            @Override
            public void prepare(ProxyModelInput input) {
                sidePolicy.controller().prepare(input);
                corridorPolicy.controller().prepare(input);
            }

            @Override
            public RuntimeController<Void> controller() {
                return combinedController;
            }

            @Override
            public Void output() {
                return null;
            }
        };

        Map<String, String> sideClips = sidePolicy.clips();
        Map<String, String> corridorClips = corridorPolicy.clips();

        // Single unified ScopedPlaybackCommandApplier handles Start and Stop for both doors cleanly.
        var commandApplierFactory = ScopedPlaybackCommandApplier.factory(definitionId -> {
            if (sideClips.containsKey(definitionId)) {
                return binding(definitionId, SIDE_PREFIX, motionDuration(model, SIDE_CLIP));
            }
            if (corridorClips.containsKey(definitionId)) {
                return binding(definitionId, CORRIDOR_PREFIX, motionDuration(model, CORRIDOR_CLIP));
            }
            return null;
        });

        TargetOutputEvaluator<PoseOutput> dualPoseEvaluator = context ->
                evaluateDualPose(context, model, sideClips, corridorClips);

        return builder
                .controller(port)
                .commandApplier(commandApplierFactory)
                .poseEvaluator(dualPoseEvaluator)
                .build();
    }

    private static @Nullable PoseOutput evaluateDualPose(
            TargetEvaluationContext context,
            Supplier<@Nullable ModelInstance> model,
            Map<String, String> sideClips,
            Map<String, String> corridorClips
    ) {
        PlaybackTimeResolution sideTime = null;
        PlaybackTimeResolution corridorTime = null;
        for (PlaybackTimeResolution time : context.playbackTimes()) {
            if (sideClips.containsKey(time.definitionId())) {
                sideTime = time;
            } else if (corridorClips.containsKey(time.definitionId())) {
                corridorTime = time;
            }
        }
        if (sideTime == null && corridorTime == null) {
            return null;
        }
        ModelInstance instance = model.get();
        if (instance == null) {
            return null;
        }
        Map<String, Pose.Bone> mergedBones = new LinkedHashMap<>();
        if (sideTime != null) {
            sampleInto(instance, SIDE_CLIP, sideTime, mergedBones);
        }
        if (corridorTime != null) {
            sampleInto(instance, CORRIDOR_CLIP, corridorTime, mergedBones);
        }
        if (mergedBones.isEmpty()) {
            return null;
        }
        return new PoseOutput(new Pose(Map.of(), mergedBones, Map.of()));
    }

    private static void sampleInto(
            ModelInstance instance,
            String clipName,
            PlaybackTimeResolution time,
            Map<String, Pose.Bone> targetBones
    ) {
        AnimationLibrary.Clip<?> clip = instance.getModel().getAnimations().get(clipName);
        if (clip == null) {
            return;
        }
        float sourceTime = (float) Math.clamp(time.currentSourceLocalTime(), 0.0, clip.duration());
        Pose pose = clip.sample(sourceTime);
        if (pose != null && !pose.bones().isEmpty()) {
            targetBones.putAll(pose.bones());
        }
    }

    private static @Nullable PlaybackBinding binding(
            String definitionId,
            String prefix,
            float duration
    ) {
        if (!Float.isFinite(duration) || duration <= 0f) {
            return null;
        }
        double length = duration;
        String base = "kuayue:" + prefix;
        if (definitionId.equals(base + "_off")) {
            return new PlaybackBinding(0.0, length, 0.0, length, 0.0, PlaybackBoundaryPolicy.HOLD_LAST);
        }
        if (definitionId.equals(base + "_on")) {
            return new PlaybackBinding(0.0, length, length, length, 0.0, PlaybackBoundaryPolicy.HOLD_LAST);
        }
        if (definitionId.equals(base + "_turning_on")) {
            return new PlaybackBinding(0.0, length, 0.0, length, 1.0, PlaybackBoundaryPolicy.HOLD_LAST);
        }
        if (definitionId.equals(base + "_turning_off")) {
            return new PlaybackBinding(0.0, length * 2.0, 0.0, length, 1.0, PlaybackBoundaryPolicy.PING_PONG);
        }
        return null;
    }

    private static float motionDuration(Supplier<@Nullable ModelInstance> model, String clipName) {
        ModelInstance instance = model.get();
        if (instance == null) {
            return -1f;
        }
        var clip = instance.getModel().getAnimations().get(clipName);
        if (clip == null) {
            return -1f;
        }
        if (!(clip.data() instanceof BbModelAnimation animation)) {
            return clip.duration();
        }
        float lastKeyframe = 0f;
        for (BbModelAnimation.BoneAnim bone : animation.bones()) {
            for (var keyframes : bone.channels().values()) {
                for (BbModelAnimation.Keyframe keyframe : keyframes) {
                    lastKeyframe = Math.max(lastKeyframe, keyframe.time());
                }
            }
        }
        return lastKeyframe > 0f ? Math.min(lastKeyframe, clip.duration()) : clip.duration();
    }
}
