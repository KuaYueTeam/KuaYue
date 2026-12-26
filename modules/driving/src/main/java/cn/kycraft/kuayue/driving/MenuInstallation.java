package cn.kycraft.kuayue.driving;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.UUID;

/** A menu belongs to this loaded installation. Slot state and local coordinates can be reused. */
record MenuInstallation(Level level, Object host, Object assembly, UUID id) {
    static MenuInstallation capture(Player player, BlockPos pos, int entity) {
        var level = player.level();
        if (entity < 0) {
            if (!level.hasChunkAt(pos)) return null;
            var be = level.getBlockEntity(pos);
            if (be == null || be.isRemoved()) return null;
            return new MenuInstallation(level, be, null, be instanceof CabBlockEntity cab ? cab.deviceId : null);
        }
        if (!(level.getEntity(entity) instanceof CarriageContraptionEntity carrier)
                || carrier.isRemoved() || carrier.getContraption() == null) return null;
        var block = carrier.getContraption().getBlocks().get(pos);
        if (block == null || !(block.state().getBlock() instanceof DeviceContainer)) return null;
        return new MenuInstallation(level, carrier, carrier.getContraption(), MountedCabDevices.identity(carrier, pos));
    }

    boolean current(Player player, BlockPos pos, int entity) {
        if (level != player.level()) return false;
        if (entity < 0)
            return level.hasChunkAt(pos) && level.getBlockEntity(pos) == host
                    && !((net.minecraft.world.level.block.entity.BlockEntity) host).isRemoved()
                    && (!(host instanceof CabBlockEntity cab) || cab.deviceId.equals(id));
        if (level.getEntity(entity) != host) return false;
        var carrier = (CarriageContraptionEntity) host;
        if (carrier.isRemoved() || carrier.getContraption() != assembly) return false;
        var block = carrier.getContraption().getBlocks().get(pos);
        return block != null && block.nbt() != null && block.nbt().hasUUID("DeviceId")
                && block.nbt().getUUID("DeviceId").equals(id);
    }
}
