package cn.kycraft.kuayue.overhead_line.tab;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@EventBusSubscriber(modid = KuaYue.MODID)
public final class OverheadCreativeTabEvents {

    private static final ResourceLocation POWER_GRID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "power_grid");

    // 按照这里的先后顺序展示。
    private static final List<String> ITEM_ORDER = List.of(
            // 第一行：线材、支架和配重
            "overhead_line_wire",
            "electronic_wire",
            "fe_contact_wire",
            "phase_insulator",
            "steel_string",
            "overhead_line_support_a1",
            "overhead_line_support_a2",
            "overhead_line_support_c",
            "overhead_line_support_c2",
            "overhead_line_support_b",
            "overhead_line_support_b2",
            "overhead_line_end_weight",
            "weight_unit",
            "weight_unit_steel",

            // 第二行：绝缘子、锚具和倒立柱
            "overhead_line_insulator_a",
            "overhead_line_insulator_a_wall",
            "overhead_line_insulator_bracket",
            "overhead_line_insulator_b",
            "overhead_line_insulator_b_wall",
            "truss_hanger_single",
            "truss_hanger_double",

            // 第三行：硬横跨
            "overhead_truss_double",
            "overhead_truss_double_ad",
            "overhead_truss_single_a",
            "overhead_truss_single_b",
            "overhead_truss_single_c",
            "overhead_truss_single_ad",
            "overhead_triangle_truss_steel",
            "overhead_triangle_truss_steel_ad",
            "overhead_truss_concrete",

            // 第四行：支柱及连接架
            "overhead_pillar_concrete",
            "overhead_pillar_concrete_truss_a",
            "overhead_pillar_concrete_truss_b",
            "overhead_square_pillar_concrete_punching",
            "overhead_pillar_steel",
            "overhead_square_pillar_steel",

            // Last six entries are weathering-resistant steel materials
            "weathering_resistant_steel_ingot",
            "weathering_resistant_steel_nugget",
            "weathering_resistant_steel_board",
            "weathering_resistant_steel_dust",
            "weathering_resistant_steel_pole",
            "weathering_resistant_steel_stick"
    );

    private static final Map<ResourceLocation, Integer> SORT_INDEX =
            createSortIndex();

    private static final Comparator<ItemStack> ITEM_COMPARATOR =
            Comparator.<ItemStack>comparingInt(stack ->
                    SORT_INDEX.getOrDefault(
                            BuiltInRegistries.ITEM.getKey(stack.getItem()),
                            Integer.MAX_VALUE
                    )
            ).thenComparing(stack ->
                    BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()
            );

    private OverheadCreativeTabEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void sortContents(BuildCreativeModeTabContentsEvent event) {
        if (!POWER_GRID.equals(event.getTabKey().location())) {
            return;
        }

        // 先分别复制两个集合，保留各自的成员和可见性。
        List<ItemStack> parentEntries =
                new ArrayList<>(event.getParentEntries());
        List<ItemStack> searchEntries =
                new ArrayList<>(event.getSearchEntries());

        reorder(
                event,
                parentEntries,
                CreativeModeTab.TabVisibility.PARENT_TAB_ONLY
        );
        reorder(
                event,
                searchEntries,
                CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY
        );
    }

    private static void reorder(
            BuildCreativeModeTabContentsEvent event,
            List<ItemStack> entries,
            CreativeModeTab.TabVisibility visibility
    ) {
        entries.sort(ITEM_COMPARATOR);

        // 已有条目必须先移除，避免重复 accept 抛出异常。
        for (ItemStack stack : entries) {
            event.remove(stack, visibility);
        }

        for (ItemStack stack : entries) {
            event.accept(stack, visibility);
        }
    }

    private static Map<ResourceLocation, Integer> createSortIndex() {
        Map<ResourceLocation, Integer> index = new HashMap<>();

        for (int i = 0; i < ITEM_ORDER.size(); i++) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                    KuaYue.MODID,
                    ITEM_ORDER.get(i)
            );
            index.put(id, i);
        }

        return Map.copyOf(index);
    }
}
