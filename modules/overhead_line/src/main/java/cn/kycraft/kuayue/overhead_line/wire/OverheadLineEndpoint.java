package cn.kycraft.kuayue.overhead_line.wire;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public record OverheadLineEndpoint(ResourceKey<Level> dimension, BlockPos blockPos, int pointIndex,
                                   @Nullable String bone, @Nullable String contactBone) {
    public static final int MAX_BONE_NAME = 64;

    public OverheadLineEndpoint {
        blockPos = blockPos.immutable();
        if (bone == null) {
            if (pointIndex < 0 || contactBone != null) throw new IllegalArgumentException("Invalid legacy anchor");
        } else {
            if (pointIndex != -1) throw new IllegalArgumentException("A bone anchor cannot have a legacy index");
            validateBone(bone);
            if (contactBone != null) {
                validateBone(contactBone);
                if (contactBone.equals(bone)) throw new IllegalArgumentException("Railway anchors must be independent");
            }
        }
    }

    public OverheadLineEndpoint(ResourceKey<Level> dimension, BlockPos blockPos, int pointIndex) {
        this(dimension, blockPos, pointIndex, null, null);
    }

    public OverheadLineEndpoint(ResourceKey<Level> dimension, BlockPos blockPos,
                                String bone, @Nullable String contactBone) {
        this(dimension, blockPos, -1, bone, contactBone);
    }

    public boolean named() {
        return bone != null;
    }

    public OverheadLineEndpoint inDimension(ResourceKey<Level> dimension) {
        return new OverheadLineEndpoint(dimension, blockPos, pointIndex, bone, contactBone);
    }

    private static void validateBone(String name) {
        if (name.isBlank() || name.length() > MAX_BONE_NAME) {
            throw new IllegalArgumentException("Invalid overhead line bone name: " + name);
        }
    }
}
