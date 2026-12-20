package cn.kycraft.kuayue.spi.ui;

import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;

import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * Decouples common menu holders from client-only LDLib2 layout classes so dedicated servers
 * never reference or load {@code net.minecraft.client.*} classes when opening menus.
 */
public final class ClientUiHooks {
    private static final Map<Class<?>, BiFunction<Object, Player, ModularUI>> FACTORIES =
            new ConcurrentHashMap<>();

    private ClientUiHooks() {}

    public static <T> void register(Class<T> menuClass, BiFunction<T, Player, ModularUI> factory) {
        FACTORIES.put(menuClass, (menu, player) -> factory.apply(menuClass.cast(menu), player));
    }

    public static ModularUI create(Object menu, Player player, Supplier<ModularUI> serverFallback) {
        if (player.level().isClientSide) {
            var factory = FACTORIES.get(menu.getClass());
            if (factory != null) return factory.apply(menu, player);
        }
        return serverFallback.get();
    }
}
