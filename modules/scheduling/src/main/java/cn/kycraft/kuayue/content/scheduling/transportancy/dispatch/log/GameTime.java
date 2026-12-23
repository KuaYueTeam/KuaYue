package cn.kycraft.kuayue.content.scheduling.transportancy.dispatch.log;

import cn.kycraft.kuayue.time.RailwayClock;

import java.time.*;

/** An absolute railway timestamp. A delayed departure may belong to a later calendar day. */
public record GameTime(long epochMillis) {
    public static GameTime now() {
        return new GameTime(RailwayClock.millis());
    }

    public static GameTime planned(LocalDate date, int elapsedSeconds) {
        return new GameTime(
                date.atStartOfDay(RailwayClock.ZONE)
                        .plusSeconds(elapsedSeconds)
                        .toInstant()
                        .toEpochMilli());
    }

    public LocalDateTime dateTime() {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), RailwayClock.ZONE);
    }
}
