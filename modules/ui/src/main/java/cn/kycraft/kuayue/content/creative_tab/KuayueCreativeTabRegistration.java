package cn.kycraft.kuayue.content.creative_tab;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabReg;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;

/**
 * Registers the shared blueprint {@link KuayueCreativeTab} in the creative inventory.
 *
 * <p>The tab attaches to {@link KuaYue#REGISTRY} while the Micronaut context starts, before
 * the mod registry dispatches its register events. With no explicit pack bindings, it manages
 * every active train pack as a section and every parcel as a page. It also registers the
 * creative tab's quick-schematic network payloads on the mod event bus.</p>
 */
@Context
public final class KuayueCreativeTabRegistration {

    public static final String TAB_ID = "kuayue_creative_tab";
    public static final String TITLE_KEY = "itemGroup.kuayue_creative_tab";

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    void init() {
        modEventBus.addListener(CreativeTabNetwork::register);
    }

    public static final CreativeTabReg KUAYUE_CREATIVE_TAB = new CreativeTabReg(TAB_ID)
            .title(Component.translatable(TITLE_KEY))
            .icon(() -> {
                Item item = BuiltInRegistries.ITEM.get(
                        ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "blueprint_table"));
                if (item == null || item == Items.AIR) {
                    item = Items.FILLED_MAP;
                }
                return new ItemStack(item);
            })
            // The LDLib2 UI draws the section/page title bars and scrollbar itself.
            .noScrollBar()
            .hideTitle()
            .withTabFactory(KuayueCreativeTab::new)
            .setParent(KuaYue.REGISTRY);
}
