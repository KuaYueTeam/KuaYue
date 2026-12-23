package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Server-side incremental sync planner for one pantograph (a placed block entity or one
 * contraption actor). The pure {@link #plan} method decides which of the incremental messages are
 * due; the planner never sends a full config per tick and never sends anything while the state is
 * unchanged.
 *
 * <ul>
 *     <li>{@code FIRST_TRACKING}: once, full initial state;</li>
 *     <li>{@code RAISE_COMMAND}: only when the raise command changed;</li>
 *     <li>{@code CONTACT_STATE}: only when contact / energization / selected wire changed;</li>
 *     <li>{@code HEIGHT_CORRECTION}: only when the height drifted beyond
 *     {@link #HEIGHT_SYNC_THRESHOLD} or the mechanical phase changed;</li>
 *     <li>{@code PERIODIC_CORRECTION}: once every {@link #PERIODIC_INTERVAL_TICKS} ticks.</li>
 * </ul>
 */
public final class PantographSyncTracker {
    /** Height drift threshold in blocks before a height correction is sent. */
    public static final double HEIGHT_SYNC_THRESHOLD = 0.05;
    /** Fixed low-frequency correction interval in ticks. */
    public static final int PERIODIC_INTERVAL_TICKS = 100;

    public enum Message {
        FIRST_TRACKING,
        RAISE_COMMAND,
        CONTACT_STATE,
        HEIGHT_CORRECTION,
        PERIODIC_CORRECTION
    }

    private boolean synced;
    private boolean lastRaised;
    private boolean lastInContact;
    private boolean lastEnergized;
    @Nullable
    private String lastWireRef;
    private double lastSentHeight;
    private PantographControllerSnapshot lastSnapshot;
    private int ticksSincePeriodic;

    /** Clears the tracked state so the next update is a first-tracking full update again. */
    public void reset() {
        synced = false;
        lastSnapshot = null;
        ticksSincePeriodic = 0;
    }

    public boolean isSynced() {
        return synced;
    }

    /**
     * Mutates the tracker for one observed state and returns the messages that are due.
     */
    public List<Message> plan(PantographControllerSnapshot snapshot, @Nullable String wireRef) {
        Objects.requireNonNull(snapshot, "snapshot");
        List<Message> messages = new ArrayList<>(4);
        if (!synced) {
            synced = true;
            messages.add(Message.FIRST_TRACKING);
            ticksSincePeriodic = 0;
            remember(snapshot, wireRef);
            return messages;
        }
        if (snapshot.raisedCommand() != lastRaised) {
            messages.add(Message.RAISE_COMMAND);
            lastRaised = snapshot.raisedCommand();
        }
        if (snapshot.inContact() != lastInContact || snapshot.energized() != lastEnergized
                || !Objects.equals(wireRef, lastWireRef)) {
            messages.add(Message.CONTACT_STATE);
            lastInContact = snapshot.inContact();
            lastEnergized = snapshot.energized();
            lastWireRef = wireRef;
        }
        if (lastSnapshot == null || snapshot.raisedCommand() != lastSnapshot.raisedCommand()
                || snapshot.targetHeight() != lastSnapshot.targetHeight()
                || snapshot.mechanicalState() != lastSnapshot.mechanicalState()
                || Math.abs(snapshot.currentHeight() - lastSentHeight) > HEIGHT_SYNC_THRESHOLD) {
            messages.add(Message.HEIGHT_CORRECTION);
            lastSentHeight = snapshot.currentHeight();
        }
        ticksSincePeriodic++;
        if (ticksSincePeriodic >= PERIODIC_INTERVAL_TICKS) {
            messages.add(Message.PERIODIC_CORRECTION);
            ticksSincePeriodic = 0;
            lastSentHeight = snapshot.currentHeight();
        }
        lastSnapshot = snapshot;
        return messages;
    }

    /**
     * Plans and sends the due incremental messages to the players tracking this pantograph.
     *
     * @param contraption contraption entity for a train pantograph, {@code null} for a placed block
     */
    public void update(ServerLevel level, PantographIdentity identity,
                       PantographControllerSnapshot snapshot, @Nullable String wireRef,
                       @Nullable AbstractContraptionEntity contraption) {
        List<Message> messages = plan(snapshot, wireRef);
        for (Message message : messages) {
            switch (message) {
                case FIRST_TRACKING -> send(level, identity, contraption,
                        new PantographFirstTrackingPayload(identity, snapshot, wireRef));
                case RAISE_COMMAND -> send(level, identity, contraption,
                        new PantographRaiseCommandPayload(identity, snapshot.raisedCommand()));
                case CONTACT_STATE -> send(level, identity, contraption,
                        new PantographContactStatePayload(identity, snapshot.inContact(),
                                snapshot.energized(), wireRef));
                case HEIGHT_CORRECTION -> send(level, identity, contraption,
                        new PantographHeightPayload(identity, snapshot.previousHeight(),
                                snapshot.currentHeight(), snapshot.targetHeight(),
                                snapshot.verticalVelocity(), snapshot.mechanicalState(),
                                snapshot.tickCounter()));
                case PERIODIC_CORRECTION -> send(level, identity, contraption,
                        new PantographPeriodicCorrectionPayload(identity, snapshot));
            }
        }
    }

    private void remember(PantographControllerSnapshot snapshot, @Nullable String wireRef) {
        lastRaised = snapshot.raisedCommand();
        lastInContact = snapshot.inContact();
        lastEnergized = snapshot.energized();
        lastWireRef = wireRef;
        lastSentHeight = snapshot.currentHeight();
        lastSnapshot = snapshot;
    }

    static void send(ServerLevel level, PantographIdentity identity,
                     @Nullable AbstractContraptionEntity contraption,
                     net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        if (identity.isTrain()) {
            if (contraption != null) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntity(contraption, payload);
            }
            return;
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingChunk(level,
                new net.minecraft.world.level.ChunkPos(identity.pos()), payload);
    }
}
