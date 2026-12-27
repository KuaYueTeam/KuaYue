package cn.kycraft.kuayue.interlocking.dispatch;

import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import net.minecraft.server.level.ServerLevel;

import java.util.*;

/** Read-only dispatch SPI exposed by interlocking to scheduling without leaking design internals. */
public final class InterlockingDispatch {
    public record Station(
            UUID installation,
            UUID sheet,
            UUID stationId,
            String name,
            String drawing,
            List<Signal> signals) {
        public Station {
            signals = List.copyOf(signals);
        }
    }

    public enum Status {
        UNBOUND,
        MISSING,
        DISCONNECTED,
        FAULT,
        DARK,
        CLOSED,
        GUIDE,
        SHUNT,
        CONFLICT,
        PENDING,
        OPEN
    }

    public record Outlet(String id, String number, int whiteMask, String directionName) {
        public Outlet(String id, String number, int whiteMask) {
            this(id, number, whiteMask, "");
        }
    }

    /**
     * Bits are in RouteIndicator.lens order. An outlet with mask zero is a proved unlit direction.
     */
    public record Signal(
            String id,
            String number,
            SignalKind kind,
            Status status,
            List<String> main,
            List<Outlet> outlets,
            Optional<Outlet> selected,
            int mounted,
            int lit) {
        public Signal {
            main = List.copyOf(main);
            outlets = List.copyOf(outlets);
        }
    }

    @FunctionalInterface
    public interface Provider {
        List<Station> stations(ServerLevel level);
    }

    private static final ModuleService<Provider> provider =
            new ModuleService<>("联锁站场表示");

    private InterlockingDispatch() {}

    public static void registerProvider(Provider p) {
        provider.bind(p);
    }

    public static List<Station> stations(ServerLevel level) {
        return provider.require().stations(level);
    }
}
