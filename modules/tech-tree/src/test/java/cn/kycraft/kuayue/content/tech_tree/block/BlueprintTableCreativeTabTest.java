package cn.kycraft.kuayue.content.tech_tree.block;

import cn.kycraft.kuayue.creative.KuaYueCreativeTabs;
import cn.kycraft.lattice.registration.minecraft.item.ItemRegModifiers;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class BlueprintTableCreativeTabTest {

    @Test
    void blueprintTableItemTargetsTheMainTab() {
        assertEquals("kuayue:kuayue_main", KuaYueCreativeTabs.KUAYUE_MAIN_TAB.resolveId().toString());
        assertEquals(
                KuaYueCreativeTabs.KUAYUE_MAIN_TAB.resolveId(),
                BlueprintTableRegistry.ITEM.transform(ItemRegModifiers.TYPE_TABS_TO_MODIFIERS, null)
        );
        assertSame(BlueprintTableRegistry.BLOCK, BlueprintTableRegistry.ITEM.getParentReg());
    }
}
