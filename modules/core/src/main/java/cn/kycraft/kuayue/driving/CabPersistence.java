package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;

/** NBT boundary shared by stationary blocks and train devices. */
final class CabPersistence {
    static CompoundTag write(CabState state) {
        var tag = new CompoundTag();
        if (state.displayHostId != null) tag.putUUID("DisplayHost", state.displayHostId);
        tag.putInt("Power", state.power);
        tag.putInt("Direction", state.direction);
        tag.putInt("BrakeI", state.brakeI);
        tag.putInt("BrakeD", state.brakeD);
        tag.putBoolean("Engaged", state.engaged);
        for (var f : LkjSettings.Field.values()) tag.putString(f.name(), state.settings.get(f));
        return tag;
    }

    static CabState read(CompoundTag tag) {
        var state = new CabState();
        if (tag.hasUUID("DisplayHost")) state.displayHostId = tag.getUUID("DisplayHost");
        if (tag.contains("Direction")) state.control(1, tag.getInt("Direction"));
        state.control(0, tag.getInt("Power"));
        state.control(2, tag.getInt("BrakeI"));
        state.control(3, tag.getInt("BrakeD"));
        state.engaged = tag.getBoolean("Engaged");
        for (var f : LkjSettings.Field.values()) state.settings.set(f, tag.getString(f.name()));
        return state;
    }
}
