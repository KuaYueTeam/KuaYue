package cn.kycraft.kuayue.driving;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** A physical instrument has a single, read-only audience. Menu observers keep independent cursors. */
final class CabScreenSync {
    static final double START_SQUARED = 8 * 8;
    private static final double STOP_SQUARED = 32 * 32;
    private Set<Integer> audience = Set.of();
    private CabPackets.Screen last;
    private long sent;
    private ServerLevel level;

    void clear() {
        // Removing a module can stop this stream before the next carrier tick.
        closeForDepartures(Set.of());
        last = null;
        level = null;
        audience = Set.of();
    }

    private void closeForDepartures(Set<Integer> remaining) {
        if (level == null || last == null) return;
        for (int viewer : audience) {
            if (!remaining.contains(viewer) && level.getEntity(viewer) instanceof ServerPlayer player)
                PacketDistributor.sendToPlayer(player, last.closed());
        }
    }

    void detach(InstrumentRuntime instrument) {
        if (audience.isEmpty()) return;
        clear();
        if (instrument instanceof LkjInstrument lkj) lkj.stopScreen();
    }

    void stationary(ServerLevel world, BlockPos pos, UUID id, InstrumentRuntime device) {
        if (!world.hasChunkAt(pos) || !(world.getBlockEntity(pos) instanceof CabBlockEntity cab)) return;
        for (var entry : cab.devices().entries()) {
            if (entry.id().equals(id)) {
                update(world, -1, pos, pos.getCenter(), id, entry.type().id(), entry.slot(), device);
                return;
            }
        }
    }

    // Retain each subscription independently. Hovering around 8 blocks cannot repeatedly
    // reset a curve or grant a new viewer access to an already subscribed instrument.
    boolean withinRange(int viewer, double squaredDistance) {
        return audience.contains(viewer) ? squaredDistance < STOP_SQUARED : squaredDistance <= START_SQUARED;
    }

    void update(ServerLevel world, int entity, BlockPos pos, Vec3 center,
            UUID device, ResourceLocation type, int slot, InstrumentRuntime instrument) {
        if (level != world || last != null && (last.entity() != entity || !last.position().equals(pos))) {
            detach(instrument);
            level = world;
        }
        // Entity identity changes on a reconnect, even when the account UUID is the same.
        var viewers = new ArrayList<ServerPlayer>();
        var next = new HashSet<Integer>();
        for (var player : world.players()) {
            if (player.isAlive() && withinRange(player.getId(), player.distanceToSqr(center))) {
                viewers.add(player);
                next.add(player.getId());
            }
        }
        var frame = frame(world.getGameTime(), next, entity, pos, device, type, slot, instrument);
        if (frame != null) for (ServerPlayer player : viewers) PacketDistributor.sendToPlayer(player, frame);
    }

    /** All viewers share one ordered stream. A new viewer needs a self-contained first frame. */
    CabPackets.Screen frame(long tick, Set<Integer> next, int entity, BlockPos pos,
            UUID device, ResourceLocation type, int slot, InstrumentRuntime instrument) {
        if (next.isEmpty()) {
            detach(instrument);
            return null;
        }
        closeForDepartures(next);
        boolean restart = !audience.containsAll(next) || last == null || last.entity() != entity
                || !last.position().equals(pos) || tick - sent >= 20;
        audience = Set.copyOf(next);
        CompoundTag data;
        if (instrument instanceof LkjInstrument lkj) data = lkj.screen(tick, restart);
        else if (instrument instanceof CirInstrument radio) data = radio.screen();
        else return null;
        var frame = new CabPackets.Screen(entity, pos,
                new CabPackets.Instrument(device, type, slot, instrument.epoch(), data, instrument.status()));
        if (!restart && frame.equals(last)) return null;
        last = frame;
        sent = tick;
        return frame;
    }
}
