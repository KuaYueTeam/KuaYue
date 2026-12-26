package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import cn.kycraft.kuayue.overhead_line.pantograph.block.RedstoneEdgeDetector;
import cn.kycraft.kuayue.overhead_line.pantograph.config.PantographConfig;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.PantographLocalFrame;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographEvent;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMechanicalState;
import cn.kycraft.kuayue.overhead_line.pantograph.network.PantographSyncTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Block entity of a placed HXD3D pantograph. It owns the server runtime (one mechanical tick and
 * one contact query per server tick), persists the mechanical
 * state, and keeps a display snapshot on the client for rendering.
 */
public class PantographBlockEntity extends BlockEntity {
    private static final double EPSILON = 1.0e-9;

    /** Persisted raise command; kept equal to the block state {@code OPEN} property. */
    private boolean raiseCommand;
    /** Last persisted / displayed mechanical snapshot (full 12 components). */
    private PantographControllerSnapshot displaySnapshot;
    @Nullable
    private String wireRef;
    /** Server-only runtime; rebuilt from the persisted snapshot after load/re-tracking. */
    @Nullable
    private transient PantographServerState runtime;
    private transient boolean hasPersistedState;
    private transient boolean redstoneInitialized;
    private transient boolean syncingOpenState;
    private final transient RedstoneEdgeDetector redstoneDetector = new RedstoneEdgeDetector();
    private final transient PantographSyncTracker syncTracker = new PantographSyncTracker();

    public PantographBlockEntity(BlockPos pos, BlockState state) {
        super(PantographBlockEntities.PANTOGRAPH_ENTITY.getEntry(), pos, state);
        this.raiseCommand = state.hasProperty(PantographBlock.OPEN) && state.getValue(PantographBlock.OPEN);
        this.displaySnapshot = loweredSnapshot(0.0);
    }

    // ------------------------------------------------------------------ server lifecycle

    /** Advances the mechanical controller once; called by the block ticker on the server. */
    public void serverTick() {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!redstoneInitialized) {
            redstoneDetector.setPowered(serverLevel.hasNeighborSignal(worldPosition));
            redstoneInitialized = true;
        }
        ensureRuntimeServer();
        if (runtime == null) {
            // Legacy fallback: follow the block state OPEN toggle, no mechanical motion.
            if (getBlockState().hasProperty(PantographBlock.OPEN)) {
                raiseCommand = getBlockState().getValue(PantographBlock.OPEN);
            }
            return;
        }
        runtime.setRaised(raiseCommand);
        PantographLocalFrame frame = PantographFrames.forPlacedBlock(getBlockState(), worldPosition);
        List<PantographEvent> events = runtime.tick(serverLevel, frame);
        PantographControllerSnapshot before = displaySnapshot;
        displaySnapshot = runtime.snapshot();
        wireRef = runtime.wireRef();
        synchronizeOpenState(serverLevel);
        boolean moved = Math.abs(before.currentHeight() - displaySnapshot.currentHeight()) > EPSILON
                && runtime.mechanicalState() != PantographMechanicalState.LOWERED;
        if (!events.isEmpty() || moved) {
            setChanged();
        }
        syncTracker.update(serverLevel, runtime.identity(), displaySnapshot, wireRef, null);
    }

    private void ensureRuntimeServer() {
        if (level == null || level.isClientSide || runtime != null) {
            return;
        }
        PantographControllerSnapshot restored = hasPersistedState ? displaySnapshot : null;
        PantographIdentity identity = PantographIdentity.staticBlock(level.dimension(), worldPosition);
        runtime = new PantographServerState(PantographConfig.HXD3D, identity, level.dimension(), restored);
        runtime.setRaised(raiseCommand);
        PantographControllerSnapshot snapshot = runtime.snapshot();
        displaySnapshot = withRaised(snapshot, raiseCommand);
        syncTracker.reset();
    }

    /** Whether the full mechanical runtime is active (config usable). */
    public boolean isMechanicallyActive() {
        ensureRuntimeServer();
        return runtime != null;
    }

    /** Toggles the raise command through the controller (mechanical mode). */
    public void toggleRaise() {
        setRaised(!raiseCommand);
    }

    /**
     * Sets the raise command and keeps the {@code OPEN} block state in sync. Works both with an
     * active runtime and in the degraded legacy mode.
     */
    public void setRaised(boolean raised) {
        if (level != null && level.isClientSide) {
            return;
        }
        ensureRuntimeServer();
        raiseCommand = raised;
        if (runtime != null) {
            runtime.setRaised(raised);
            displaySnapshot = runtime.snapshot();
        } else {
            displaySnapshot = withRaised(displaySnapshot, raised);
        }
        if (level instanceof ServerLevel serverLevel) {
            synchronizeOpenState(serverLevel);
        }
        setChanged();
    }

    /** Rising-edge redstone handling: one toggle per low-to-high transition. */
    public void onNeighborChanged(boolean powered) {
        if (!redstoneInitialized) {
            redstoneDetector.setPowered(powered);
            redstoneInitialized = true;
            return;
        }
        if (!redstoneDetector.observe(powered)) {
            return;
        }
        if (isMechanicallyActive()) {
            toggleRaise();
        } else if (level != null && !level.isClientSide
                && getBlockState().hasProperty(PantographBlock.OPEN)) {
            // Legacy fallback: toggle OPEN exactly like the original block's interaction did.
            BlockState next = getBlockState().cycle(PantographBlock.OPEN);
            level.setBlock(worldPosition, next, Block.UPDATE_ALL);
            raiseCommand = next.getValue(PantographBlock.OPEN);
            displaySnapshot = withRaised(displaySnapshot, raiseCommand);
            setChanged();
        }
    }

    private void synchronizeOpenState(ServerLevel serverLevel) {
        if (syncingOpenState) {
            return;
        }
        BlockState state = getBlockState();
        if (!state.hasProperty(PantographBlock.OPEN) || state.getValue(PantographBlock.OPEN) == raiseCommand) {
            return;
        }
        syncingOpenState = true;
        try {
            serverLevel.setBlock(worldPosition, state.setValue(PantographBlock.OPEN, raiseCommand), Block.UPDATE_ALL);
        } finally {
            syncingOpenState = false;
        }
    }

    @Override
    public void onChunkUnloaded() {
        clearTransientRuntime();
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        clearTransientRuntime();
        super.setRemoved();
    }

    /**
     * Drops server transient state on chunk unload/removal so contact and available power are
     * never reused stale: the next load rebuilds the runtime from the persisted mechanical
     * snapshot and re-queries the contact wires and supply.
     */
    private void clearTransientRuntime() {
        runtime = null;
        redstoneInitialized = false;
        wireRef = null;
        syncTracker.reset();
    }

    // ------------------------------------------------------------------ persistence

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (level != null && !level.isClientSide) {
            ensureRuntimeServer();
        }
        tag.putBoolean(PantographStateNbt.RAISE_COMMAND, raiseCommand);
        PantographStateNbt.writeTo(tag, displaySnapshot);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        raiseCommand = tag.contains(PantographStateNbt.RAISE_COMMAND, CompoundTag.TAG_BYTE)
                ? tag.getBoolean(PantographStateNbt.RAISE_COMMAND)
                : getBlockState().hasProperty(PantographBlock.OPEN) && getBlockState().getValue(PantographBlock.OPEN);
        PantographControllerSnapshot restored = PantographStateNbt.readFrom(tag);
        hasPersistedState = restored != null;
        if (restored != null) {
            displaySnapshot = restored;
            raiseCommand = restored.raisedCommand();
        } else {
            displaySnapshot = withRaised(displaySnapshot, raiseCommand);
        }
        runtime = null;
        redstoneInitialized = false;
        wireRef = null;
        syncTracker.reset();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        // Initial full update: mechanical state (not per tick).
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // ------------------------------------------------------------------ client-side application

    /** Applied by the client handler of the raise-command incremental message. */
    public void applyClientRaiseCommand(boolean raised) {
        this.raiseCommand = raised;
        this.displaySnapshot = withRaised(displaySnapshot, raised);
    }

    /** Applied by the client handler of the contact-state incremental message. */
    public void applyClientContactState(boolean inContact, boolean energized, @Nullable String wireRef) {
        this.wireRef = wireRef;
        this.displaySnapshot = withContact(displaySnapshot, inContact, energized);
    }

    /** Applied by the client handler of the height-correction incremental message. */
    public void applyClientHeightState(double previousHeight, double currentHeight, double targetHeight,
                                       double verticalVelocity, @Nullable PantographMechanicalState mechanicalState,
                                       long tickCounter) {
        this.displaySnapshot = withHeights(displaySnapshot, previousHeight, currentHeight,
                targetHeight, verticalVelocity, mechanicalState, tickCounter);
    }

    /** Applied by the client handler of first tracking or periodic correction. */
    public void applyClientFullState(PantographControllerSnapshot snapshot, @Nullable String wireRef) {
        this.displaySnapshot = snapshot == null ? this.displaySnapshot : snapshot;
        this.raiseCommand = this.displaySnapshot.raisedCommand();
        this.wireRef = wireRef;

    }

    // ------------------------------------------------------------------ state views

    public PantographControllerSnapshot getDisplaySnapshot() {
        return displaySnapshot;
    }

    public double getPreviousHeight() {
        return displaySnapshot.previousHeight();
    }

    public double getCurrentHeight() {
        return displaySnapshot.currentHeight();
    }

    public double getTargetHeight() {
        return displaySnapshot.targetHeight();
    }

    public double getVerticalVelocity() {
        return displaySnapshot.verticalVelocity();
    }

    public double getContactHeight() {
        return displaySnapshot.contactHeight();
    }

    public PantographMechanicalState getMechanicalState() {
        return displaySnapshot.mechanicalState() == null
                ? PantographMechanicalState.LOWERED : displaySnapshot.mechanicalState();
    }

    public boolean isRaiseCommand() {
        return raiseCommand;
    }

    public boolean isRaisedCommand() {
        return raiseCommand;
    }

    public boolean isInContact() {
        return displaySnapshot.inContact();
    }

    public boolean isEnergized() {
        return displaySnapshot.energized();
    }

    public long getTickCounter() {
        return displaySnapshot.tickCounter();
    }

    @Nullable
    public String getWireRef() {
        return wireRef;
    }

    public PantographConfig getConfig() {
        return PantographConfig.HXD3D;
    }

    // ------------------------------------------------------------------ snapshot helpers

    private static PantographControllerSnapshot loweredSnapshot(double minHeight) {
        return new PantographControllerSnapshot(minHeight, minHeight, minHeight, 0.0, Double.NaN,
                false, PantographMechanicalState.LOWERED, false, false, 0, false, 0L);
    }

    private static PantographControllerSnapshot withRaised(PantographControllerSnapshot s, boolean raised) {
        return new PantographControllerSnapshot(s.previousHeight(), s.currentHeight(), s.targetHeight(),
                s.verticalVelocity(), s.contactHeight(), raised, s.mechanicalState(), s.inContact(),
                s.energized(), s.unavailableTicks(), s.offlineChasing(), s.tickCounter());
    }

    private static PantographControllerSnapshot withContact(PantographControllerSnapshot s,
                                                           boolean inContact, boolean energized) {
        return new PantographControllerSnapshot(s.previousHeight(), s.currentHeight(), s.targetHeight(),
                s.verticalVelocity(), s.contactHeight(), s.raisedCommand(),
                s.mechanicalState(), inContact, energized, s.unavailableTicks(),
                s.offlineChasing(), s.tickCounter());
    }

    private static PantographControllerSnapshot withHeights(PantographControllerSnapshot s,
                                                           double previousHeight, double currentHeight,
                                                           double targetHeight, double verticalVelocity,
                                                           @Nullable PantographMechanicalState mechanicalState,
                                                           long tickCounter) {
        return new PantographControllerSnapshot(previousHeight, currentHeight, targetHeight,
                verticalVelocity, s.contactHeight(), s.raisedCommand(),
                mechanicalState == null ? s.mechanicalState() : mechanicalState,
                s.inContact(), s.energized(), s.unavailableTicks(), s.offlineChasing(), tickCounter);
    }
}
