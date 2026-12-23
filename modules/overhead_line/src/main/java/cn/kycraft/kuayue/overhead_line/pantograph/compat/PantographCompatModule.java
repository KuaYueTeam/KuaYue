package cn.kycraft.kuayue.overhead_line.pantograph.compat;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographBlockEntities;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;

/**
 * Common-side bootstrap of the server pantograph, executed while Lattice's registry dispatch is
 * still open:
 *
 * <ol>
 *     <li>registers the {@code kuayue:pantograph} block entity type under the overhead-line
 *     registry group (the renderer is registered by the client package);</li>
 *     <li>registers the {@code overhead_pantograph} block factory so the already-declared
 *     {@code kuayue:hxd3d_pantograph} block is an entity-backed {@code PantographBlock}.</li>
 * </ol>
 */
@Context
public final class PantographCompatModule {
    @PostConstruct
    public void init() {
        PantographBlockEntities.touch();
        PantographFactory.install();
    }
}
