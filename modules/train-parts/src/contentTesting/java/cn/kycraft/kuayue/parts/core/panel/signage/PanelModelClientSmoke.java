package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Opt-in check of the real model index and panel renderers before and after a resource reload. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class PanelModelClientSmoke {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean ENABLED = "1".equals(System.getenv("KUAYUE_SIGNAGE_TESTS"));
    private static final long START = System.nanoTime();
    private static CompletableFuture<Void> reload;
    private static boolean finished;

    private PanelModelClientSmoke() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        Minecraft minecraft = Minecraft.getInstance();
        try {
            if (System.nanoTime() - START > 180_000_000_000L) {
                throw new IllegalStateException("Timed out loading panel models");
            }
            if (!minecraft.isGameLoadFinished() || minecraft.getOverlay() != null) return;
            if (reload == null) {
                verify(minecraft);
                reload = minecraft.reloadResourcePacks();
                return;
            }
            if (!reload.isDone()) return;
            reload.join();
            verify(minecraft);
            LOGGER.info("PANEL_MODEL_CLIENT_PASS");
            finished = true;
            minecraft.stop();
        } catch (Throwable failure) {
            finished = true;
            LOGGER.error("PANEL_MODEL_CLIENT_FAIL", failure);
            minecraft.stop();
        }
    }

    private static void verify(Minecraft minecraft) {
        if (ModList.get().isLoaded("continuity")) {
            String pack = "mod/continuity:resourcepacks/default";
            if (!minecraft.getResourcePackRepository().getSelectedIds().contains(pack)) {
                throw new IllegalStateException("Enable the NeoContinuity default CTM pack");
            }
            LOGGER.info("NeoContinuity enabled, glass model {}",
                    minecraft.getBlockRenderer().getBlockModel(Blocks.GLASS.defaultBlockState()).getClass().getName());
        }
        ModelManager models = minecraft.getModelManager();
        Set<ModelResourceLocation> ids = new HashSet<>();
        int panels = 0;
        int ordinary = 0;
        int proxies = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof TrainPanelBlock panel)) continue;
            panels++;
            for (BlockState state : panel.getStateDefinition().getPossibleStates()) {
                ModelResourceLocation id = BlockModelShaper.stateToModelLocation(state);
                if (!ids.add(id)) throw new IllegalStateException("Duplicate model " + id + " for " + state);
                if (models.getModel(id) == models.getMissingModel()) throw new IllegalStateException("Missing model " + id);
            }
            BlockState state = panel.defaultBlockState();
            if (!TrainPanelSignageHost.supportsSignage(state)) continue;
            BlockEntity host = panel.newBlockEntity(BlockPos.ZERO, state);
            if (!(host instanceof PanelSignage.Holder)
                    || !(minecraft.getBlockEntityRenderDispatcher().getRenderer(host) instanceof TrainPanelSignageRenderer)) {
                throw new IllegalStateException("Missing signage renderer for " + state);
            }
            if (host instanceof TrainPanelProxyBlockEntity) proxies++;
            else ordinary++;
        }
        Block quartz = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:smooth_quartz_panel_half"));
        if (!(quartz instanceof TrainPanelBlock) || quartz.getStateDefinition().getPossibleStates().size() != 4
                || ordinary == 0 || proxies == 0) {
            throw new IllegalStateException("Expected the quartz panel and both signage hosts");
        }
        verifyLayer(minecraft, "kuayue:panel_top_25k", RenderType.cutoutMipped());
        verifyLayer(minecraft, "kuayue:panel_top_xl25t", RenderType.translucent());
        LOGGER.info("PANEL_MODELS panels={} ids={} ordinary={} proxies={}", panels, ids.size(), ordinary, proxies);
    }

    private static void verifyLayer(Minecraft minecraft, String id, RenderType expected) {
        BlockState state = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState();
        if (!minecraft.getBlockRenderer().getBlockModel(state)
                .getRenderTypes(state, RandomSource.create(0), ModelData.EMPTY).contains(expected)) {
            throw new IllegalStateException("Incorrect model render layer for " + id);
        }
    }
}
