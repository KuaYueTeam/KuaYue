package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMechanicalState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** Shared wire format helpers for the incremental pantograph sync payloads. */
final class PantographNetCodecs {
    private PantographNetCodecs() {
    }

    static void writeIdentity(RegistryFriendlyByteBuf buf, PantographIdentity identity) {
        buf.writeVarInt(identity.kind().ordinal());
        buf.writeUtf(identity.dimension().toString());
        buf.writeBlockPos(identity.pos());
        buf.writeVarInt(Math.max(identity.contraptionEntityId(), -1));
    }

    static PantographIdentity readIdentity(RegistryFriendlyByteBuf buf) {
        int ordinal = buf.readVarInt();
        PantographIdentity.Kind[] kinds = PantographIdentity.Kind.values();
        if (ordinal < 0 || ordinal >= kinds.length) {
            throw new IllegalArgumentException("invalid pantograph identity kind " + ordinal);
        }
        ResourceLocation dimension = ResourceLocation.parse(buf.readUtf());
        BlockPos pos = buf.readBlockPos();
        int entityId = buf.readVarInt();
        return new PantographIdentity(kinds[ordinal], dimension, pos, entityId);
    }

    static void writeSnapshot(RegistryFriendlyByteBuf buf, PantographControllerSnapshot snapshot) {
        buf.writeDouble(snapshot.previousHeight());
        buf.writeDouble(snapshot.currentHeight());
        buf.writeDouble(snapshot.targetHeight());
        buf.writeDouble(snapshot.verticalVelocity());
        buf.writeDouble(snapshot.contactHeight());
        buf.writeBoolean(snapshot.raisedCommand());
        buf.writeVarInt(snapshot.mechanicalState() == null ? -1 : snapshot.mechanicalState().ordinal());
        buf.writeBoolean(snapshot.inContact());
        buf.writeBoolean(snapshot.energized());
        buf.writeVarInt(snapshot.unavailableTicks());
        buf.writeBoolean(snapshot.offlineChasing());
        buf.writeVarLong(snapshot.tickCounter());
    }

    static PantographControllerSnapshot readSnapshot(RegistryFriendlyByteBuf buf) {
        double previousHeight = buf.readDouble();
        double currentHeight = buf.readDouble();
        double targetHeight = buf.readDouble();
        double verticalVelocity = buf.readDouble();
        double contactHeight = buf.readDouble();
        boolean raisedCommand = buf.readBoolean();
        int stateOrdinal = buf.readVarInt();
        PantographMechanicalState mechanicalState = null;
        if (stateOrdinal >= 0 && stateOrdinal < PantographMechanicalState.values().length) {
            mechanicalState = PantographMechanicalState.values()[stateOrdinal];
        }
        boolean inContact = buf.readBoolean();
        boolean energized = buf.readBoolean();
        int unavailableTicks = buf.readVarInt();
        boolean offlineChasing = buf.readBoolean();
        long tickCounter = buf.readVarLong();
        return new PantographControllerSnapshot(previousHeight, currentHeight, targetHeight, verticalVelocity,
                contactHeight, raisedCommand, mechanicalState, inContact, energized, unavailableTicks,
                offlineChasing, tickCounter);
    }

    static void writeNullableString(RegistryFriendlyByteBuf buf, @Nullable String value) {
        if (value == null) {
            buf.writeBoolean(false);
        } else {
            buf.writeBoolean(true);
            buf.writeUtf(value);
        }
    }

    @Nullable
    static String readNullableString(RegistryFriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readUtf() : null;
    }
}
