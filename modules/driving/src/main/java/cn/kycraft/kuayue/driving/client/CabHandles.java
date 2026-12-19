package cn.kycraft.kuayue.driving.client;

import java.util.List;

/** NeoKuayue App.tsx geometry, normalized once from its 5000 × 750 controller canvas. */
public final class CabHandles {
    public static final float SCALE = 512f / 5000;
    public static final float BODY_TOP = 50 * SCALE, BODY_HEIGHT = 700 * SCALE;

    public record Box(float x, float y, float width, float height) {}

    public record Handle(
            float x,
            float top,
            float width,
            float height,
            float travel,
            int steps,
            boolean reversed) {
        public float y(int value) {
            return top + (reversed ? steps - value : value) * travel / steps;
        }

        public int value(float y) {
            int notch = Math.clamp(Math.round((y - top) / travel * steps), 0, steps);
            return reversed ? steps - notch : notch;
        }

        public boolean contains(float px, float py) {
            return px >= x && px < x + width && py >= top && py < top + travel + height;
        }
    }

    public static Box box(float x, float y, float w, float h) {
        return new Box(x * SCALE, (50 + y) * SCALE, w * SCALE, h * SCALE);
    }

    public static final Box BRAKES = box(1400, 80, 867, 603);
    public static final Box POWER = box(2300, 61, 450, 612);
    public static final Box DIRECTION = box(2775, 61, 450, 612);
    public static final List<Box> SLOTS = List.of(POWER, DIRECTION, BRAKES, BRAKES);

    private static Handle handle(
            Box slot, int x, int y, int w, int h, int travel, int steps, boolean reversed) {
        return new Handle(
                slot.x + x * SCALE,
                slot.y + y * SCALE,
                w * SCALE,
                h * SCALE,
                travel * SCALE,
                steps,
                reversed);
    }

    public static final List<Handle> HANDLES =
            List.of(
                    handle(POWER, 50, 90, 348, 161, 300, 8, true),
                    handle(DIRECTION, 120, 90, 204, 204, 280, 2, false),
                    handle(BRAKES, 50, 50, 204, 204, 280, 8, true),
                    handle(BRAKES, 610, 50, 204, 204, 280, 8, true));
}
