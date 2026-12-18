package cn.kycraft.kuayue.content.tech_tree;

import lib.kasuga.registration.Registry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tech tree system root.
 *
 * <p>Content is loaded from {@code data/<namespace>/tech_tree/*.json} (one file per group), the
 * player's unlock state lives in a per-player NBT attachment, and every client/server exchange goes
 * through {@link cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc} (KasugaLibNext RPC).
 */
public final class TechTreeSystem {

    /**
     * Shared mod registry, dispatched once by the distribution after application initialization.
     */
    public static final Registry REGISTRY = cn.kycraft.kuayue.KuaYue.REGISTRY;

    public static final Logger LOGGER = LoggerFactory.getLogger("KuaYue/TechTree");

    private TechTreeSystem() {}

    static void logInfo(String message, Object... args) {
        LOGGER.info(message, args);
    }

    static void logWarn(String message, Object... args) {
        LOGGER.warn(message, args);
    }

    static void logError(String message, Throwable error) {
        LOGGER.error(message, error);
    }
}
