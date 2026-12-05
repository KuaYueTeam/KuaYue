package cn.kycraft.kuayue.content.tech_tree;

import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public enum ResearchCategory {
    MATERIALS("Materials", VehicleSeries.MATERIALS),
    OVERHEAD("Overhead lines"),
    ELECTRIC("Electric locomotives", VehicleSeries.SHAOSHAN, VehicleSeries.HEXIE),
    DIESEL("Diesel locomotives", VehicleSeries.DONGFANGHONG, VehicleSeries.DONGFENG, VehicleSeries.INDUSTRIAL),
    PASSENGER("Passenger", VehicleSeries.PASSENGER_22, VehicleSeries.PASSENGER_25),
    FREIGHT("Freight", VehicleSeries.FREIGHT),
    METER_GAUGE("Metre gauge", VehicleSeries.METER_GAUGE),
    ASSEMBLY("Assembly", VehicleSeries.ASSEMBLY),
    EMU("EMU", VehicleSeries.EMU);

    private final String fallback;
    public final List<VehicleSeries> series;

    ResearchCategory(String fallback, VehicleSeries... series) {
        this.fallback = fallback;
        this.series = List.of(series);
    }

    public Component caption() {
        return Component.translatableWithFallback(
                "tech_tree.category." + name().toLowerCase(Locale.ROOT), fallback);
    }

    public ResourceLocation group() {
        return this == OVERHEAD ? ResourceLocation.fromNamespaceAndPath("kuayue", "overhead_line_blueprint_group")
                : VehicleSeries.GROUP;
    }

    public List<TreeSnapshot.NodeView> nodes() {
        return this == OVERHEAD
                ? ClientTreeState.nodes().values().stream().filter(node -> node.location().groupId().equals(group())).toList()
                : series.stream().flatMap(line -> line.nodes().stream()).toList();
    }

    public List<VehicleSeries> missingPrerequisites() {
        return series.stream().flatMap(line -> line.missingPrerequisites().stream())
                .filter(line -> !series.contains(line)).distinct().toList();
    }

    public static ResearchCategory of(VehicleSeries series) {
        return Arrays.stream(values()).filter(category -> category.series.contains(series)).findFirst().orElseThrow();
    }
}
