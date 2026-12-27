package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

/**
 * Atomic cross-project port identity contract decoupled from {@code Td5Layout.elementId}. Every
 * anchor references only surveyed area/device UUIDs and functional roles.
 */
public final class StandardPorts {
    public static final int AXLE_RESET_WINDOW_TICKS = 13 * 20;
    private StandardPorts() {}

    public enum Role {
        // Signals
        LA,
        DA,
        YA,
        // Points
        CA,
        SINGLE_LOCK,
        // Sections & Blocks (SGA is shared; discriminated by StandardPortId subtype)
        SGA,
        // Zones / Throats
        ZRA,
        QJA,
        ZQA,
        ZDA,
        ZFA,
        YZSA,
        GDA,
        ZFDA,
        JCA,
        DSA,
        TCA,
        TGA,
        // Station entry blocks
        BSA,
        FUA,
        FLA,
        YGA,
        YGFA,
        ZFZA,
        JFA,
        FFA,
        // Optional dedicated via button at the identifying section.
        BA;

        public boolean maintained() {
            return this == YGFA || this == ZFZA || this == SINGLE_LOCK || this == YZSA || this == DSA || this == TCA;
        }
    }

    public sealed interface StandardPortId
            permits SignalPort, PointPort, SectionPort, ZonePort, BlockPort {
        String area();

        Role role();

        default String encode() {
            return switch (this) {
                case SignalPort s -> "S|" + s.area() + "|" + s.signalId() + "|" + s.role().name();
                case PointPort p -> "P|" + p.area() + "|" + p.forkId() + "|" + p.role().name();
                case SectionPort s ->
                        "T|" + s.area() + "|" + s.sectionId() + "|" + s.role().name();
                case ZonePort z ->
                        "Z|"
                                + z.area()
                                + "|"
                                + (z.zoneId().isEmpty() ? "" : z.zoneId() + ":") + String.join(",", z.forkIds())
                                + "|"
                                + z.role().name();
                case BlockPort b -> "B|" + b.area() + "|" + b.gateId() + "|" + b.role().name();
            };
        }

        static StandardPortId decode(String encoded) {
            Objects.requireNonNull(encoded, "encoded");
            String[] parts = encoded.split("\\|", -1);
            if (parts.length != 4)
                throw new IllegalArgumentException("Invalid StandardPortId: " + encoded);
            String kind = parts[0];
            String area = parts[1];
            String id = parts[2];
            Role role = Role.valueOf(parts[3]);
            return switch (kind) {
                case "S" -> new SignalPort(area, id, role);
                case "P" -> new PointPort(area, id, role);
                case "T" -> new SectionPort(area, id, role);
                case "Z" -> {
                    int split = id.indexOf(':');
                    String zone = split < 0 ? "" : id.substring(0, split);
                    if (split >= 0) id = id.substring(split + 1);
                    var forks = new TreeSet<String>();
                    if (!id.isEmpty())
                        for (String fork : id.split(",", -1))
                            if (!fork.isEmpty()) forks.add(fork);
                    yield new ZonePort(area, forks, role, zone);
                }
                case "B" -> new BlockPort(area, id, role);
                default -> throw new IllegalArgumentException("Unknown StandardPortId kind: " + kind);
            };
        }
    }

    public record SignalPort(String area, String signalId, Role role) implements StandardPortId {
        public SignalPort {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(signalId, "signalId");
            Objects.requireNonNull(role, "role");
            if (role != Role.LA && role != Role.DA && role != Role.YA)
                throw new IllegalArgumentException("Invalid signal role: " + role);
        }
    }

    public record PointPort(String area, String forkId, Role role) implements StandardPortId {
        public PointPort {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(forkId, "forkId");
            Objects.requireNonNull(role, "role");
            if (role != Role.CA && role != Role.SINGLE_LOCK)
                throw new IllegalArgumentException("Invalid point role: " + role);
        }
    }

    public record SectionPort(String area, String sectionId, Role role) implements StandardPortId {
        public SectionPort {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(sectionId, "sectionId");
            Objects.requireNonNull(role, "role");
            if (role != Role.SGA && role != Role.BA)
                throw new IllegalArgumentException("Invalid section role: " + role);
        }
    }

    public record ZonePort(String area, Set<String> forkIds, Role role, String zoneId) implements StandardPortId {
        public ZonePort(String area, Set<String> forkIds, Role role) {
            this(area, forkIds, role, "");
        }

        /** Select another contact on this exact throat. */
        public ZonePort withRole(Role other) {
            return new ZonePort(area, forkIds, other, zoneId);
        }
        public ZonePort {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(forkIds, "forkIds");
            Objects.requireNonNull(role, "role");
            if (switch (role) {
                case ZRA, QJA, ZQA, ZDA, ZFA, YZSA, GDA, ZFDA, JCA, DSA, TCA, TGA -> false;
                default -> true;
            }) throw new IllegalArgumentException("Invalid zone role: " + role);
            forkIds = sortedSet(forkIds);
        }
    }

    public record BlockPort(String area, String gateId, Role role) implements StandardPortId {
        public BlockPort {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(gateId, "gateId");
            Objects.requireNonNull(role, "role");
            if (role != Role.BSA
                    && role != Role.FUA
                    && role != Role.SGA
                    && role != Role.FLA
                    && role != Role.YGFA && role != Role.ZFZA
                    && role != Role.JFA && role != Role.FFA
                    && role != Role.YGA)
                throw new IllegalArgumentException("Invalid block role: " + role);
        }
    }

    public enum ResolutionStatus {
        MATCHED,
        MISSING,
        MISMATCH
    }

    public record Resolution(
            ResolutionStatus status, PortBindingDescriptor binding, String reason) {
        public boolean matched() {
            return status == ResolutionStatus.MATCHED && binding != null;
        }

        public static Resolution matched(PortBindingDescriptor binding) {
            return new Resolution(ResolutionStatus.MATCHED, Objects.requireNonNull(binding), "");
        }

        public static Resolution missing(String reason) {
            return new Resolution(ResolutionStatus.MISSING, null, reason == null ? "" : reason);
        }

        public static Resolution mismatch(String reason) {
            return new Resolution(ResolutionStatus.MISMATCH, null, reason == null ? "" : reason);
        }
    }

    /**
     * Compiled binding descriptor frozen into {@link RelayPlan}. Maps a {@link StandardPortId} to
     * the internal 6502 {@code panelElements} key while preserving double-slip/crossover turnout
     * grouping and target rack indices.
     */
    public record PortBindingDescriptor(
            String elementKey,
            StandardPortId primaryPort,
            Set<String> memberForks,
            boolean maintained,
            boolean requiresSealConfirm,
            List<Integer> targetRacks) {
        public PortBindingDescriptor {
            Objects.requireNonNull(elementKey, "elementKey");
            Objects.requireNonNull(primaryPort, "primaryPort");
            memberForks = sortedSet(memberForks);
            if (targetRacks == null || targetRacks.isEmpty()) {
                targetRacks = List.of();
            } else {
                var sorted = new TreeSet<Integer>(targetRacks);
                targetRacks = List.copyOf(sorted);
            }
        }

        public static boolean isMaintainedRole(Role role) {
            return role != null && role.maintained();
        }

        public static boolean isSealConfirmPort(StandardPortId port) {
            return port.role() == Role.YA || port.role() == Role.ZRA
                    || port.role() == Role.YZSA || port.role() == Role.ZFZA
                    || port instanceof BlockPort && (port.role() == Role.FLA
                            || port.role() == Role.JFA || port.role() == Role.FFA)
                    || (port instanceof SectionPort || port instanceof BlockPort)
                            && port.role() == Role.SGA;
        }

        public static Resolution resolve(
                List<PortBindingDescriptor> descriptors, StandardPortId requested) {
            Objects.requireNonNull(descriptors, "descriptors");
            Objects.requireNonNull(requested, "requested");
            return switch (requested) {
                case SignalPort req -> {
                    PortBindingDescriptor found = null;
                    for (var d : descriptors) {
                        if (d.primaryPort() instanceof SignalPort p
                                && p.area().equals(req.area())
                                && p.signalId().equals(req.signalId())
                                && p.role() == req.role()) {
                            if (found != null)
                                yield Resolution.mismatch("信号机端口绑定重复: " + req.encode());
                            found = d;
                        }
                    }
                    yield found != null
                            ? Resolution.matched(found)
                            : Resolution.missing("未找到信号机端口: " + req.encode());
                }
                case PointPort req -> {
                    PortBindingDescriptor found = null;
                    for (var d : descriptors) {
                        if (d.primaryPort() instanceof PointPort p
                                && p.area().equals(req.area())
                                && p.role() == req.role()
                                && d.memberForks().contains(req.forkId())) {
                            if (found != null)
                                yield Resolution.mismatch("道岔控制组重叠: " + req.encode());
                            found = d;
                        }
                    }
                    yield found != null
                            ? Resolution.matched(found)
                            : Resolution.missing("未找到道岔端口: " + req.encode());
                }
                case SectionPort req -> {
                    PortBindingDescriptor found = null;
                    for (var d : descriptors) {
                        if (d.primaryPort() instanceof SectionPort p
                                && p.area().equals(req.area())
                                && p.sectionId().equals(req.sectionId())
                                && p.role() == req.role()) {
                            if (found != null)
                                yield Resolution.mismatch("区段端口绑定重复: " + req.encode());
                            found = d;
                        }
                    }
                    yield found != null
                            ? Resolution.matched(found)
                            : Resolution.missing("未找到区段端口: " + req.encode());
                }
                case ZonePort req -> {
                    PortBindingDescriptor exact = null;
                    boolean sawOverlap = false;
                    for (var d : descriptors) {
                        if (d.primaryPort() instanceof ZonePort p
                                && p.area().equals(req.area())
                                && p.role() == req.role()) {
                            if (p.zoneId().equals(req.zoneId()) && d.memberForks().equals(req.forkIds())) {
                                if (exact != null)
                                    yield Resolution.mismatch("咽喉端口绑定重复: " + req.encode());
                                exact = d;
                            } else if (!Collections.disjoint(d.memberForks(), req.forkIds())) {
                                sawOverlap = true;
                            }
                        }
                    }
                    if (exact != null) yield Resolution.matched(exact);
                    yield sawOverlap
                            ? Resolution.mismatch("咽喉道岔集合与机架图纸不匹配: " + req.encode())
                            : Resolution.missing("未找到咽喉端口: " + req.encode());
                }
                case BlockPort req -> {
                    PortBindingDescriptor found = null;
                    for (var d : descriptors) {
                        if (d.primaryPort() instanceof BlockPort p
                                && p.area().equals(req.area())
                                && p.gateId().equals(req.gateId())
                                && p.role() == req.role()) {
                            if (found != null)
                                yield Resolution.mismatch("闭塞端口绑定重复: " + req.encode());
                            found = d;
                        }
                    }
                    yield found != null
                            ? Resolution.matched(found)
                            : Resolution.missing("未找到闭塞端口: " + req.encode());
                }
            };
        }
    }

    static Set<String> sortedSet(Collection<String> values) {
        if (values == null || values.isEmpty()) return Set.of();
        var sorted = new TreeSet<String>();
        for (String v : values) if (v != null && !v.isEmpty()) sorted.add(v);
        if (sorted.isEmpty()) return Set.of();
        return Collections.unmodifiableSet(new LinkedHashSet<>(sorted));
    }
}
