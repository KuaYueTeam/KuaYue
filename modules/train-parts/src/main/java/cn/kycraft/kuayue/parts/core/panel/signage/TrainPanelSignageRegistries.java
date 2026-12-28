package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.parts.KuaYueTrainPanelModule;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntityFactories;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityRendererReg;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import org.jetbrains.annotations.Nullable;

/** One block entity renderer handles both stationary and assembled panels. */
@Context
public class TrainPanelSignageRegistries {
    /** Persistent ID for ordinary panels and the load entry point for older proxy saves. */
    public static final BlockEntityReg<BlockEntity> EDITABLE_PANEL_BE =
            BlockEntityReg.of("editable_panel", TrainPanelSignageRegistries::createPanel)
                    .validBlocks((id, block) -> block instanceof TrainPanelBlock)
                    .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);

    /** Draws the signage layer on the owning entity in both world and contraption views. */
    public static final BlockEntityRendererReg<BlockEntity> EDITABLE_PANEL_RENDERER =
            new BlockEntityRendererReg<BlockEntity>(() -> TrainPanelSignageRenderer::new)
                    .withBlockEntity(EDITABLE_PANEL_BE::getEntry)
                    .withBlockEntities((id, type) -> TrainPanelProxyBlockEntityFactories.isPanelProxy(type))
                    .setParent(EDITABLE_PANEL_BE);

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    public void init() {
        modEventBus.addListener(TrainPanelSignageRegistries::onAddBlockEntityBlocks);
    }

    // Older saves can contain an editable_panel BE in place of the actual proxy.
    // Ask the block for its real host before Minecraft applies the saved document.
    private static @Nullable BlockEntity createPanel(BlockPos pos, BlockState state) {
        return state.getBlock() instanceof TrainPanelBlock panel ? panel.newBlockEntity(pos, state) : null;
    }

    private static void onAddBlockEntityBlocks(BlockEntityTypeAddBlocksEvent event) {
        Block[] panels = BuiltInRegistries.BLOCK.stream()
                .filter(block -> block instanceof TrainPanelBlock)
                .toArray(Block[]::new);
        if (panels.length > 0) {
            event.modify(EDITABLE_PANEL_BE.getEntry(), panels);
        }
    }
}
