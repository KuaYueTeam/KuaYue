package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorType;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

public class CarriageAdditionalData {

    // Assembly and network snapshots start detached. Live records reference the CDS port set.
    public cn.kycraft.kuayue.coupling.attachment.CarriagePorts ports =
            new cn.kycraft.kuayue.coupling.attachment.CarriagePorts();
    public int bogeyCount;
    public int blockCount;
    public BlockPos secondBogeyPos;
    public BlockPos leadingExtremityPos = BlockPos.ZERO;
    public BlockPos trailingExtremityPos = BlockPos.ZERO;
    public boolean extremitiesInitialized = false;
    public float heightOffset = 0.0f;
    public boolean shouldRemap = false;
    public boolean controlsKnown = false;
    public boolean hasForwardControls = false;
    public boolean hasBackwardControls = false;
    public @NotNull Pair<@Nullable Conductable, @Nullable Conductable> conductors;
    public boolean valid = true;

    public static CarriageAdditionalData invalid() {
        CarriageAdditionalData data = new CarriageAdditionalData(0, 0, BlockPos.ZERO);
        data.valid = false;
        return data;
    }

    public CarriageAdditionalData(int blockCount, int bogeyCount, BlockPos secondBogeyPos) {
        this(blockCount, bogeyCount, secondBogeyPos, Pair.of(null, null));
    }

    public CarriageAdditionalData(
            int blockCount,
            int bogeyCount,
            BlockPos secondBogeyPos,
            @NotNull Pair<@Nullable Conductable, @Nullable Conductable> conductors
    ) {
        this.blockCount = blockCount;
        this.bogeyCount = bogeyCount;
        this.secondBogeyPos = secondBogeyPos != null ? secondBogeyPos : BlockPos.ZERO;
        this.conductors = Objects.requireNonNull(conductors, "conductors");
    }

    public CarriageAdditionalData(CompoundTag nbt) {
        this(nbt, Create.RAILWAYS);
    }

    public CarriageAdditionalData(CompoundTag nbt, @Nullable GlobalRailwayManager railway) {
        this.blockCount = nbt.getInt("blockCount");
        this.bogeyCount = nbt.getInt("bogeyCount");
        this.secondBogeyPos = new BlockPos(
                nbt.getInt("secondBogeyPosX"),
                nbt.getInt("secondBogeyPosY"),
                nbt.getInt("secondBogeyPosZ")
        );
        if (nbt.contains("leadExtX") && nbt.getBoolean("extInit")) {
            this.leadingExtremityPos = new BlockPos(
                    nbt.getInt("leadExtX"), nbt.getInt("leadExtY"), nbt.getInt("leadExtZ")
            );
            this.trailingExtremityPos = new BlockPos(
                    nbt.getInt("trailExtX"), nbt.getInt("trailExtY"), nbt.getInt("trailExtZ")
            );
            this.extremitiesInitialized = true;
        }
        Conductable first = readConductor(nbt, "conductor1", railway);
        Conductable second = readConductor(nbt, "conductor2", railway);
        this.conductors = Pair.of(first, second);
        ports.read(nbt);
        this.heightOffset = nbt.getFloat("heightOffset");
        this.shouldRemap = nbt.getBoolean("shouldRemap");
        this.controlsKnown = nbt.getBoolean("controlsKnown");
        this.hasForwardControls = this.controlsKnown && nbt.getBoolean("hasForwardControls");
        this.hasBackwardControls = this.controlsKnown && nbt.getBoolean("hasBackwardControls");
    }

    private static @Nullable Conductable readConductor(
            CompoundTag parent,
            String key,
            @Nullable GlobalRailwayManager railway
    ) {
        if (!parent.contains(key)) {
            return null;
        }
        CompoundTag conductorTag = parent.getCompound(key);
        if (!conductorTag.contains("self") || !conductorTag.getCompound("self").hasUUID("trainId")) {
            return null;
        }
        ResourceLocation typeId = ResourceLocation.tryParse(conductorTag.getString("type"));
        if (typeId == null) {
            return null;
        }
        ConductorType type = ConductorType.get(typeId);
        return type != null ? type.build(railway, conductorTag) : null;
    }

    public @Nullable Conductable getFirstConductor() {
        return conductors.getFirst();
    }

    public @Nullable Conductable getSecondConductor() {
        return conductors.getSecond();
    }

    public boolean hasFirstConductor() {
        return conductors.getFirst() != null;
    }

    public boolean hasSecondConductor() {
        return conductors.getSecond() != null;
    }

    public void recordControls(boolean forward, boolean backward) {
        this.controlsKnown = true;
        this.hasForwardControls = forward;
        this.hasBackwardControls = backward;
    }

    public void reverse() {
        reverse(null);
    }

    public void reverse(@Nullable StructureTransform transform) {
        Conductable first = conductors.getFirst();
        Conductable second = conductors.getSecond();
        if (first != null) {
            first.setLeading(!first.isLeading());
            if (transform != null && first.isLocalPosInitialized()) {
                first.setLocalPos(transform.apply(first.getLocalPos()));
            }
        }
        if (second != null) {
            second.setLeading(!second.isLeading());
            if (transform != null && second.isLocalPosInitialized()) {
                second.setLocalPos(transform.apply(second.getLocalPos()));
            }
        }
        ports.reverse(pos -> transform == null ? pos : transform.apply(pos));
        this.conductors = Pair.of(second, first);
        if (controlsKnown) {
            boolean oldForward = this.hasForwardControls;
            this.hasForwardControls = this.hasBackwardControls;
            this.hasBackwardControls = oldForward;
        }
        BlockPos oldLead = this.leadingExtremityPos;
        BlockPos oldTrail = this.trailingExtremityPos;
        if (transform != null && extremitiesInitialized) {
            this.leadingExtremityPos = transform.apply(oldTrail);
            this.trailingExtremityPos = transform.apply(oldLead);
        } else {
            this.leadingExtremityPos = oldTrail;
            this.trailingExtremityPos = oldLead;
        }
    }

    public void write(CompoundTag nbt) {
        ports.write(nbt);
        nbt.putInt("blockCount", blockCount);
        nbt.putInt("bogeyCount", bogeyCount);
        nbt.putInt("secondBogeyPosX", secondBogeyPos.getX());
        nbt.putInt("secondBogeyPosY", secondBogeyPos.getY());
        nbt.putInt("secondBogeyPosZ", secondBogeyPos.getZ());
        nbt.putInt("leadExtX", leadingExtremityPos.getX());
        nbt.putInt("leadExtY", leadingExtremityPos.getY());
        nbt.putInt("leadExtZ", leadingExtremityPos.getZ());
        nbt.putInt("trailExtX", trailingExtremityPos.getX());
        nbt.putInt("trailExtY", trailingExtremityPos.getY());
        nbt.putInt("trailExtZ", trailingExtremityPos.getZ());
        nbt.putBoolean("extInit", extremitiesInitialized);
        nbt.putFloat("heightOffset", heightOffset);
        if (conductors.getFirst() != null) {
            CompoundTag conductorTag = new CompoundTag();
            conductorTag.putString("type", conductors.getFirst().type().id().toString());
            conductors.getFirst().write(conductorTag);
            nbt.put("conductor1", conductorTag);
        }
        if (conductors.getSecond() != null) {
            CompoundTag conductorTag = new CompoundTag();
            conductorTag.putString("type", conductors.getSecond().type().id().toString());
            conductors.getSecond().write(conductorTag);
            nbt.put("conductor2", conductorTag);
        }
        nbt.putBoolean("shouldRemap", shouldRemap);
        if (controlsKnown) {
            nbt.putBoolean("controlsKnown", true);
            nbt.putBoolean("hasForwardControls", hasForwardControls);
            nbt.putBoolean("hasBackwardControls", hasBackwardControls);
        }
    }
}
