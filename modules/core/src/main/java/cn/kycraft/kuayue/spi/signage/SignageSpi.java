package cn.kycraft.kuayue.spi.signage;

import net.minecraft.core.BlockPos;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central common-side registry for the Signage SPI in {@code :modules:core}.
 */
public final class SignageSpi {

    private static final List<SignageInteractionHandler> INTERACTION_HANDLERS = new CopyOnWriteArrayList<>();

    private SignageSpi() {
    }

    public static void registerInteractionHandler(SignageInteractionHandler handler) {
        Objects.requireNonNull(handler, "handler");
        if (!INTERACTION_HANDLERS.contains(handler)) {
            INTERACTION_HANDLERS.add(handler);
        }
    }

    public static void unregisterInteractionHandler(SignageInteractionHandler handler) {
        INTERACTION_HANDLERS.remove(handler);
    }

    public static Optional<SignageHost> resolveHost(Level level, BlockPos pos, BlockState state) {
        if (state != null && state.getBlock() instanceof SignageHostProvider provider) {
            return provider.resolve(level, pos, state);
        }
        return Optional.empty();
    }

    public static ItemInteractionResult handleUse(SignageUseContext context) {
        Objects.requireNonNull(context, "context");
        for (SignageInteractionHandler handler : INTERACTION_HANDLERS) {
            ItemInteractionResult result = handler.handleUse(context);
            if (result != ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
                return result;
            }
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }
}
