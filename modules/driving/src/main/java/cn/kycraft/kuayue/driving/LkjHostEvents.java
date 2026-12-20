package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.security.CarriageEventBus;

import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** Dedicated device messages; source display identity comes from the registered connection. */
public final class LkjHostEvents {
    private LkjHostEvents() {}

    public enum Action {
        SETTINGS,
        RELEASE_NOTICE,
        START,
        ENTER_SHUNTING,
        EXIT_SHUNTING,
        CORRECT,
        ROUTE_SELECTION,
        RESTART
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
            Map<UUID, String> deviceErrors) {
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

    public record Startup(UUID hostId, boolean filesValid) {}

    public static final CarriageEventBus.Type<Request> REQUEST =
            type("request", Request.class, false);
    public static final CarriageEventBus.Type<Result> RESULT = type("result", Result.class, false);
    public static final CarriageEventBus.Type<State> STATE = type("state", State.class, true);
    public static final CarriageEventBus.Type<Initialization> INITIALIZATION =
            type("initialization", Initialization.class, true);
    public static final CarriageEventBus.Type<Layers> LAYERS = type("layers", Layers.class, true);
    public static final CarriageEventBus.Type<Curve> CURVE = type("curve", Curve.class, true);
    public static final CarriageEventBus.Type<Correction> CORRECTION =
            type("correction", Correction.class, false);
    public static final CarriageEventBus.Type<Startup> STARTUP =
            type("startup", Startup.class, false);

    private static <T> CarriageEventBus.Type<T> type(String id, Class<T> type, boolean retained) {
        return new CarriageEventBus.Type<>(
                ResourceLocation.fromNamespaceAndPath("kuayue", "lkj/" + id), type, retained);
    }
}
