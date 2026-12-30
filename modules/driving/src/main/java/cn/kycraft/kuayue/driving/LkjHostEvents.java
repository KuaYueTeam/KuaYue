package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.security.CarriageEventBus;

import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** Dedicated device messages; source display identity comes from the registered connection. */
public final class LkjHostEvents {
    private LkjHostEvents() {}

    public enum Action {
        SETTINGS,
        MAINTENANCE,
        RELEASE_NOTICE,
        START,
        ENTER_SHUNTING,
        EXIT_SHUNTING,
        CORRECT,
        ROUTE_SELECTION,
        RESTART,
        RELEASE_BRAKE
    }

    public record Request(
            UUID requestId,
            UUID hostId,
            Action action,
            List<String> settings,
            int value,
            Map<UUID, Integer> routeChoices,
            cn.kycraft.kuayue.driving.card.DutyCard duty,
            LkjNotices.Release release) {
        public Request(
                UUID requestId,
                UUID hostId,
                Action action,
                List<String> settings,
                int value,
                Map<UUID, Integer> choices) {
            this(requestId, hostId, action, settings, value, choices, null, null);
        }

        public Request(UUID requestId, UUID hostId, Action action, List<String> settings, int value) {
            this(requestId, hostId, action, settings, value, Map.of());
        }
        public Request {
            settings = settings == null ? List.of() : List.copyOf(settings);
            routeChoices = Map.copyOf(routeChoices);
        }
    }

    public record Result(
            UUID requestId, UUID hostId, UUID displayId, boolean accepted, String reason) {}

    public record State(
            UUID hostId,
            UUID authorizedDisplayId,
            boolean shunting,
            boolean filesValid,
            boolean inputValid,
            long startupSequence,
            double signedSpeed,
            LkjMonitorHost.Status status,
            LkjRuntime.Snapshot runtime,
            String inputError,
            Map<UUID, String> deviceErrors,
            LkjCabSignal cabSignal, LkjBrakeLights brakes) implements CarriageEventBus.Readout {
        @Override
        public String readout() {
            String mode =
                    switch (status) {
                        case OFFLINE -> "离线";
                        case INPUT_UNAVAILABLE -> "输入无效";
                        case CURVE_UNAVAILABLE -> "曲线无效";
                        case MONITORING -> shunting ? "调车" : "监控";
                        case BRAKING -> "制动";
                        case FAULT -> "故障";
                    };
            String action =
                    brakes.emergency()
                            ? " 紧急"
                            : brakes.service() ? " 常用" : brakes.unload() ? " 卸载" : "";
            return mode + " " + (cabSignal == LkjCabSignal.NONE ? "掉码" : cabSignal.name()) + action;
        }

        public State(UUID hostId, UUID authorizedDisplayId, boolean shunting, boolean filesValid,
                boolean inputValid, long startupSequence, double signedSpeed,
                LkjMonitorHost.Status status, LkjRuntime.Snapshot runtime, String inputError,
                Map<UUID, String> deviceErrors) {
            this(hostId, authorizedDisplayId, shunting, filesValid, inputValid, startupSequence,
                    signedSpeed, status, runtime, inputError, deviceErrors, LkjCabSignal.NONE, LkjBrakeLights.OFF);
        }
        public State {
            deviceErrors = Map.copyOf(deviceErrors);
        }
        public State(UUID hostId, UUID authorizedDisplayId, boolean shunting, boolean filesValid,
                boolean inputValid, long startupSequence, double signedSpeed,
                LkjMonitorHost.Status status, LkjRuntime.Snapshot runtime) {
            this(hostId, authorizedDisplayId, shunting, filesValid, inputValid,
                    startupSequence, signedSpeed, status, runtime, "", Map.of());
        }
    }

    public record Initialization(
            UUID hostId, List<String> settings, LkjSettings.Confirmation confirmation) {
        public Initialization {
            settings = List.copyOf(settings);
        }
    }

    public record Curve(UUID hostId, LkjCurveInput input) {}

    public record History(UUID hostId, LkjSpeedHistory.View view) {}

    public record Layers(
            UUID hostId, List<LkjRuntime.SignalView> signals, List<LkjRuntime.Mark> marks) {
        public Layers {
            signals = List.copyOf(signals);
            marks = List.copyOf(marks);
        }
    }

    public record Notices(UUID hostId, LkjNotices.View view, long unlockedUntil) {}

    public static final CarriageEventBus.Type<Notices> NOTICES =
            type("notices", Notices.class, true);

    public record Correction(UUID hostId, boolean accepted, String reason, long eventTick) {}

    /** Non-retained voice request. Playback assets are optional. */
    public record Voice(UUID hostId, String phrase) {}
    public static final CarriageEventBus.Type<Voice> VOICE = type("voice", Voice.class, false);
    /** A confirmed mismatch prompts the driver without changing the route selection. */
    public static final CarriageEventBus.Type<String> ROUTE_WARNING =
            type("route_warning", String.class, false);

    public record Startup(UUID hostId, boolean filesValid) {}

    public static final CarriageEventBus.Type<Request> REQUEST =
            type("request", Request.class, false);
    public static final CarriageEventBus.Type<Result> RESULT = type("result", Result.class, false);
    public static final CarriageEventBus.Type<State> STATE = type("state", State.class, true);
    public static final CarriageEventBus.Type<Initialization> INITIALIZATION =
            type("initialization", Initialization.class, true);
    public static final CarriageEventBus.Type<Layers> LAYERS = type("layers", Layers.class, true);
    public static final CarriageEventBus.Type<Curve> CURVE = type("curve", Curve.class, true);
    public static final CarriageEventBus.Type<History> HISTORY =
            type("history", History.class, true);
    public static final CarriageEventBus.Type<Correction> CORRECTION =
            type("correction", Correction.class, false);
    public static final CarriageEventBus.Type<Startup> STARTUP =
            type("startup", Startup.class, false);

    private static <T> CarriageEventBus.Type<T> type(String id, Class<T> type, boolean retained) {
        return new CarriageEventBus.Type<>(
                ResourceLocation.fromNamespaceAndPath("kuayue", "lkj/" + id), type, retained);
    }
}
