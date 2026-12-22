package cn.kycraft.kuayue.interlocking.signal.line;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

import java.util.Objects;

/** Posted on the server when a physical terminal box row is installed or removed. */
public final class TerminalLinesChangedEvent extends Event {
    public final ServerLevel level;

    public TerminalLinesChangedEvent(ServerLevel level) {
        this.level = Objects.requireNonNull(level);
    }
}
