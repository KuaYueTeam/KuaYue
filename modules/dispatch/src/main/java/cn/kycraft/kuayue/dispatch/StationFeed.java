package cn.kycraft.kuayue.dispatch;

import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.storage.Workstation;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

import java.util.*;
import java.util.function.Supplier;

/** Station interface. Only verified station drawings and indications cross the module boundary. */
public final class StationFeed {
    private StationFeed() {}

    public record Board(
            UUID site, String name, UUID host, BlockPos device, String area, byte[] drawing) {
        public Board {
            Objects.requireNonNull(site);
            Objects.requireNonNull(host);
            Objects.requireNonNull(area);
            Objects.requireNonNull(device);
            Objects.requireNonNull(drawing);
        }
    }

    public record Source(Board board, Workstation terminal) {}

    public interface Provider {
        List<Board> boards(ServerLevel level, Workstation terminal, String file);

        StationMonitor.Session monitor(Supplier<List<Source>> sources, boolean local);

        /** Read changed registrations after the durable station cursor, independent of screen paging. */
        CompoundTag reports(ServerLevel level, Board board, long after);

        boolean sameStock(String area, UUID registered, String window);
    }

    /** Operational meaning is supplied by the signed visit, never inferred from its displayed text. */
    public record Notice(String station, String text, boolean through) {
        public static final Notice NONE = new Notice("", "", false);
    }

    public interface Advice {
        /** A registered host and area reserve train registration for its STPC, even while offline. */
        boolean managed(ServerLevel level, UUID host, String area);

        /** Publish the current delivery alarm to both the station and dispatch seats. */
        void alarm(ServerLevel level, UUID host, String area, String message);

        /** Return Notice.NONE when no valid signed stage plan covers this movement. */
        Notice text(
                ServerLevel level,
                UUID host,
                String area,
                String train,
                String track,
                String window,
                boolean entry,
                boolean through,
                String direction);

        String target(ServerLevel level, UUID host, String area, String train);

        boolean collecting(ServerLevel level, UUID host, String area);

        boolean send(ServerLevel level, UUID host, String area, String train, String body);
    }

    private static final ModuleService<Provider> provider =
            new ModuleService<>("站场采集");
    private static final ModuleService<Advice> advice =
            new ModuleService<>("行车计划与无线预告");

    public static void register(Provider value) {
        provider.bind(value);
    }

    public static void registerAdvice(Advice value) {
        advice.bind(value);
    }

    public static Provider provider() {
        return provider.require();
    }

    public static Advice advice() {
        return advice.require();
    }
}
