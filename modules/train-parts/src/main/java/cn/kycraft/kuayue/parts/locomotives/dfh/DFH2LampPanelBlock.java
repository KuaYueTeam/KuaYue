package cn.kycraft.kuayue.parts.locomotives.dfh;

import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.dynamic.ModelLightRuntime;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelProxy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RuntimeController;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyControllerPort;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** DFH2 end panel. Each mounted model owns its direction and its light handles. */
public final class DFH2LampPanelBlock extends TrainPanelProxyBlock {
    private final boolean initialLeading;

    public DFH2LampPanelBlock(Properties properties, MultiCellFootprint footprint, boolean initialLeading) {
        super(properties, footprint);
        this.initialLeading = initialLeading;
    }

    @Override
    public ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void>
    createProxyComposition(TrainPanelProxyBlockEntity element) {
        var builder = ProxyModelProxy.builder(element);
        var model = builder.modelInstance();
        var direction = new DFH2LampDirection(initialLeading);
        builder.controller(new ProxyControllerPort<>() {
            @Override
            public void prepare(ProxyModelInput input) {
                var host = element.visualHostTransform();
                var facing = input.state().getValue(BlockStateProperties.HORIZONTAL_FACING);
                boolean leading = direction.sample(host == null ? null : host.transform(),
                        facing.getStepX(), facing.getStepZ());
                var instance = model.get();
                if (instance == null) return;

                var skeleton = instance.getSkeletonInstance();
                skeleton.setBoneVisible("forward_lenses", leading);
                skeleton.setBoneVisible("marker_lenses", !leading);
                // The rear marker has no world light. Release all three beams and their local glows together.
                if (leading) ModelLightRuntime.register(instance);
                else ModelLightRuntime.unregister(instance);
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
