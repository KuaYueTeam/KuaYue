package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.ChannelKey;
import cn.kycraft.kuayue.interlocking.design.FieldIndex;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.JointEnd;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;

import java.util.*;

/**
 * Compiled, immutable pure-CBI station installation artifact ({@code .cbi_plan} VFS file carried on
 * a USB drive). Strictly local to one station: contains zero remote station IDs, names,
 * coordinates, interlocking types, or remote routes.
 */
public record CbiPlan(
        int version,
        String stationName,
        String dimension,
        Set<String> managedAreas,
        CbiInterlockingTable table,
        CbiConditionHooks hooks,
        Map<String, Site> fieldSites,
        List<ChannelKey> externalPorts) {
    /**
     * Local physical site binding descriptor (self-contained public mirror independent of {@code
     * RelayPlan.Site}).
     */
    public record Site(
            InterlockingPlan.Device device,
            SurveyRails.Gate gate,
            List<JointEnd> ends,
            SurveyRails.Point joint,
            int machineSlot,
            boolean inverted,
            StationDesign.Profile profile) implements FieldIndex.Site {
        public Site {
            Objects.requireNonNull(device, "device");
            ends = ends == null ? List.of() : List.copyOf(ends);
            profile = profile == null ? StationDesign.Profile.EMPTY : profile;
        }
    }

    public CbiPlan {
        if (stationName == null || stationName.isBlank()) {
            throw new IllegalArgumentException("CBI 计划缺少站名");
        }
        if (dimension == null || dimension.isBlank()) {
            throw new IllegalArgumentException("CBI 计划缺少维度");
        }
        Objects.requireNonNull(table, "table");
        hooks = hooks == null ? CbiConditionHooks.EMPTY : hooks;
        var sortedAreas = new TreeSet<String>();
        if (managedAreas != null) {
            for (var a : managedAreas) if (a != null && !a.isBlank()) sortedAreas.add(a);
        }
        if (sortedAreas.isEmpty()) {
            sortedAreas.addAll(table.managedAreas());
        }
        managedAreas = Collections.unmodifiableSet(new LinkedHashSet<>(sortedAreas));
        table = table.copy();
        fieldSites =
                fieldSites == null
                        ? Map.of()
                        : Collections.unmodifiableMap(new LinkedHashMap<>(fieldSites));
        externalPorts = externalPorts == null ? List.of() : List.copyOf(externalPorts);
    }

    public List<PortBindingDescriptor> portBindings() {
        return table.portBindings();
    }

    public List<String> validate() {
        var errors = new ArrayList<String>();
        if (version != CbiPlanCodec.VERSION) {
            errors.add("不支持的 CBI 计划版本: " + version);
        }
        if (stationName.isBlank()) errors.add("缺少站名");
        if (dimension.isBlank()) errors.add("缺少维度");
        if (managedAreas.isEmpty()) errors.add("缺少管辖图幅");
        errors.addAll(table.validate());
        errors.addAll(hooks.validate());
        return errors;
    }

    public static CbiPlan compile(
            String stationName,
            String dimension,
            Set<String> managedAreas,
            CbiInterlockingTable table,
            CbiConditionHooks hooks) {
        return compile(stationName, dimension, managedAreas, table, hooks, Map.of(), List.of());
    }

    public static CbiPlan compile(
            String stationName,
            String dimension,
            Set<String> managedAreas,
            CbiInterlockingTable table,
            CbiConditionHooks hooks,
            Map<String, Site> fieldSites,
            List<ChannelKey> externalPorts) {
        var plan =
                new CbiPlan(
                        CbiPlanCodec.VERSION,
                        stationName,
                        dimension,
                        managedAreas,
                        table,
                        hooks,
                        fieldSites,
                        externalPorts);
        var errors = plan.validate();
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(
                    "CBI 计划校验失败: " + String.join("; ", errors));
        }
        return plan;
    }

    /**
     * Compiles a {@link CbiPlan} directly from an {@link InterlockingProject} without needing any
     * TD5 panel layout or 6502 combination compilation.
     */
    public static CbiPlan compile(InterlockingProject project, String stationName) {
        return compile(project, stationName, CbiConditionHooks.EMPTY);
    }

    public static CbiPlan compile(
            InterlockingProject project, String stationName, CbiConditionHooks hooks) {
        Objects.requireNonNull(project, "project");
        var table = CbiInterlockingTable.generate(project);
        String dim = "minecraft:overworld";
        for (var sheet : project.sheets) {
            if (!sheet.dimension().isBlank()) {
                dim = sheet.dimension();
                break;
            }
        }
        String resolvedName =
                stationName == null || stationName.isBlank()
                        ? (project.sheets.isEmpty() ? "CBI 车站" : project.sheets.getFirst().name())
                        : stationName;

        var sites = new LinkedHashMap<String, Site>();
        for (var dev : project.plan.devices.values()) {
            if (!project.plan.managedAreas.contains(dev.area())
                    || project.plan.external.contains(dev.id())) continue;
            var gate = project.plan.signals.get(dev.id());
            var ends = project.plan.jointEnds(dev.id());
            var joint = project.plan.jointLocations.get(dev.id());
            int slot = project.plan.machineSlots.getOrDefault(dev.id(), 0);
            boolean inverted =
                    dev.kind() == InterlockingPlan.Kind.POINTS && project.inverted(dev.id());
            var profile =
                    gate != null && gate.entry()
                            ? project.station.profile(dev.id())
                            : StationDesign.Profile.EMPTY;
            sites.put(dev.id(), new Site(dev, gate, ends, joint, slot, inverted, profile));
        }

        var externalPorts = new ArrayList<ChannelKey>();
        for (var bg : table.blockGates().values()) {
            if (bg.terminalId() == null) continue;
            externalPorts.add(
                    ChannelKey.terminal(
                            dim, bg.terminalId(), ChannelKey.Port.POS, ChannelKey.Direction.TX));
            externalPorts.add(
                    ChannelKey.terminal(
                            dim, bg.terminalId(), ChannelKey.Port.POS, ChannelKey.Direction.RX));
            externalPorts.add(
                    ChannelKey.terminal(
                            dim, bg.terminalId(), ChannelKey.Port.NEG, ChannelKey.Direction.TX));
            externalPorts.add(
                    ChannelKey.terminal(
                            dim, bg.terminalId(), ChannelKey.Port.NEG, ChannelKey.Direction.RX));
            if (bg.profile().axle()) {
                externalPorts.add(
                        ChannelKey.terminal(
                                dim,
                                bg.terminalId(),
                                ChannelKey.Port.AXLE,
                                ChannelKey.Direction.RX));
            }
        }

        return compile(
                resolvedName,
                dim,
                project.plan.managedAreas,
                table,
                hooks == null ? CbiConditionHooks.EMPTY : hooks,
                sites,
                externalPorts);
    }
}
