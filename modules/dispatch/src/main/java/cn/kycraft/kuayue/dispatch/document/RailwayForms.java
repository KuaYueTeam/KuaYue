package cn.kycraft.kuayue.dispatch.document;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.content.document.HandheldDocuments;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.List;

/** Common item registration. A document is a display object and confers no movement authority. */
public final class RailwayForms {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KuaYue.MODID);
    private static final EnumMap<RailwayForm, DeferredItem<Item>> FORMS = new EnumMap<>(RailwayForm.class);

    private RailwayForms() {}

    /** Reserve the item names before data-driven registration begins. */
    public static void register(IEventBus bus) {
        for (var form : RailwayForm.values()) {
            DeferredItem<Item> item = ITEMS.register(form.id(), FormItem::new);
            KuaYue.reserveClaim("minecraft:item", item.getId());
            FORMS.put(form, item);
        }
        ITEMS.register(bus);
        bus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES)
                FORMS.values().forEach(item -> event.accept(item.get()));
        });
    }

    /** Look up a form after item registration. */
    public static Item item(RailwayForm form) {
        return FORMS.get(form).get();
    }

    private static final class FormItem extends Item {
        FormItem() {
            super(new Properties().stacksTo(1));
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            var stack = player.getItemInHand(hand);
            if (level.isClientSide()) HandheldDocuments.inspect(stack);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tips, TooltipFlag flag) {
            tips.add(Component.translatable("kuayue.document.inspect").withStyle(ChatFormatting.GRAY));
            tips.add(Component.translatable("kuayue.document.approximation").withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
