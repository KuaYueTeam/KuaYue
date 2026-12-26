package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

/**
 * Per-tick contact wire input for {@link PantographController}.
 *
 * <ul>
 *   <li>{@code FOUND}: a contact wire was found at {@code targetHeight}
 *       (block-local absolute Y); {@code energized} tells whether it is live.</li>
 *   <li>{@code ABSENT}: no wire exists at the current position.</li>
 *   <li>{@code UNAVAILABLE}: the contact query could not be answered (for
 *       example the chunk is unloaded or the spatial index is unavailable).
 *       The controller holds the last height briefly before climbing freely.</li>
 * </ul>
 */
public record ContactInput(Kind kind, double targetHeight, boolean energized) {
    public enum Kind {
        FOUND,
        ABSENT,
        UNAVAILABLE
    }

    public ContactInput {
        if (kind == null) {
            throw new IllegalArgumentException("kind must not be null");
        }
        if (kind == Kind.FOUND && !Double.isFinite(targetHeight)) {
            throw new IllegalArgumentException("FOUND requires a finite targetHeight, got " + targetHeight);
        }
    }

    public static ContactInput found(double targetHeight, boolean energized) {
        return new ContactInput(Kind.FOUND, targetHeight, energized);
    }

    public static ContactInput absent() {
        return new ContactInput(Kind.ABSENT, Double.NaN, false);
    }

    public static ContactInput unavailable() {
        return new ContactInput(Kind.UNAVAILABLE, Double.NaN, false);
    }

    public boolean isFound() {
        return kind == Kind.FOUND;
    }
}
