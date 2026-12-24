package cn.kycraft.kuayue.interlocking.dispatch.client;

import cn.kycraft.kuayue.client.ui.DeskPaint;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import net.minecraft.world.entity.player.Player;

import java.util.Objects;
import java.util.function.BiFunction;

/**
 * Client-only UI hooks for read-only station monitoring views, strictly separated from common SPI
 * {@link cn.kycraft.kuayue.interlocking.dispatch.StationMonitor} so dedicated servers never touch
 * client graphics classes.
 */
public final class StationMonitorClient {
    private StationMonitorClient() {}

    /** Station canvas for a station workstation with its own title, menu and keyboard. */
    public interface Surface {
        void tick();

        boolean draw(int width, int height, int top, int bottom);

        boolean key(int key);

        boolean character(int code);

        void wheel(int direction);

        void labels();

        void numbers();

        void codes();

        default void pan(int dx, int dy) {}

        default void resetView() {}

        default String status() {
            return "";
        }

        default boolean alarm() {
            return false;
        }
    }

    private static volatile BiFunction<Player, DeskPaint, Surface> surfaces;
    private static volatile BiFunction<Player, Runnable, UIElement> views;

    /** Registers a client-only embedded surface factory during client setup. */
    public static void registerSurface(BiFunction<Player, DeskPaint, Surface> factory) {
        surfaces = Objects.requireNonNull(factory);
    }

    /** Builds a client-only embedded station surface. */
    public static Surface surface(Player player, DeskPaint paint) {
        if (surfaces == null) throw new IllegalArgumentException("未安装站场调监组件");
        return surfaces.apply(player, paint);
    }

    /** Registers a client-only standalone view factory during client setup. */
    public static void registerView(BiFunction<Player, Runnable, UIElement> factory) {
        views = Objects.requireNonNull(factory);
    }

    /** Builds a client panel. The callback restores the original dispatch desktop. */
    public static UIElement view(Player player, Runnable back) {
        if (views == null) throw new IllegalArgumentException("未安装站场调监组件");
        return views.apply(player, back);
    }
}
