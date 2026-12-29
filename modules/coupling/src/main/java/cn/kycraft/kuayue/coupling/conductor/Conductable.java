package cn.kycraft.kuayue.coupling.conductor;

import com.simibubi.create.content.trains.GlobalRailwayManager;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec2;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

public abstract class Conductable {

    private final ConductorType type;
    private UUID train;
    private int carriage;
    private boolean leading;
    private @Nullable Conductable connected;
    private float offset = 0.0f;
    private BlockPos localPos = BlockPos.ZERO;
    private boolean localPosInitialized = false;
    private Vec2 distanceToAnchor = Vec2.ZERO;
    private int priority = 0;

    protected Conductable(ConductorType type, @NotNull Train train, Carriage carriage, boolean leading) {
        this.type = Objects.requireNonNull(type, "type");
        this.train = Objects.requireNonNull(train, "train").id;
        this.carriage = train.carriages.indexOf(carriage);
        this.leading = leading;
    }

    protected Conductable(ConductorType type, @Nullable GlobalRailwayManager manager, CompoundTag nbt) {
        this.type = Objects.requireNonNull(type, "type");
        ConductorLocation selfLoc = new ConductorLocation(nbt.getCompound("self"));
        this.train = selfLoc.getTrainId();
        this.carriage = selfLoc.getCarriageIndex();
        this.leading = selfLoc.isLeading();
        this.offset = nbt.getFloat("offset");
        if (nbt.contains("localPosX") && nbt.getBoolean("localPosInit")) {
            this.localPos = new BlockPos(
                    nbt.getInt("localPosX"),
                    nbt.getInt("localPosY"),
                    nbt.getInt("localPosZ")
            );
            this.localPosInitialized = true;
        }
        if (nbt.contains("distanceToAnchor")) {
            CompoundTag distanceTag = nbt.getCompound("distanceToAnchor");
            this.distanceToAnchor = new Vec2(
                    distanceTag.getFloat("x"),
                    distanceTag.getFloat("y")
            );
        }
        this.priority = nbt.getInt("priority");
    }

    public boolean free() {
        return connected() == null;
    }

    public abstract boolean valid();

    public boolean canBeConnected() {
        return valid() && free();
    }

    public abstract boolean canConnectTo(
            Level level,
            Train otherTrain,
            Carriage otherCarriage,
            Conductable other
    );

    /**
     * Unused legacy hook; consist merging and mechanical linking are performed directly by
     * {@link TrainConsistOperations} and {@link cn.kycraft.kuayue.coupling.event.CouplingServerEvents}.
     * Override {@link #canConnectTo(Level, Train, Carriage, Conductable)} to control compatibility.
     *
     * @deprecated Not invoked by the coupling pipeline; kept only for source/binary compatibility.
     */
    @Deprecated(forRemoval = true)
    public boolean connect(
            Level level,
            Train otherTrain,
            Carriage otherCarriage,
            Conductable other
    ) {
        return false;
    }

    public ConductorType type() {
        return type;
    }

    public UUID train() {
        return train;
    }

    public void setTrain(@NotNull UUID train) {
        this.train = Objects.requireNonNull(train, "train");
    }

    public int carriage() {
        return carriage;
    }

    public void setCarriage(int carriage) {
        this.carriage = carriage;
    }

    public boolean isLeading() {
        return leading;
    }

    public void setLeading(boolean leading) {
        this.leading = leading;
    }

    public @Nullable Conductable connected() {
        return connected;
    }

    public void setConnected(@Nullable Conductable connected) {
        this.connected = connected;
    }

    public float getOffset() {
        return offset;
    }

    public void setOffset(float offset) {
        this.offset = offset;
    }

    public BlockPos getLocalPos() {
        return localPos;
    }

    public boolean isLocalPosInitialized() {
        return localPosInitialized;
    }

    public void setLocalPos(BlockPos localPos) {
        this.localPos = localPos != null ? localPos : BlockPos.ZERO;
        this.localPosInitialized = true;
    }

    public Vec2 getDistanceToAnchor() {
        return distanceToAnchor;
    }

    public void setDistanceToAnchor(Vec2 distanceToAnchor) {
        this.distanceToAnchor = distanceToAnchor != null ? distanceToAnchor : Vec2.ZERO;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public ConductorLocation getLoc() {
        return new ConductorLocation(train, carriage, leading);
    }

    public void write(CompoundTag nbt) {
        nbt.put("self", getLoc().toTag());
        nbt.putFloat("offset", offset);
        nbt.putInt("localPosX", localPos.getX());
        nbt.putInt("localPosY", localPos.getY());
        nbt.putInt("localPosZ", localPos.getZ());
        nbt.putBoolean("localPosInit", localPosInitialized);
        CompoundTag distanceTag = new CompoundTag();
        distanceTag.putFloat("x", distanceToAnchor.x);
        distanceTag.putFloat("y", distanceToAnchor.y);
        nbt.put("distanceToAnchor", distanceTag);
        nbt.putInt("priority", priority);
        if (connected != null) {
            nbt.put("connected", connected.getLoc().toTag());
        }
    }

    public void read(Function<ConductorLocation, @Nullable Conductable> resolver, CompoundTag nbt) {
        if (nbt.contains("connected")) {
            CompoundTag connectedTag = nbt.getCompound("connected");
            if (connectedTag.hasUUID("trainId")) {
                ConductorLocation loc = new ConductorLocation(connectedTag);
                this.connected = resolver.apply(loc);
            } else {
                this.connected = null;
            }
        }
    }
}
