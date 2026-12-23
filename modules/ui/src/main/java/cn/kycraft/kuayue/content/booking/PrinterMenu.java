package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.Workstation;
import com.lowdragmc.lowdraglib2.gui.factory.*;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.math.Size;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import java.util.List;

final class PrinterMenu implements PlayerUIMenuType.PlayerUIHolder {
    static final ResourceLocation ID = ResourceLocation.parse("kuayue:drawing_printer");
    private final OfficeDevice device;
    private final SimpleContainer slots;

    PrinterMenu(OfficeDevice device) {
        this.device = device;
        slots = device == null ? new SimpleContainer(4) : device.slots;
    }

    static void open(ServerPlayer p, OfficeDevice device) {
        var holder = new PrinterMenu(device);
        p.openMenu(new SimpleMenuProvider((id, inv, player) ->
                new ModularUIContainerMenu(LDMenuTypes.PLAYER_UI.get(), id, inv, holder),
                Component.literal("图纸扫描打印机")), buf -> buf.writeResourceLocation(ID));
        if (device.linkedHost() == null) p.sendSystemMessage(Component.literal("请用数据连接线缆将打印机连接至电脑"));
    }

    @Override public boolean isStillValid(Player p) {
        return !(p instanceof ServerPlayer server) || device != null && device.nearby(server);
    }

    private static void at(UIElement root, UIElement e, int x, int y, int width, int height) {
        root.addChild(e.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(x).top(y).width(width).height(height)));
    }

    @Override public ModularUI createUI(Player p) {
        var root = new UIElement().addClass("panel_bg").layout(l -> l.width(190).height(161));
        var names = List.of("原稿", "耗材", "成品 A", "成品 B");
        for (int i = 0; i < 4; ++i) {
            int index = i;
            var slot = new Slot(slots, index, 0, 0) {
                @Override public boolean mayPlace(ItemStack stack) {
                    var codec = Workstation.Programs.drawings();
                    return index == 0 ? codec.isDrawing(stack) : index == 1 && codec.isBlank(stack);
                }
            };
            at(root, new ItemSlot(slot), 18 + i * 44, 27, 18, 18);
            if (p.level().isClientSide) at(root, new Label().setText(Component.literal(names.get(i))
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY)), 15 + i * 44, 12, 42, 12);
        }
        if (p.level().isClientSide) at(root, new Label().setText(Component.literal("在电脑上选择「扫描与打印」")
                .withStyle(net.minecraft.ChatFormatting.DARK_GRAY)), 14, 50, 164, 12);
        for (int i = 0; i < 36; i++) at(root, new ItemSlot(new Slot(p.getInventory(),
                i < 27 ? i + 9 : i - 27, 0, 0)), 14 + 18 * (i % 9), i < 27 ? 65 + 18 * (i / 9) : 127, 18, 18);
        return ModularUI.of(UI.of(root,
                p.level().isClientSide ? List.of(StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.MC)) : List.of(),
                s -> Size.of(190, 161)), p);
    }
}
