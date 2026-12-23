package cn.kycraft.kuayue.driving;

import java.util.Optional;

/** The existing 800×600 display's common host-relative metre axis. */
public final class LkjPlotAxis {
    public static final int LEFT = 45, RIGHT = 746, HEAD = 184;
    private static final int AHEAD_PIXELS = 561;

    private LkjPlotAxis() {}

    public static int x(double meters) {
        return (int) Math.round(HEAD + meters / LkjConfig.previewDistanceMeters() * AHEAD_PIXELS);
    }

    public static double behindMeters() {
        return (HEAD - LEFT) * LkjConfig.previewDistanceMeters() / AHEAD_PIXELS;
    }

    /** Quantize absolute positions only here, so sub-pixel travel survives speed changes. */
    static int historyX(double distance, double start) {
        double scale = AHEAD_PIXELS / LkjConfig.previewDistanceMeters();
        double columns = Math.floor(distance * scale + 1e-9) - Math.floor(start * scale + 1e-9);
        return HEAD - Math.min(HEAD - LEFT, (int) columns);
    }

    public record TrainSpan(int head, int bodyStart, boolean tailVisible, double lengthMeters) {}

    /** Fixed initialized reference: backing up never swaps the head and tail. */
    public static Optional<TrainSpan> train(LkjRouteView route) {
        double length = route.trainLengthMeters();
        if (!route.bound() || !route.positioned() || !Double.isFinite(length) || length <= 0)
            return Optional.empty();
        double tail = HEAD - length / LkjConfig.previewDistanceMeters() * AHEAD_PIXELS;
        return Optional.of(
                new TrainSpan(HEAD, (int) Math.round(Math.max(LEFT, tail)), tail >= LEFT, length));
    }
}
