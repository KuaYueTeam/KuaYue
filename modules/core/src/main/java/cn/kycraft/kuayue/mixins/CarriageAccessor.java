package cn.kycraft.kuayue.mixins;

import com.simibubi.create.content.trains.entity.Carriage;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = Carriage.class, remap = false)
public interface CarriageAccessor {

    @Accessor("serialisedEntity")
    CompoundTag kuayue$getSerialisedEntity();

    @Accessor("serialisedEntity")
    void kuayue$setSerialisedEntity(CompoundTag serialisedEntity);
}
