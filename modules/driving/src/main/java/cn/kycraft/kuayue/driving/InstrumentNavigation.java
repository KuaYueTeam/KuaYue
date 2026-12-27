package cn.kycraft.kuayue.driving;

import java.util.LinkedHashSet;

/** Versions traversed exclusively by relative moves on the same menu. */
final class InstrumentNavigation {
    private final LinkedHashSet<Long> previous = new LinkedHashSet<>();
    private long current = Long.MIN_VALUE;

    static boolean relative(String key) {
        return switch (key) {
            case "up", "down", "left", "right" -> true;
            default -> false;
        };
    }

    void advance(String key, long before, long after, boolean sameMenu) {
        if (!sameMenu || !relative(key) || before != current) previous.clear();
        if (sameMenu && relative(key) && before != after) {
            previous.add(before);
            if (previous.size() > 32) previous.removeFirst();
        }
        current = after;
    }

    boolean permits(String key, long input, long epoch) {
        return input == epoch || current == epoch && relative(key) && previous.contains(input);
    }
}
