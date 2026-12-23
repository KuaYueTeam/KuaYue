package cn.kycraft.kuayue.interlocking.dispatch;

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

        CompoundTag reports(ServerLevel level, Board board);

        boolean sameStock(String area, UUID registered, String window);
    }

    public interface Advice {
        /** Return an empty string when no valid signed stage plan covers this movement. */
        String text(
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

    private static volatile Provider provider;
    private static volatile Advice advice;

    public static void register(Provider value) {
        provider = Objects.requireNonNull(value);
    }

    public static void registerAdvice(Advice value) {
        advice = Objects.requireNonNull(value);
    }

    public static Provider provider() {
        return Objects.requireNonNull(provider, "站场采集模块未启动");
    }

    public static Advice advice() {
        return advice;
    }
}
