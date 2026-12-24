package cn.kycraft.kuayue.interlocking.design;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** One physical device, including the two opposite corners of an assembled panel. */
record WirePoint(UUID id, BlockPos pos, BlockPos end, String name, boolean loaded, boolean manual) {
    Vec3 center() {
        return pos.getCenter().lerp(end.getCenter(), .5);
    }

    // Use the base of a tall cabinet, not its middle, when deciding which floor to show.
    Vec3 destination() {
        var middle = center();
        return new Vec3(middle.x, Math.min(pos.getY(), end.getY()), middle.z);
    }

    boolean contains(BlockPos hit) {
        return hit != null
                && hit.getX() >= Math.min(pos.getX(), end.getX())
                && hit.getX() <= Math.max(pos.getX(), end.getX())
                && hit.getY() >= Math.min(pos.getY(), end.getY())
                && hit.getY() <= Math.max(pos.getY(), end.getY())
                && hit.getZ() >= Math.min(pos.getZ(), end.getZ())
                && hit.getZ() <= Math.max(pos.getZ(), end.getZ());
    }

    void write(FriendlyByteBuf buf) {
        buf.writeUUID(id);
        buf.writeBlockPos(pos);
        buf.writeBlockPos(end);
        buf.writeUtf(name, 128);
        buf.writeBoolean(loaded);
        buf.writeBoolean(manual);
    }

    static WirePoint read(FriendlyByteBuf buf) {
        return new WirePoint(
                buf.readUUID(),
                buf.readBlockPos(),
                buf.readBlockPos(),
                buf.readUtf(128),
                buf.readBoolean(),
                buf.readBoolean());
    }
}
