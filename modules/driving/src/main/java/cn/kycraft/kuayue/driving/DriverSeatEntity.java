package cn.kycraft.kuayue.driving;

import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;

/** Invisible stationary carrier; both indices share the block anchor so Create can capture them. */
public final class DriverSeatEntity extends SeatEntity {
    private static final EntityDataAccessor<Integer> INDEX =
            SynchedEntityData.defineId(DriverSeatEntity.class, EntityDataSerializers.INT);

    public DriverSeatEntity(EntityType<?> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    public int index() {
        return entityData.get(INDEX);
    }

    public void setIndex(int index) {
        entityData.set(INDEX, Math.clamp(index, 0, 1));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(INDEX, 0);
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction move) {
        var state = level().getBlockState(blockPosition());
        if (!(state.getBlock() instanceof DriverSeatBlock)) return;
        var offset = DriverSeatBlock.offset(state, index());
        super.positionRider(
                passenger, (e, x, y, z) -> move.accept(e, x + offset.x, y, z + offset.z));
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide
                && !(level().getBlockState(blockPosition()).getBlock() instanceof DriverSeatBlock))
            discard();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("DriverSeatIndex", index());
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setIndex(tag.getInt("DriverSeatIndex"));
    }
}
