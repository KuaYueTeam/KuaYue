package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Stable identity of one pantograph, used to correlate incremental sync messages and power grid
 * requests. A placed block is identified by block position and dimension; a contraption-mounted
 * pantograph by the contraption entity id plus its local position. Identities never contain
 * client-only types.
 */
public record PantographIdentity(Kind kind, ResourceLocation dimension, BlockPos pos, int contraptionEntityId) {
    public enum Kind {
        /** A pantograph block placed in the world. */
        STATIC_BLOCK,
        /** A pantograph actor inside a Create contraption. */
        TRAIN_PANTOGRAPH
    }

    public PantographIdentity {
        if (kind == null || dimension == null || pos == null) {
            throw new IllegalArgumentException("kind, dimension and pos are required");
        }
        if (kind == Kind.TRAIN_PANTOGRAPH && contraptionEntityId <= 0) {
            throw new IllegalArgumentException("train pantograph requires a positive contraption entity id");
        }
    }

    public static PantographIdentity staticBlock(ResourceKey<Level> dimension, BlockPos pos) {
        return new PantographIdentity(Kind.STATIC_BLOCK, dimension.location(), pos.immutable(), -1);
    }

    public static PantographIdentity train(ResourceKey<Level> dimension, BlockPos localPos, int entityId) {
        return new PantographIdentity(Kind.TRAIN_PANTOGRAPH, dimension.location(), localPos.immutable(), entityId);
    }

    public boolean isStaticBlock() {
        return kind == Kind.STATIC_BLOCK;
    }

    public boolean isTrain() {
        return kind == Kind.TRAIN_PANTOGRAPH;
    }

    /** Compact, stable string form that also survives being used as a map key in client caches. */
    public String stableId() {
        if (kind == Kind.STATIC_BLOCK) {
            return "block|" + dimension + "|" + pos.asLong();
        }
        return "train|" + dimension + "|" + contraptionEntityId + "|" + pos.asLong();
    }

    @Override
    public String toString() {
        return stableId();
    }
}
