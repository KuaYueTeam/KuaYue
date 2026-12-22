package cn.kycraft.kuayue.parts.locomotives.dfh;

import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelProxy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationLibrary;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ControlEvaluationRequest;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ControlFrame;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.ControllerCheckpoint;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackBoundaryPolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackCommand;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackInstanceId;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackTimeResolution;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackView;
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
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Dual-loop playback proxy for {@code dfh2_roof_radiator_louver}:
 * when {@code OPEN} is true, continuously loops both the fan spin ("animation")
 * and the louver flutter ("animation2") via {@link PlaybackBoundaryPolicy#REPEAT};
 * when false, stops both and holds frame t=0.
 */
public final class DFH2RoofRadiatorLouverProxy {
    private static final String FAN_CLIP = "animation";
    private static final String LOUVER_CLIP = "animation2";
    private static final String FAN_OFF = "kuayue:dfh2_louver_fan_off";
    private static final String FAN_LOOP = "kuayue:dfh2_louver_fan_loop";
    private static final String LOUVER_OFF = "kuayue:dfh2_louver_blades_off";
    private static final String LOUVER_LOOP = "kuayue:dfh2_louver_blades_loop";
    private static final double CONTINUOUS_PLACEMENT_DURATION = 1.0e9;

    private DFH2RoofRadiatorLouverProxy() {
    }

    public static ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void> create(
            TrainPanelProxyBlockEntity element,
            BooleanProperty openProperty
    ) {
        return create(element, openProperty, FAN_CLIP, LOUVER_CLIP, "kuayue:dfh2_louver");
    }

    public static ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void> create(
            TrainPanelProxyBlockEntity element,
            BooleanProperty openProperty,
            String fanClip,
            String louverClip,
            String idPrefix
    ) {
        String fanOff = idPrefix + "_fan_off";
        String fanLoop = idPrefix + "_fan_loop";
        String louverOff = idPrefix + "_blades_off";
        String louverLoop = idPrefix + "_blades_loop";

        ProxyModelProxy.CompositionBuilder builder = ProxyModelProxy.builder(element);
        Supplier<@Nullable ModelInstance> model = builder.modelInstance();
        DualLoopController controller = new DualLoopController(
                model, openProperty, fanClip, louverClip, fanOff, fanLoop, louverOff, louverLoop);

        ProxyControllerPort<ProxyModelInput, Void> port = new ProxyControllerPort<>() {
            @Override
            public void prepare(ProxyModelInput input) {
                controller.prepare(input);
            }

            @Override
            public RuntimeController<Void> controller() {
                return controller;
            }

            @Override
            public Void output() {
                return null;
            }
        };

        var applierFactory = ScopedPlaybackCommandApplier.factory(definitionId -> {
            if (fanOff.equals(definitionId)) {
                return holdZeroBinding(clipDuration(model, fanClip));
            }
            if (fanLoop.equals(definitionId)) {
                return repeatBinding(clipDuration(model, fanClip));
            }
            if (louverOff.equals(definitionId)) {
                return holdZeroBinding(clipDuration(model, louverClip));
            }
            if (louverLoop.equals(definitionId)) {
                return repeatBinding(clipDuration(model, louverClip));
            }
            return null;
        });

        TargetOutputEvaluator<PoseOutput> poseEvaluator = context ->
                evaluateDualPose(context, model, fanClip, louverClip, fanOff, fanLoop, louverOff, louverLoop);

        return builder
                .controller(port)
                .commandApplier(applierFactory)
                .poseEvaluator(poseEvaluator)
                .build();
    }

    private static @Nullable PlaybackBinding holdZeroBinding(float duration) {
        if (!Float.isFinite(duration) || duration <= 0f) {
            return null;
        }
        return new PlaybackBinding(0.0, CONTINUOUS_PLACEMENT_DURATION, 0.0, duration, 0.0, PlaybackBoundaryPolicy.HOLD_LAST);
    }

    private static @Nullable PlaybackBinding repeatBinding(float duration) {
        if (!Float.isFinite(duration) || duration <= 0f) {
            return null;
        }
        return new PlaybackBinding(0.0, CONTINUOUS_PLACEMENT_DURATION, 0.0, duration, 1.0, PlaybackBoundaryPolicy.REPEAT);
    }

    private static float clipDuration(Supplier<@Nullable ModelInstance> model, String clipName) {
        ModelInstance instance = model.get();
        if (instance == null) {
            return -1f;
        }
        var clip = instance.getModel().getAnimations().get(clipName);
        return clip == null ? -1f : clip.duration();
    }

    private static @Nullable PoseOutput evaluateDualPose(
            TargetEvaluationContext context,
            Supplier<@Nullable ModelInstance> model,
            String fanClip,
            String louverClip,
            String fanOff,
            String fanLoop,
            String louverOff,
            String louverLoop
    ) {
        PlaybackTimeResolution fanTime = null;
        PlaybackTimeResolution louverTime = null;
        for (PlaybackTimeResolution time : context.playbackTimes()) {
            String defId = time.definitionId();
            if (fanOff.equals(defId) || fanLoop.equals(defId)) {
                fanTime = time;
            } else if (louverOff.equals(defId) || louverLoop.equals(defId)) {
                louverTime = time;
            }
        }
        if (fanTime == null && louverTime == null) {
            return null;
        }
        ModelInstance instance = model.get();
        if (instance == null) {
            return null;
        }
        Map<String, Pose.Bone> mergedBones = new LinkedHashMap<>();
        if (fanTime != null) {
            sampleInto(instance, fanClip, fanTime, mergedBones);
        }
        if (louverTime != null) {
            sampleInto(instance, louverClip, louverTime, mergedBones);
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

    private static final class DualLoopController implements RuntimeController<Void> {
        private final Supplier<@Nullable ModelInstance> model;
        private final BooleanProperty property;
        private final String fanClip;
        private final String louverClip;
        private final String fanOff;
        private final String fanLoop;
        private final String louverOff;
        private final String louverLoop;
        private boolean requestedOn;
        @Nullable
        private Boolean issuedState;
        @Nullable
        private PlaybackInstanceId fanPlayback;
        @Nullable
        private PlaybackInstanceId louverPlayback;

        private DualLoopController(
                Supplier<@Nullable ModelInstance> model,
                BooleanProperty property,
                String fanClip,
                String louverClip,
                String fanOff,
                String fanLoop,
                String louverOff,
                String louverLoop
        ) {
            this.model = model;
            this.property = property;
            this.fanClip = fanClip;
            this.louverClip = louverClip;
            this.fanOff = fanOff;
            this.fanLoop = fanLoop;
            this.louverOff = louverOff;
            this.louverLoop = louverLoop;
        }

        private void prepare(ProxyModelInput input) {
            requestedOn = input.state().getValue(property);
        }

        @Override
        public ControllerCheckpoint beginStep() {
            Boolean cpIssued = issuedState;
            PlaybackInstanceId cpFan = fanPlayback;
            PlaybackInstanceId cpLouver = louverPlayback;
            return new ControllerCheckpoint() {
                @Override
                public void rollback() {
                    issuedState = cpIssued;
                    fanPlayback = cpFan;
                    louverPlayback = cpLouver;
                }

                @Override
                public void commit() {
                }
            };
        }

        @Override
        public ControlFrame<Void> evaluate(ControlEvaluationRequest<Void> request) {
            for (PlaybackView view : request.activePlaybacks()) {
                String defId = view.definitionId();
                if (fanOff.equals(defId) || fanLoop.equals(defId)) {
                    fanPlayback = view.id();
                } else if (louverOff.equals(defId) || louverLoop.equals(defId)) {
                    louverPlayback = view.id();
                }
            }

            float fanDur = clipDuration(model, fanClip);
            float louverDur = clipDuration(model, louverClip);
            if (!Float.isFinite(fanDur) || fanDur <= 0f || !Float.isFinite(louverDur) || louverDur <= 0f) {
                return new ControlFrame<>(null, List.of(), List.of());
            }

            if (issuedState != null && issuedState == requestedOn) {
                return new ControlFrame<>(null, List.of(), List.of());
            }

            List<PlaybackCommand> commands = new ArrayList<>(4);
            if (fanPlayback != null) {
                commands.add(new PlaybackCommand.Stop(fanPlayback));
            }
            if (louverPlayback != null) {
                commands.add(new PlaybackCommand.Stop(louverPlayback));
            }

            double now = request.timeStep().currentTime();
            if (requestedOn) {
                commands.add(new PlaybackCommand.Play(fanLoop, Optional.empty(), Optional.of(now), 1.0));
                commands.add(new PlaybackCommand.Play(louverLoop, Optional.empty(), Optional.of(now), 1.0));
            } else {
                commands.add(new PlaybackCommand.Play(fanOff, Optional.empty(), Optional.empty(), 0.0));
                commands.add(new PlaybackCommand.Play(louverOff, Optional.empty(), Optional.empty(), 0.0));
            }

            issuedState = requestedOn;
            fanPlayback = null;
            louverPlayback = null;
            return new ControlFrame<>(null, commands, List.of());
        }
    }
}
