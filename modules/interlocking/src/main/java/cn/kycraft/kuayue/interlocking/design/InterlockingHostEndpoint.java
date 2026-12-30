package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.ResolutionStatus;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;

import java.util.*;

/**
 * Unified server-side contract exposed by both a 6502 interface cabinet and a pure CBI
 * interlocking machine so workstation CBI software is 100% agnostic to the underlying interlocking
 * technology.
 */
public interface InterlockingHostEndpoint {
    record PortIssue(StandardPortId port, ResolutionStatus status, String detail) {}

    record ActionResult(boolean accepted, boolean requiresConfirmation, String message) {
        public static ActionResult ok(String message) {
            return new ActionResult(true, false, message == null ? "" : message);
        }

        public static ActionResult reject(String message) {
            return new ActionResult(false, false, message == null ? "操作无效" : message);
        }

        public static ActionResult confirm(String message) {
            return new ActionResult(false, true, message == null ? "请确认破封操作" : message);
        }
    }

    /** Identity of the running installation, which may change without replacing the block. */
    default InterlockingHostEndpoint currentInstallation() {
        return this;
    }

    UUID hostId();

    String hostName();

    /** Local name for messages to a train. A hardware label can include cabinet coordinates. */
    default String stationName(String area) {
        return hostName();
    }

    String hostKind();

    boolean hostOnline();

    Set<String> managedAreas();

    List<PortBindingDescriptor> availablePorts();

    /** Audit every port referenced by a CBI screen layout against this host's bound descriptors. */
    default List<PortIssue> auditScreenPorts(Collection<StandardPortId> requestedPorts) {
        if (requestedPorts == null || requestedPorts.isEmpty()) return List.of();
        var descriptors = availablePorts();
        var issues = new ArrayList<PortIssue>();
        var seen = new LinkedHashSet<StandardPortId>();
        for (var req : requestedPorts) {
            if (req == null || !seen.add(req)) continue;
            var res = PortBindingDescriptor.resolve(descriptors, req);
            if (!res.matched()) {
                issues.add(new PortIssue(req, res.status(), res.reason()));
            }
        }
        return List.copyOf(issues);
    }

    StationTelemetrySnapshot telemetrySnapshot();

    /** Rack-confirmed maintained input for a descriptor returned by availablePorts(). */
    default boolean latched(PortBindingDescriptor binding) {
        return false;
    }

    ActionResult pressPort(UUID clientSourceId, StandardPortId port, long now, boolean confirmed);

    ActionResult setLatchPort(UUID clientSourceId, StandardPortId port, boolean locked);

    ActionResult pressComboPorts(
            UUID clientSourceId,
            StandardPortId prefix,
            StandardPortId target,
            long now,
            boolean confirmed);

    default ActionResult pollRouteResult(UUID clientSourceId) { return null; }
    default void discardRouteResult(UUID clientSourceId) {}

    default void clientDisconnected(UUID clientSourceId) {}
}
