package cn.kycraft.kuayue.content.tech_tree.block;

import cn.kycraft.kuayue.content.tech_tree.ClientTreeState;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeTableSurface;

import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.lighting.LightColor;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * State of one blueprint table.
 *
 * <p>The board itself is a pure client view built from {@link ClientTreeState}; the block entity only
 * remembers which group is displayed and how the board is laid out on the table top.</p>
 */
public class BlueprintTableBlockEntity extends BlockEntity {

    private String selectedGroup = "";

    private enum LampState { OFF, IGNITING, ON, COOLING }
    /** Delay in ticks (~2s) before the desk lamp turns off after leaving the UI. */
    private static final int LAMP_OFF_DELAY_TICKS = 40;
    private static final LightColor LAMP_COLOR = new LightColor(1.0f, 0.86f, 0.62f);
    private static final float LAMP_RANGE = 2.8f;
    private static final float LAMP_INTENSITY = 2.2f;
    private LampState lampState = LampState.OFF;
    private int lampTicks;
    private EffectHandle<WorldLight> lampLight;

    public BlueprintTableBlockEntity(BlockPos pos, BlockState state) {
        super(BlueprintTableRegistry.BLOCK_ENTITY.getEntry(), pos, state);
    }

    /**
     * Starts the double-flicker ignition sequence when the lamp is currently off.
     *
     * @return {@code true} if the lamp started flickering from off, {@code false} if already lit
     */
    public boolean onUiOpened() {
        boolean alreadyLit = lampState != LampState.OFF
                || (getBlockState().hasProperty(BlueprintTableBlock.LIT)
                && getBlockState().getValue(BlueprintTableBlock.LIT));
        if (alreadyLit) {
            lampState = LampState.ON;
            lampTicks = 0;
            applyLampLit(true);
            return false;
        }
        lampState = LampState.IGNITING;
        lampTicks = 0;
        return true;
    }

    /** Keeps the lamp lit briefly after leaving the UI, then turns it off. */
    public void onUiClosed() {
        if (lampState == LampState.OFF) return;
        lampState = LampState.COOLING;
        lampTicks = 0;
        applyLampLit(true);
    }

    /** Advances the client-side desk lamp flicker & delayed shutoff state machine. */
    public void tickLamp() {
        if (level == null || !level.isClientSide) return;
        switch (lampState) {
            case OFF -> { }
            case ON -> applyLampLit(true);
            case IGNITING -> {
                lampTicks++;
                // Start at tick 2 (after server's right-click block sync):
                // Flash 1: ticks 2..4 ON, 5..8 OFF; Flash 2: ticks 9..11 ON, 12..14 OFF; 15+ steady ON.
                boolean lit = (lampTicks >= 2 && lampTicks <= 4)
                        || (lampTicks >= 9 && lampTicks <= 11)
                        || lampTicks >= 15;
                applyLampLit(lit);
                if (lampTicks >= 15) {
                    lampState = LampState.ON;
                }
            }
            case COOLING -> {
                lampTicks++;
                if (lampTicks >= LAMP_OFF_DELAY_TICKS) {
                    lampState = LampState.OFF;
                    applyLampLit(false);
                }
            }
        }
    }

    private void applyLampLit(boolean lit) {
        if (level == null || !level.isClientSide) return;
        if (WorldLights.ready()) {
            updateDynamicLight(lit);
            return;
        }
        BlockState state = getBlockState();
        if (!state.hasProperty(BlueprintTableBlock.LIT)) return;
        if (state.getValue(BlueprintTableBlock.LIT) == lit) return;
        level.setBlock(worldPosition, state.setValue(BlueprintTableBlock.LIT, lit),
                net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                        | net.minecraft.world.level.block.Block.UPDATE_IMMEDIATE);
    }

    private void updateDynamicLight(boolean lit) {
        if (!(level instanceof ClientLevel clientLevel) || !WorldLights.ready()) return;
        if (!lit && lampState == LampState.OFF) {
            releaseDynamicLight();
            return;
        }
        LightSource source = LightSource.point(
                        worldPosition.getX() + 0.5,
                        worldPosition.getY() + 1.55,
                        worldPosition.getZ() + 0.5)
                .range(LAMP_RANGE)
                .color(LAMP_COLOR)
                .intensity(lit ? LAMP_INTENSITY : 0f)
                .build();
        if (lampLight == null || !lampLight.isActive()) {
            if (lit) {
                lampLight = WorldLights.spawn(clientLevel, source);
            }
        } else {
            lampLight.effect().source(source);
        }
    }

    private void releaseDynamicLight() {
        if (lampLight != null) {
            lampLight.remove();
            lampLight = null;
        }
    }

    @Override
    public void setRemoved() {
        releaseDynamicLight();
        super.setRemoved();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide) {
            TechTreeTableSurface.announce(worldPosition);
        }
    }

    public String selectedGroup() {
        return selectedGroup;
    }

    public void setSelectedGroup(String group) {
        if (selectedGroup.equals(group)) return;
        selectedGroup = group;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    /**
     * Board rotation, derived from the block state.
     *
     * <p>The facing is authoritative and already present on both sides; a stored float had to be written
     * from {@code setPlacedBy} and synced through {@code getUpdateTag()}, and any gap in either path left the
     * client reading 0 — which is exactly what the board showed for every facing.</p>
     */
    public float yaw() {
        BlockState state = getBlockState();
        if (state.hasProperty(BlueprintTableBlock.FACING)) {
            return BlueprintTableBlock.yawOf(state.getValue(BlueprintTableBlock.FACING));
        }
        return 0f;
    }

    /**
     * Kept for source compatibility; the rotation now comes from the block state.
     *
     * @deprecated the facing is the single source of truth
     */
    @Deprecated
    public void setYaw(float yaw) {
        // no-op: see yaw()
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("selected_group", selectedGroup);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        selectedGroup = tag.getString("selected_group");
        // "yaw" is deliberately not read back: rotation follows the block state now. Old tables keep the
        // stale float in their NBT, which simply goes unused.
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }
}
