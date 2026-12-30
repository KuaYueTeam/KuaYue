package cn.kycraft.kuayue.content.booking;

import java.util.Arrays;
import java.util.UUID;

/** Volatile, fixed-size RGB565 image for one opening of a workstation application. */
public final class ComputerPreview {
    public static final int WIDTH = 128, HEIGHT = 96, BYTES = WIDTH * HEIGHT * 2;
    final UUID id = UUID.randomUUID();
    private UUID writer;
    private long last;
    private byte[] pixels;

    ComputerPreview() {}

    boolean publish(UUID player, long tick, byte[] frame) {
        if (frame.length != BYTES || pixels != null && tick - last < 4) return false;
        // Keep one view stable if operators have different aspect ratios. A stalled writer
        // yields after three seconds. A normal detach releases it immediately.
        if (writer != null && !writer.equals(player) && tick - last < 60) return false;
        writer = player;
        last = tick;
        if (Arrays.equals(frame, pixels)) return false;
        pixels = frame;
        return true;
    }

    byte[] pixels() { return pixels; }

    void leave(UUID player) {
        if (player.equals(writer)) writer = null;
    }
}
