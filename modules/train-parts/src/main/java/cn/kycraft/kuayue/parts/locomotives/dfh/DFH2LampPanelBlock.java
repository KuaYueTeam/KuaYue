package cn.kycraft.kuayue.parts.locomotives.dfh;

import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelProxy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RuntimeController;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyControllerPort;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * DFH2/DFH3 end lamp panel. Contraption-bound instances key their travel direction by the stable
 * visual host identity so Create's client BE rebuilds (e.g. door interactions at rest) do not
 * reset headlights back to {@code initialLeading}.
 */
public final class DFH2LampPanelBlock extends TrainPanelProxyBlock {
    private static final int MAX_CACHED_DIRECTIONS = 1024;
    private static final Map<ResourceLocation, DFH2LampDirection> CONTRAPTION_DIRECTIONS =
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<ResourceLocation, DFH2LampDirection> eldest
                ) {
                    return size() > MAX_CACHED_DIRECTIONS;
                }
            };

    private final boolean initialLeading;

    public DFH2LampPanelBlock(Properties properties, MultiCellFootprint footprint, boolean initialLeading) {
        super(properties, footprint);
        this.initialLeading = initialLeading;
    }

    static DFH2LampDirection contraptionDirection(
            ResourceLocation visualIdentity,
            boolean initialLeading
    ) {
        synchronized (CONTRAPTION_DIRECTIONS) {
            return CONTRAPTION_DIRECTIONS.computeIfAbsent(
                    visualIdentity,
                    ignored -> new DFH2LampDirection(initialLeading)
            );
        }
    }

    static void clearContraptionDirections() {
        synchronized (CONTRAPTION_DIRECTIONS) {
            CONTRAPTION_DIRECTIONS.clear();
        }
    }

    @Override
    public ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void>
    createProxyComposition(TrainPanelProxyBlockEntity element) {
        var builder = ProxyModelProxy.builder(element);
        var model = builder.modelInstance();
        var localDirection = new DFH2LampDirection(initialLeading);
        builder.controller(new ProxyControllerPort<>() {
            @Override
            public void prepare(ProxyModelInput input) {
                var host = element.visualHostTransform();
                var direction = host == null
                        ? localDirection
                        : contraptionDirection(element.visualIdentity(), initialLeading);
                var facing = input.state().getValue(BlockStateProperties.HORIZONTAL_FACING);
                boolean leading = direction.sample(host == null ? null : host.transform(),
                        facing.getStepX(), facing.getStepZ());
                var instance = model.get();
                if (instance == null) return;

                var skeleton = instance.getSkeletonInstance();
                skeleton.setBoneVisible("forward_lenses", leading);
                skeleton.setBoneVisible("marker_lenses", !leading);
            }

            @Override
            public RuntimeController<Void> controller() {
                return RuntimeController.none();
            }

            @Override
            public Void output() {
                return null;
            }
        });
        return builder.build();
    }
}
