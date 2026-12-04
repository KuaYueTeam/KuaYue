package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.signage.init.SignageRegistries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * Client-only registrations for the signage module.
 */
public final class SignageClientEvents {

    private SignageClientEvents() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(SignageClientEvents::onRegisterMenuScreens);
    }

    private static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(SignageRegistries.LAQUERED_BOARD_MENU.get(), LaqueredBoardScreen::new);
    }
}
