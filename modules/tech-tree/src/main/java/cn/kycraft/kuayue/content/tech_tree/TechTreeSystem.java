package cn.kycraft.kuayue.content.tech_tree;

import cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.registration.Registry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tech tree system root.
 *
 * <p>Content is loaded from {@code data/<namespace>/tech_tree/*.json} (one file per group), the
 * player's unlock state lives in a per-player NBT attachment, and every client/server exchange goes
 * through {@link cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc} (KasugaLibNext RPC).</p>
 */
public final class TechTreeSystem {

    /** Share the mod registry so the same registration event is dispatched only once. */
    public static final Registry REGISTRY = KuaYue.REGISTRY;

    public static final Logger LOGGER = LoggerFactory.getLogger("KuaYue/TechTree");

    private TechTreeSystem() {
    }

    public static void logInfo(String message, Object... args) {
        LOGGER.info(message, args);
    }

    public static void logWarn(String message, Object... args) {
        LOGGER.warn(message, args);
    }

    public static void logError(String message, Throwable error) {
        LOGGER.error(message, error);
    }
}
