package cn.kycraft.kuayue.interlocking.signal;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

import java.util.Objects;

/** Posted on the server when a placed signal changes its physical lamp configuration. */
public final class SignalConfigurationChangedEvent extends Event {
    public final ServerLevel level;
    public final ConfiguredSignal signal;
    public final SignalConfiguration previous;
    public final SignalConfiguration current;

    public SignalConfigurationChangedEvent(
            ServerLevel level,
            ConfiguredSignal signal,
            SignalConfiguration previous,
            SignalConfiguration current) {
        this.level = Objects.requireNonNull(level);
        this.signal = Objects.requireNonNull(signal);
        this.previous = Objects.requireNonNull(previous);
        this.current = Objects.requireNonNull(current);
    }
}
