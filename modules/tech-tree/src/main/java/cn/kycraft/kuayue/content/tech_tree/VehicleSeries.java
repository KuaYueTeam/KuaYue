package cn.kycraft.kuayue.content.tech_tree;

import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;

import net.minecraft.resources.ResourceLocation;

import java.util.List;

public enum VehicleSeries {
    MATERIALS("Materials", "weathering_resistant_steel_ingot", "weathering_resistant_steel_board",
            "weathering_resistant_steel_pole"),
    PASSENGER_22("Type 22", "carriage_22"),
    DONGFANGHONG("Dongfanghong", "head_dfh21"),
    DONGFENG("Dongfeng", "head_df5", "head_df11", "head_df21", "head_df11g"),
    SHAOSHAN("Shaoshan", "head_ss3", "head_ss8"),
    METER_GAUGE("Meter gauge", "carriage_m1"),
    PASSENGER_25("Type 25", "carriage_25b", "carriage_25g", "carriage_25z", "carriage_25k", "carriage_25t"),
    INDUSTRIAL("Industrial", "head_jy290"),
    FREIGHT("Freight", "freight_c70", "freight_nx70"),
    HEXIE("Hexie", "head_hxd3d"),
    ASSEMBLY("Assembly", "carriage_marshalled"),
    EMU("EMU", "carriage_cr200j");

    public static final ResourceLocation GROUP = ResourceLocation.fromNamespaceAndPath("kuayue", "carriage_blueprint_group");

    public final String fallbackName;
    private final List<String> vehicles;

    VehicleSeries(String fallbackName, String... vehicles) {
        this.fallbackName = fallbackName;
        this.vehicles = List.of(vehicles);
    }

    public List<TreeSnapshot.NodeView> nodes() {
        return vehicles.stream()
                .map(vehicle -> new NodeLocation(GROUP.getNamespace(), GROUP.getPath(), nodeName(vehicle)))
                .map(ClientTreeState.nodes()::get)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public net.minecraft.network.chat.Component caption() {
        return net.minecraft.network.chat.Component.translatableWithFallback(
                "tech_tree.vehicle_series." + name().toLowerCase(java.util.Locale.ROOT), fallbackName);
    }

    public String progress() {
        var entries = nodes();
        long completed = entries.stream().filter(node -> ClientTreeState.unlocked(node.location())).count();
        return completed + "/" + entries.size();
    }

    public List<VehicleSeries> missingPrerequisites() {
        var prerequisites = new java.util.LinkedHashSet<VehicleSeries>();
        for (var node : nodes()) {
            for (NodeLocation parent : node.prev()) {
                VehicleSeries series = of(parent);
                if (series != null && series != this && !ClientTreeState.unlocked(parent)) prerequisites.add(series);
            }
        }
        return List.copyOf(prerequisites);
    }

    private String nodeName(String vehicle) {
        return "node_" + vehicle + (this == MATERIALS ? "" : "_blueprint");
    }

    public static VehicleSeries of(NodeLocation location) {
        if (!GROUP.equals(location.groupId())) return null;
        for (VehicleSeries series : values()) {
            for (String vehicle : series.vehicles) {
                if (location.name().equals(series.nodeName(vehicle))) return series;
            }
        }
        return null;
    }
}
