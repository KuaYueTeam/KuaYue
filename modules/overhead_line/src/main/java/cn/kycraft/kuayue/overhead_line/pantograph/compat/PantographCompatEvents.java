package cn.kycraft.kuayue.overhead_line.pantograph.compat;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Verifies, once the registries are frozen, that
 * the canonical HXD3D pantograph block really is the entity-backed block and not the static
 * fallback.
 */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class PantographCompatEvents {
    private static final Logger LOGGER = LoggerFactory.getLogger("kuayue/pantograph");
    private static final ResourceLocation EXPECTED_ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "hxd3d_pantograph");

    private PantographCompatEvents() {
    }

    @SubscribeEvent
    public static void verifyRegistration(ServerStartedEvent event) {
        Block block = BuiltInRegistries.BLOCK.get(EXPECTED_ID);
        if (!(block instanceof PantographBlock)) {
            LOGGER.error("HXD3D pantograph block {} is not a PantographBlock (got {}). The factory override "
                    + "'{}' did not take effect; the pantograph will run with legacy static block behaviour only.",
                    EXPECTED_ID, block, PantographFactory.FACTORY_TYPE);
        } else if (!PantographFactory.isCanonicalBlock(block, EXPECTED_ID)) {
            LOGGER.error("HXD3D pantograph block {} has an unexpected identity {}", EXPECTED_ID, block);
        } else {
            LOGGER.info("HXD3D pantograph block {} is entity-backed (PantographBlock, block entity {}).",
                    EXPECTED_ID, BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(
                            cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographBlockEntities.PANTOGRAPH_ENTITY.getEntry()));
        }
    }
}
