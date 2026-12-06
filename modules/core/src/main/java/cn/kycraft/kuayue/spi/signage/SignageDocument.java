package cn.kycraft.kuayue.spi.signage;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * Immutable value object carrying a signage type ID and a defensively copied NBT payload.
 */
public final class SignageDocument {

    private final ResourceLocation typeId;
    private final CompoundTag data;

    public SignageDocument(ResourceLocation typeId, CompoundTag data) {
        this.typeId = Objects.requireNonNull(typeId, "typeId");
        this.data = data == null ? new CompoundTag() : data.copy();
    }

    public ResourceLocation typeId() {
        return typeId;
    }

    public CompoundTag data() {
        return data.copy();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof SignageDocument other)) {
            return false;
        }
        return typeId.equals(other.typeId) && data.equals(other.data);
    }

    @Override
    public int hashCode() {
        return Objects.hash(typeId, data);
    }

    @Override
    public String toString() {
        return "SignageDocument[typeId=" + typeId + ", data=" + data + "]";
    }
}
