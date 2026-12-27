package cn.kycraft.kuayue.parts.core.panel.proxy;

import cn.kycraft.lattice.rendering.models.mc.proxies.BlockEntityProxyDefinitions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class TrainPanelClipHostTest {
    @TestFactory
    List<DynamicTest> presetDoorsAndEndFacesCreateTheirAnimationHosts() {
        List<DynamicTest> tests = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof TrainPanelClipHost host)) continue;
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
            tests.add(dynamicTest(id.toString(), () -> checkHost(host, block.defaultBlockState())));
        }
        assertFalse(tests.isEmpty());
        return tests;
    }

    private static void checkHost(TrainPanelClipHost host, BlockState state) {
        BlockEntity entity = host.newBlockEntity(BlockPos.ZERO, state);
        assertNotNull(entity, "A clip host needs a block entity even without signage");
        assertTrue(entity instanceof TrainPanelProxyBlockEntity);
        assertTrue(entity.getType().isValid(state));
        assertTrue(BlockEntityProxyDefinitions.definition(entity.getType()).isPresent());
        assertNotNull(state.getTicker(null, entity.getType()));

        if (!(host instanceof TrainPanelClipDoorBlock)) return;
        TrainPanelProxyBlockEntity proxy = (TrainPanelProxyBlockEntity) entity;
        for (DoorHingeSide hinge : DoorHingeSide.values()) {
            BlockState closed = state.setValue(BlockStateProperties.DOOR_HINGE, hinge);
            BlockState open = closed.setValue(BlockStateProperties.OPEN, true);
            assertEquals(hinge.getSerializedName(), proxy.resolveGroup(closed).id());
            assertSame(proxy.resolveGroup(closed), proxy.resolveGroup(open));
        }
    }
}
