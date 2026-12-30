package cn.kycraft.kuayue.driving;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** Control handles and installed instrument items belong to the physical console. */
final class CabPersistence {
    static CompoundTag write(CabState state, HolderLookup.Provider registries) {
        var tag = write(state);
        state.devices.write(tag, registries);
        return tag;
    }

    static CompoundTag write(CabState state) {
        var tag = new CompoundTag();
        tag.putInt("Power", state.power);
        tag.putInt("Direction", state.direction);
        tag.putInt("BrakeI", state.brakeI);
        tag.putInt("BrakeD", state.brakeD);
        tag.putBoolean("Engaged", state.engaged);
        if (state.keyed()) tag.put("DriverKey", state.key.copy());
        return tag;
    }

    static CabState read(CompoundTag tag, HolderLookup.Provider registries) {
        var state = read(tag);
        state.devices.read(tag, registries);
        return state;
    }

    static CabState read(CompoundTag tag) {
        var state = new CabState();
        if (tag.contains("Direction")) state.control(1, tag.getInt("Direction"));
        state.control(0, tag.getInt("Power"));
        state.control(2, tag.getInt("BrakeI"));
        state.control(3, tag.getInt("BrakeD"));
        state.engaged = tag.getBoolean("Engaged");
        var key = tag.getCompound("DriverKey");
        if ("kuayue:driver_key".equals(key.getString("id"))) state.key = key.copy();
        return state;
    }
}
