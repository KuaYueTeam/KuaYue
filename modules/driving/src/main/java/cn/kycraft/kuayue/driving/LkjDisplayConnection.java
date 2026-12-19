package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;

import java.util.*;

/** Shared device subscription, separate from each player's network observer. */
public final class LkjDisplayConnection implements AutoCloseable {
    private TrainSecuritySystem.DeviceConnection port;
    private LkjMonitorHost host;
    private final LkjDisplayState physical;
    private UUID display;
    private LkjHostEvents.State status;
    private LkjHostEvents.Layers layers;
    private LkjCurveInput curve = LkjCurveInput.unavailable(LkjCurve.Status.DISCONNECTED);
    private LkjSettings settings = new LkjSettings();
    private final Map<UUID, LkjHostEvents.Action> pending = new HashMap<>();
    private long correctionUntil;
    private boolean corrected;
    private final Map<UUID, Long> seenStartup = new HashMap<>();
    private final List<AutoCloseable> subscriptions = new ArrayList<>();

    public LkjDisplayConnection(LkjDisplayState physical) {
        this.physical = physical;
    }

    public void connect(LkjMonitorHost target, TrainDeviceLocation location, UUID display) {
        if (target == host
                && port != null
                && port.active()
                && port.location().sameRouting(location)) return;
        close();
        this.host = target;
        this.display = display;
        if (target == null) return;
        port = target.openDisplay(location, display);
        subscriptions.add(
                port.subscribe(
                        LkjHostEvents.STATE,
                        target.id(),
                        m -> {
                            status = m.payload();
                            long previous = seenStartup.getOrDefault(target.id(), -1L);
                            if (status.startupSequence() > previous) {
                                seenStartup.put(target.id(), status.startupSequence());
                                if (physical.session.panels.startup(status.filesValid()))
                                    physical.session.epoch++;
                            }
                        }));
        subscriptions.add(
                port.subscribe(LkjHostEvents.LAYERS, target.id(), m -> layers = m.payload()));
        subscriptions.add(
                port.subscribe(
                        LkjHostEvents.INITIALIZATION,
                        target.id(),
                        m -> {
                            var next = new LkjSettings();
                            for (var field : LkjSettings.Field.values())
                                next.set(field, m.payload().settings().get(field.ordinal()));
                            settings = next;
                        }));
        subscriptions.add(
                port.subscribe(LkjHostEvents.CURVE, target.id(), m -> curve = m.payload().input()));
        subscriptions.add(
                port.subscribe(
                        LkjHostEvents.RESULT,
                        target.id(),
                        m -> {
                            var result = m.payload();
                            if (!result.displayId().equals(display)) return;
                            var action = pending.remove(result.requestId());
                            if (action == null) return;
                            var session = physical.session;
                            if (action == LkjHostEvents.Action.RESTART)
                                session.maintenance.restartResult(
                                        result.accepted(), result.reason());
                            if (result.accepted()) {
                                if (action == LkjHostEvents.Action.SETTINGS)
                                    session.page = LkjSession.Page.MAIN;
                                if (action == LkjHostEvents.Action.ROUTE_SELECTION)
                                    session.panels.open(LkjPanels.Page.NONE);
                            } else {
                                if (!session.panels.active())
                                    session.panels.open(LkjPanels.Page.MESSAGE);
                                session.panels.notice(result.reason());
                            }
                            session.epoch++;
                            if (physical.observers == 0 && pending.isEmpty()) close();
                        }));

        subscriptions.add(
                port.subscribe(
                        LkjHostEvents.CORRECTION,
                        target.id(),
                        m -> {
                            corrected = m.payload().accepted();
                            correctionUntil = m.receivedTick() + 40;
                        }));
    }

    public boolean ready() {
        return port != null && port.active() && status != null;
    }

    public LkjHostEvents.State status() {
        return status;
    }

    public LkjCurveInput curve() {
        return curve;
    }

    public LkjSettings settings() {
        return settings;
    }

    public LkjRouteView route() {
        return ready() ? LkjRouteProjection.of(status, display, layers) : LkjRouteView.empty();
    }

    public int correction(long tick) {
        return tick < correctionUntil ? (corrected ? 1 : -1) : 0;
    }

    public void request(LkjHostEvents.Action action, int value, List<String> settings, long tick) {
        request(action, value, settings, Map.of(), tick);
    }

    public void requestRoute(Map<UUID, Integer> choices, long tick) {
        request(LkjHostEvents.Action.ROUTE_SELECTION, 0, List.of(), choices, tick);
    }

    private void request(
            LkjHostEvents.Action action,
            int value,
            List<String> settings,
            Map<UUID, Integer> choices,
            long tick) {
        if (!ready()) {
            if (action == LkjHostEvents.Action.RESTART)
                physical.session.maintenance.restartResult(false, "未绑定或主机未同步");
            if (!physical.session.panels.active())
                physical.session.panels.open(LkjPanels.Page.MESSAGE);
            physical.session.panels.notice("未绑定或主机未同步");
            return;
        }
        UUID request = UUID.randomUUID();
        pending.put(request, action);
        port.emit(
                LkjHostEvents.REQUEST,
                new LkjHostEvents.Request(request, host.id(), action, settings, value, choices),
                tick);
    }

    public void release() {
        if (pending.isEmpty()) close();
    }

    @Override
    public void close() {
        for (var subscription : List.copyOf(subscriptions))
            try {
                subscription.close();
            } catch (Exception ignored) {
            }
        subscriptions.clear();
        if (port != null) port.close();
        port = null;
        host = null;
        status = null;
        layers = null;
        curve = LkjCurveInput.unavailable(LkjCurve.Status.DISCONNECTED);
        pending.clear();
        correctionUntil = 0;
    }
}
