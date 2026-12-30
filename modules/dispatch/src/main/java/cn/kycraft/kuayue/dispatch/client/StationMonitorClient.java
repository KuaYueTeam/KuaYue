package cn.kycraft.kuayue.dispatch.client;

import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.client.ui.DeskPaint;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import net.minecraft.world.entity.player.Player;

import java.util.function.BiFunction;

/**
 * Client-only UI hooks for read-only station monitoring views, strictly separated from common SPI
 * {@link cn.kycraft.kuayue.dispatch.StationMonitor} so dedicated servers never touch
 * client graphics classes.
 */
public final class StationMonitorClient {
    private StationMonitorClient() {}

    /** Station canvas for a station workstation with its own title, menu and keyboard. */
    public interface Surface {
        /** Whether the station diagram is ready to receive its saved viewport. */
        default boolean ready() { return false; }

        /** Capture or restore the visible station canvas without submitting a report. */
        default void presentation(net.minecraft.nbt.CompoundTag view, boolean restore) {}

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

    private static final ModuleService<BiFunction<Player, DeskPaint, Surface>> surfaces =
            new ModuleService<>("站场调监嵌入画面");
    /** Standalone monitor navigation. Its caption identifies where closing this view leads. */
    public record Back(String caption, Runnable action) {}

    private static final ModuleService<BiFunction<Player, Back, UIElement>> views =
            new ModuleService<>("站场调监窗口");

    /** Registers a client-only embedded surface factory during client setup. */
    public static void registerSurface(BiFunction<Player, DeskPaint, Surface> factory) {
        surfaces.bind(factory);
    }

    /** Builds a client-only embedded station surface. */
    public static Surface surface(Player player, DeskPaint paint) {
        return surfaces.require().apply(player, paint);
    }

    /** Registers a client-only standalone view factory during client setup. */
    public static void registerView(BiFunction<Player, Back, UIElement> factory) {
        views.bind(factory);
    }

    /** Builds a client panel with the calling desk’s return action. */
    public static UIElement view(Player player, Back back) {
        return views.require().apply(player, back);
    }
}
