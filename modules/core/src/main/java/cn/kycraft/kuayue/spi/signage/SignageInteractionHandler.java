package cn.kycraft.kuayue.spi.signage;

import net.minecraft.world.ItemInteractionResult;

/**
 * Signage modules register this in {@code core} to handle tools and open editors
 * for any {@link SignageHost}.
 */
public interface SignageInteractionHandler {

    ItemInteractionResult handleUse(SignageUseContext context);
}
