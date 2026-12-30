package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.dispatch.StationObservation.State;
import cn.kycraft.kuayue.dispatch.StationObservation;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import java.util.*;

/**
 * Standard telemetry declaration frozen in {@link RelayPlan} (completely decoupled from TD5
 * drawings) and immutable runtime snapshot pushed to workstation CBI displays by both 6502
 * interface cabinets and pure CBI interlocking machines.
 */
public final class StationTelemetry {
    private StationTelemetry() {}

    private static State reading(Value value) {
        return switch (value) {
            case ON -> State.ON;
            case OFF -> State.OFF;
            case UNKNOWN -> State.UNKNOWN;
        };
    }

    public enum PointPosition {
        NORMAL,
        REVERSE,
        LOST,
        UNKNOWN
    }

    public record SignalIndication(
            String area,
            String signalId,
            String name,
            Map<String, Page> lampFeedbackPages,
            Page validPage,
            Page openPage) {
        public SignalIndication {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(signalId, "signalId");
            name = name == null ? signalId : name;
            lampFeedbackPages =
                    lampFeedbackPages == null || lampFeedbackPages.isEmpty()
                            ? Map.of()
                            : Collections.unmodifiableMap(new LinkedHashMap<>(lampFeedbackPages));
        }
    }

    public record SectionIndication(
            String area,
            String sectionId,
            String name,
            Page occupiedPage,
            Page validPage,
            Page lockedPage,
            Page unlockingPage) {
        public SectionIndication {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(sectionId, "sectionId");
            name = name == null ? sectionId : name;
        }
    }

    public record PointIndication(
            String area,
            String forkId,
            String name,
            Set<String> groupForks,
            Page normalPage,
            Page reversePage,
            Page validPage,
            Page singleLockedPage,
            Page sectionLockedPage) {
        public PointIndication {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(forkId, "forkId");
            name = name == null ? forkId : name;
            groupForks = StandardPorts.sortedSet(groupForks);
        }
    }

    public record BlockIndication(
            String area,
            String gateId,
            String name,
            Map<String, Page> lampPages,
            Page bellPage,
            Page axleHealthyPage,
            Page axleClearPage,
            Page axleOccupiedPage) {
        public BlockIndication {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(gateId, "gateId");
            name = name == null ? gateId : name;
            lampPages =
                    lampPages == null || lampPages.isEmpty()
                            ? Map.of()
                            : Collections.unmodifiableMap(new LinkedHashMap<>(lampPages));
        }
    }

    public record ZoneIndication(
            String area,
            Set<String> forkIds,
            String zoneId,
            Set<String> signals,
            Set<String> tracks,
            String name,
            Page yzsjPage,
            Page alarmPage,
            Page timer3mPage,
            Page timer30sPage) {
        public ZoneIndication {
            signals = Set.copyOf(signals);
            tracks = Set.copyOf(tracks);
            Objects.requireNonNull(area, "area");
            forkIds = StandardPorts.sortedSet(forkIds);
            name = name == null ? "" : name;
        }
    }

    public record StandardIndications(
            List<SignalIndication> signals,
            List<SectionIndication> sections,
            List<PointIndication> points,
            List<BlockIndication> blocks,
            List<ZoneIndication> zones) {
        public static final StandardIndications EMPTY =
                new StandardIndications(List.of(), List.of(), List.of(), List.of(), List.of());

        public StandardIndications {
            signals = signals == null ? List.of() : List.copyOf(signals);
            sections = sections == null ? List.of() : List.copyOf(sections);
            points = points == null ? List.of() : List.copyOf(points);
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
            zones = zones == null ? List.of() : List.copyOf(zones);
        }

        public boolean isEmpty() {
            return signals.isEmpty()
                    && sections.isEmpty()
                    && points.isEmpty()
                    && blocks.isEmpty()
                    && zones.isEmpty();
        }
    }

    public record SignalSnapshot(
            String area,
            String signalId,
            String name,
            Set<String> litLamps,
            Set<String> aspects,
            Value valid,
            Value open,
            boolean online) implements StationObservation.Signal {
        @Override public State opening() {
            return online && valid == Value.ON ? reading(open) : State.UNKNOWN;
        }

        public SignalSnapshot {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(signalId, "signalId");
            name = name == null ? signalId : name;
            litLamps = StandardPorts.sortedSet(litLamps);
            aspects = StandardPorts.sortedSet(aspects);
            valid = valid == null ? Value.UNKNOWN : valid;
            open = open == null ? Value.UNKNOWN : open;
        }
    }

    public record SectionSnapshot(
            String area,
            String sectionId,
            String name,
            Value occupied,
            Value valid,
            Value locked,
            Value unlocking,
            boolean online) implements StationObservation.Section {
        @Override public State occupancy() {
            return online && valid == Value.ON ? reading(occupied) : State.UNKNOWN;
        }

        @Override public State lock() { return reading(locked); }
        @Override public State releasing() { return reading(unlocking); }

        public SectionSnapshot {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(sectionId, "sectionId");
            name = name == null ? sectionId : name;
            // 6502 与 CBI 共用同一表示。失联仍保留 online 标记，区段一律按异常占用。
            if (!online || valid != Value.ON || occupied == null || occupied == Value.UNKNOWN) {
                occupied = Value.ON;
                valid = Value.OFF;
            }
            locked = locked == null ? Value.UNKNOWN : locked;
            unlocking = unlocking == null ? Value.UNKNOWN : unlocking;
        }
    }

    public record PointSnapshot(
            String area,
            String forkId,
            String name,
            Set<String> groupForks,
            PointPosition position,
            Value valid,
            Value singleLocked,
            Value sectionLocked,
            boolean online,
            boolean inverted) implements StationObservation.Point {
        @Override public boolean proves(boolean reverse) {
            return online && valid == Value.ON
                    && position == (reverse != inverted ? PointPosition.REVERSE : PointPosition.NORMAL);
        }

        /** Compatibility for installations whose normal contact denotes physical normal. */
        public PointSnapshot(String area, String forkId, String name, Set<String> groupForks,
                PointPosition position, Value valid, Value singleLocked, Value sectionLocked,
                boolean online) {
            this(area, forkId, name, groupForks, position, valid, singleLocked, sectionLocked, online, false);
        }

        public PointSnapshot {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(forkId, "forkId");
            name = name == null ? forkId : name;
            groupForks = StandardPorts.sortedSet(groupForks);
            position = position == null ? PointPosition.UNKNOWN : position;
            valid = valid == null ? Value.UNKNOWN : valid;
            singleLocked = singleLocked == null ? Value.UNKNOWN : singleLocked;
            sectionLocked = sectionLocked == null ? Value.UNKNOWN : sectionLocked;
        }
    }

    public record BlockSnapshot(
            String area,
            String gateId,
            String name,
            Map<String, Value> lamps,
            Value bell,
            Value axleHealthy,
            Value axleClear,
            Value axleOccupied,
            boolean online) {
        public BlockSnapshot {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(gateId, "gateId");
            name = name == null ? gateId : name;
            lamps =
                    lamps == null || lamps.isEmpty()
                            ? Map.of()
                            : Collections.unmodifiableMap(new LinkedHashMap<>(lamps));
            bell = bell == null ? Value.UNKNOWN : bell;
            axleHealthy = axleHealthy == null ? Value.UNKNOWN : axleHealthy;
            axleClear = axleClear == null ? Value.UNKNOWN : axleClear;
            axleOccupied = axleOccupied == null ? Value.UNKNOWN : axleOccupied;
        }
    }

    public record ZoneSnapshot(
            String area,
            Set<String> forkIds,
            String zoneId,
            String name,
            Value yzsj,
            Value alarm,
            Value timer3m,
            Value timer30s,
            boolean online) {
        public ZoneSnapshot(String area, Set<String> forks, String name, Value yzsj, Value alarm,
                            Value longDelay, Value shortDelay, boolean online) {
            this(area, forks, "", name, yzsj, alarm, longDelay, shortDelay, online);
        }

        public ZoneSnapshot {
            Objects.requireNonNull(area, "area");
            forkIds = StandardPorts.sortedSet(forkIds);
            name = name == null ? "" : name;
            yzsj = yzsj == null ? Value.UNKNOWN : yzsj;
            alarm = alarm == null ? Value.UNKNOWN : alarm;
            timer3m = timer3m == null ? Value.UNKNOWN : timer3m;
            timer30s = timer30s == null ? Value.UNKNOWN : timer30s;
        }
    }

    public record StationTelemetrySnapshot(
            List<SignalSnapshot> signals,
            List<SectionSnapshot> sections,
            List<PointSnapshot> points,
            List<BlockSnapshot> blocks,
            List<ZoneSnapshot> zones,
            boolean online,
            Set<String> disconnectedAreas) implements StationObservation {

        public StationTelemetrySnapshot {
            signals = signals == null ? List.of() : List.copyOf(signals);
            sections = sections == null ? List.of() : List.copyOf(sections);
            points = points == null ? List.of() : List.copyOf(points);
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
            zones = zones == null ? List.of() : List.copyOf(zones);
            disconnectedAreas = StandardPorts.sortedSet(disconnectedAreas);
        }

        public Optional<SignalSnapshot> signal(String signalId) {
            for (var s : signals) if (s.signalId().equals(signalId)) return Optional.of(s);
            return Optional.empty();
        }

        public Optional<SectionSnapshot> section(String sectionId) {
            for (var s : sections) if (s.sectionId().equals(sectionId)) return Optional.of(s);
            return Optional.empty();
        }

        public Optional<PointSnapshot> point(String forkId) {
            for (var p : points) if (p.forkId().equals(forkId)) return Optional.of(p);
            return Optional.empty();
        }

        public Optional<BlockSnapshot> block(String gateId) {
            for (var b : blocks) if (b.gateId().equals(gateId)) return Optional.of(b);
            return Optional.empty();
        }

        public Optional<ZoneSnapshot> zone(Set<String> forkIds) {
            var target = StandardPorts.sortedSet(forkIds);
            var found = zones.stream().filter(z -> z.forkIds().equals(target)).limit(2).toList();
            return found.size() == 1 ? Optional.of(found.getFirst()) : Optional.empty();
        }

        /** Select by installation identity, with point membership checked for a changed plan. */
        public Optional<ZoneSnapshot> zone(StandardPorts.ZonePort port) {
            return zones.stream().filter(z -> z.area().equals(port.area()) && z.zoneId().equals(port.zoneId())
                    && z.forkIds().equals(port.forkIds())).findFirst();
        }
    }

    /** Normalize feedback port names like {@code "显示 UU"} to compact aspect codes like {@code "UU"}. */
    static String aspectCode(String memberKey) {
        if (memberKey.startsWith("显示 ")) return memberKey.substring(3);
        if (memberKey.startsWith("亮")) return memberKey.substring(1);
        return memberKey;
    }
}
