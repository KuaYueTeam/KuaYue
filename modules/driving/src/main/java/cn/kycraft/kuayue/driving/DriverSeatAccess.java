package cn.kycraft.kuayue.driving;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.Objects;
import java.util.stream.StreamSupport;

/** Server-side binding of one passenger seat to a nearby console on the same vehicle. */
public final class DriverSeatAccess {
    public record Seat(int vehicle, BlockPos position, int index) {}

    public static Seat current(Player player) {
        if (player.getVehicle() instanceof DriverSeatEntity seat
                && seat.level().getBlockState(seat.blockPosition()).getBlock()
                        instanceof DriverSeatBlock)
            return new Seat(seat.getId(), seat.blockPosition(), seat.index());
        if (!(player.getVehicle() instanceof CarriageContraptionEntity carriage)
                || carriage.getContraption() == null) return null;
        var c = carriage.getContraption();
        Integer index = c.getSeatMapping().get(player.getUUID());
        if (index == null || index < 0 || index >= c.getSeats().size()) return null;
        var pos = c.getSeats().get(index);
        var block = c.getBlocks().get(pos);
        if (block == null || !(block.state().getBlock() instanceof DriverSeatBlock)) return null;
        return new Seat(carriage.getId(), pos, index - c.getSeats().indexOf(pos));
    }

    public static BlockPos console(Player player, Seat seat) {
        if (player.getVehicle() instanceof CarriageContraptionEntity c) {
            return c.getContraption().getBlocks().values().stream()
                    .filter(
                            b ->
                                    b.state().is(CabModule.CAB.get())
                                            && b.pos().distSqr(seat.position) <= 16)
                    .map(b -> b.pos())
                    .min(
                            Comparator.<BlockPos>comparingDouble(p -> p.distSqr(seat.position))
                                    .thenComparing(BlockPos::compareTo))
                    .orElse(null);
        }
        return StreamSupport.stream(
                        BlockPos.betweenClosed(
                                        seat.position.offset(-4, -1, -4),
                                        seat.position.offset(4, 1, 4))
                                .spliterator(),
                        false)
                .filter(
                        p ->
                                p.distSqr(seat.position) <= 16
                                        && player.level().hasChunkAt(p)
                                        && player.level().getBlockState(p).is(CabModule.CAB.get()))
                .map(BlockPos::immutable)
                .min(
                        Comparator.<BlockPos>comparingDouble(p -> p.distSqr(seat.position))
                                .thenComparing(BlockPos::compareTo))
                .orElse(null);
    }

    public static boolean interact(
            Player player, InteractionHand hand, BlockPos pos, AbstractContraptionEntity entity) {
        if (player.isShiftKeyDown()
                || AllItems.WRENCH.isIn(player.getItemInHand(hand))
                || player.isPassenger()) return false;
        if (entity.level().isClientSide) return true;
        if (!entity.canInteractWithBlock(player, pos, 1)) return false;
        var c = entity.getContraption();
        var state = c.getBlocks().get(pos).state();
        int first = c.getSeats().indexOf(pos);
        if (first < 0
                || first + 1 >= c.getSeats().size()
                || !Objects.equals(c.getSeats().get(first + 1), pos)) return false;
        var a =
                entity.toGlobalVector(
                        Vec3.atCenterOf(pos).add(DriverSeatBlock.offset(state, 0)), 1);
        var b =
                entity.toGlobalVector(
                        Vec3.atCenterOf(pos).add(DriverSeatBlock.offset(state, 1)), 1);
        int preferred = player.distanceToSqr(a) <= player.distanceToSqr(b) ? 0 : 1;
        for (int slot : new int[] {preferred, 1 - preferred}) {
            int index = first + slot;
            if (c.getSeatMapping().containsValue(index)) continue;
            entity.addSittingPassenger(player, index);
            return player.getVehicle() == entity;
        }
        return false;
    }
}
