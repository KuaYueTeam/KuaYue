package cn.kycraft.kuayue.overhead_line.pantograph.config;

/**
 * Thrown when a pantograph configuration is malformed or violates the
 * {@code schemaVersion = 1} contract. The message always identifies the
 * offending field path.
 */
public class PantographConfigException extends RuntimeException {
    public PantographConfigException(String message) {
        super(message);
    }

    public PantographConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
