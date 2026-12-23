package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

final class LineApprovalScreen extends BookEditScreen {
    private LineApprovalScreen(Player player, ItemStack book, InteractionHand hand) {
        super(player, book, hand);
    }

    static void open(Player player, ItemStack book, InteractionHand hand) {
        var client = Minecraft.getInstance();
        if (book.is(SignalModule.LINE_APPROVAL.getEntry())) {
            client.setScreen(new LineApprovalScreen(player, book, hand));
        } else {
            var pages = BookViewScreen.BookAccess.fromItem(book);
            if (pages != null) client.setScreen(new BookViewScreen(pages));
        }
    }

    @Override
    protected void init() {
        super.init();
        var buttons =
                children().stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .toList();
        for (var widget : buttons) {
            if (widget.getMessage().equals(Component.translatable("book.signButton")))
                removeWidget(widget);
            if (widget.getMessage().equals(CommonComponents.GUI_DONE))
                widget.setX((width - widget.getWidth()) / 2);
        }
    }
}
