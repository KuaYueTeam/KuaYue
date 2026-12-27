package cn.kycraft.kuayue.dispatch;

import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.storage.Workstation;

import net.minecraft.server.level.ServerPlayer;

import java.util.function.Function;

/**
 * Common/server SPI for read-only station monitoring. Client-only UI factories live in
 * {@code cn.kycraft.kuayue.dispatch.client.StationMonitorClient}.
 */
public final class StationMonitor {
    private StationMonitor() {}

    /**
     * Navigation and local number reports only. No interlocking control operation crosses this SPI.
     */
    public enum Query {
        REFRESH,
        SELECT_HOST,
        LOAD_SCREEN,
        GENERATE_TEMP_SCREEN,
        REPORT_TRAIN
    }

    /** Server thread only, after checking the open menu and workstation. */
    @FunctionalInterface
    public interface Session {
        void query(ServerPlayer player, int menuId, Query query, String argument, long revision);
    }

    /** Implemented by a menu embedding a read-only station view. */
    public interface Holder {
        Session stationMonitor();
    }

    private static final ModuleService<Function<Workstation, Session>> sessions =
            new ModuleService<>("调监会话");

    /** Registers the server provider during module initialization. */
    public static void register(Function<Workstation, Session> factory) {
        sessions.bind(factory);
    }

    /** Returns a menu-scoped server session, or null for a client placeholder. */
    public static Session open(Workstation computer) {
        return computer == null ? null : sessions.require().apply(computer);
    }
}
