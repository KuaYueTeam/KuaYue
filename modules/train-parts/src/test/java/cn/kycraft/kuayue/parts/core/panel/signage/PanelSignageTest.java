package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.kuayue.spi.signage.HostSnapshot;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PanelSignageTest {
    private static final RegistryAccess REGISTRIES = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

    @Test
    void interiorPanelsHaveOnlyFourDirectionsAndNoSignageEntity() {
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:smooth_quartz_panel_half"));
        assertTrue(block instanceof TrainPanelBlock);
        TrainPanelBlock panel = (TrainPanelBlock) block;
        assertEquals(4, panel.getStateDefinition().getPossibleStates().size());
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockState state = panel.defaultBlockState().setValue(TrainPanelBlock.FACING, facing);
            assertNull(panel.newBlockEntity(BlockPos.ZERO, state));
        }
    }

    @Test
    void panelDocumentsRoundTripOnTheOriginalHostWithoutChangingState() {
        int ordinary = 0;
        int proxies = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof TrainPanelBlock panel)) continue;
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
            if (id.getPath().startsWith("contraption_test_")) continue;
            assertNull(panel.getStateDefinition().getProperty("edit_type"), id::toString);
            BlockState state = panel.defaultBlockState();
            if (!TrainPanelSignageHost.supportsSignage(state)) continue;
            if (panel instanceof TrainPanelProxyBlock) proxies++;
            else ordinary++;
            for (ResourceLocation type : TrainPanelSignageHost.supportedTypesFor(state)) {
                verifyRoundTrip(panel, state, type);
            }
        }
        assertTrue(ordinary > 0 && proxies > 0, "Expected both host types in the built-in packs");
        System.out.printf("PANEL_SIGNAGE_HOSTS ordinary=%d proxies=%d%n", ordinary, proxies);
    }

    private static void verifyRoundTrip(TrainPanelBlock panel, BlockState state, ResourceLocation type) {
        CompoundTag oldState = NbtUtils.writeBlockState(state);
        oldState.getCompound("Properties").putString("edit_type", "num");
        assertSame(state, NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), oldState));
        BlockEntity entity = panel.newBlockEntity(BlockPos.ZERO, state);
        assertNotNull(entity, state::toString);
        if (panel instanceof TrainPanelProxyBlock) assertTrue(entity instanceof TrainPanelProxyBlockEntity, state::toString);
        else assertTrue(entity instanceof TrainPanelSignageBlockEntity, state::toString);

        PanelSignage signage = ((PanelSignage.Holder) entity).signage();
        assertEquals(new HostSnapshot(null, 0), signage.snapshot());
        CompoundTag data = new CompoundTag();
        data.putString("content", "Z36");
        SignageDocument document = new SignageDocument(type, data);
        signage.setDocument(document);
        assertSame(state, entity.getBlockState());
        assertEquals(new HostSnapshot(document, 1), signage.snapshot());
        CompoundTag saved = entity.saveWithFullMetadata(REGISTRIES);
        assertFalse(saved.contains("edit_type"));
        assertFalse(NbtUtils.writeBlockState(state).getCompound("Properties").contains("edit_type"));
        assertEquals(type.toString(), saved.getString("signage_type"));
        assertEquals(data, saved.getCompound("data"));

        // Previous versions replaced proxies when editing. Loading that ID must restore the proper model.
        saved.putString("id", "kuayue:editable_panel");
        saved.putString("edit_type", "none");
        BlockEntity restored = BlockEntity.loadStatic(BlockPos.ZERO, state, saved, REGISTRIES);
        assertNotNull(restored, state::toString);
        assertSame(entity.getType(), restored.getType());
        PanelSignage restoredSignage = ((PanelSignage.Holder) restored).signage();
        assertEquals(signage.snapshot(), restoredSignage.snapshot());
        assertFalse(restored.saveWithFullMetadata(REGISTRIES).contains("edit_type"));

        BlockEntity client = panel.newBlockEntity(BlockPos.ZERO, state);
        assertNotNull(client);
        client.handleUpdateTag(restored.getUpdateTag(REGISTRIES), REGISTRIES);
        PanelSignage received = ((PanelSignage.Holder) client).signage();
        assertEquals(signage.snapshot(), received.snapshot());
        restoredSignage.setDocument(null);
        client.handleUpdateTag(restored.getUpdateTag(REGISTRIES), REGISTRIES);
        assertEquals(new HostSnapshot(null, 2), received.snapshot());
    }
}
