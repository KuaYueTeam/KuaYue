package cn.kycraft.kuayue.overhead_line.wire;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.jetbrains.annotations.Nullable;

/** Wire diameter in blocks; each rendered cube uses the diameter as its side length. */
public final class WireDiameter {
    public static final double DEFAULT = 0.01;
    private static final double MIN = 0.0001;
    private static final double MAX = 1.0;

    private WireDiameter() {}

    public static double fromParams(@Nullable JsonObject params) {
        if (params == null) return DEFAULT;
        var value = params.get("wire_dia");
        if (value == null) return DEFAULT;
        if (!(value instanceof JsonPrimitive size) || !size.isNumber()) {
            throw new IllegalArgumentException("wire_dia must be a number");
        }
        return requireValid(size.getAsDouble());
    }

    public static double requireValid(double wireDia) {
        if (!(wireDia >= MIN && wireDia <= MAX)) {
            throw new IllegalArgumentException("wire_dia must be between " + MIN + " and " + MAX + " blocks");
        }
        return wireDia;
    }
}
