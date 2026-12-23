package cn.kycraft.kuayue.interlocking.survey;

import java.util.Objects;
import java.util.UUID;

/** One line's physical mainline usage and local passage number, independently of physical section. */
public record RouteService(UUID line, Direction direction, int pass) {
    /** Fixed global mileage convention: increasing mileage = DOWN (+1), decreasing = UP (-1). */
    public enum Direction {
        DOWN("下行", "下行", "down", 1),
        UP("上行", "上行", "up", -1),
        BOTH("上下行", "单线(上下行)", "both", 1);

        public final String title;
        public final String label;
        public final String token;
        public final int sign;

        Direction(String title, String label, String token, int sign) {
            this.title = title;
            this.label = label;
            this.token = token;
            this.sign = sign;
        }

        public static Direction parse(String value) {
            for (var d : values())
                if (d.token.equalsIgnoreCase(value) || d.name().equalsIgnoreCase(value)) return d;
            throw new IllegalArgumentException("Unknown direction: " + value);
        }
    }

    public RouteService {
        Objects.requireNonNull(line);
        Objects.requireNonNull(direction);
    }
}
