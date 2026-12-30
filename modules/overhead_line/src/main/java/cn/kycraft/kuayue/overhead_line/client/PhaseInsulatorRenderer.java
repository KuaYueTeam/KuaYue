package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.wire.ContactLines;
import cn.kycraft.kuayue.overhead_line.wire.PhaseInsulator;
import cn.kycraft.lattice.content.line.LineView;
import cn.kycraft.lattice.content.line.client.DefaultLabelRenderer;
import cn.kycraft.lattice.content.line.client.DefaultLineRenderer;
import cn.kycraft.lattice.content.line.client.LineRenderers;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.List;

/** Builds the insulating runner and its tension hardware in the existing line instance cache. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class PhaseInsulatorRenderer extends DefaultLineRenderer {
    private static final int CERAMIC = 0xe6e3ce;
    private static final int STEEL = 0x798992;
    private static final int BRONZE = 0xc48348;

    private PhaseInsulatorRenderer() {
        super(CERAMIC);
    }

    /** Leaves cable rendering to the overhead suspension, drawing just the fitted hardware. */
    @SubscribeEvent
    public static void register(FMLClientSetupEvent event) {
        event.enqueueWork(() -> LineRenderers.register(ContactLines.CARRIER,
                new PhaseInsulatorRenderer(), new DefaultLabelRenderer()));
    }

    @Override
    protected void build(LineView line, Mesh mesh) {
        for (var mark : line.marks()) {
            if (mark.kind() != LineView.Kind.INLINE || mark.fitting().filter(PhaseInsulator.TYPE::equals).isEmpty())
                continue;
            Vec3 axis = mark.direction();
            Vec3 side = axis.cross(new Vec3(0, 1, 0)).normalize();
            Vec3 up = side.cross(axis);
            double end = PhaseInsulator.LENGTH / 2;
            // The carbon strip passes under the runner and both clamps without a step.
            Vec3 contact = mark.point().subtract(up.scale(line.radius()));
            double runnerRadius = Math.max(.035, line.radius() + .005);
            double clampRadius = Math.max(.056, runnerRadius + .01);
            Vec3 runner = contact.add(up.scale(runnerRadius));
            Vec3 collar = contact.add(up.scale(clampRadius));
            Vec3 top = runner.add(up.scale(.18));
            mesh.tube(List.of(runner.subtract(axis.scale(end)), runner.add(axis.scale(end))), runnerRadius, CERAMIC);
            mesh.tube(List.of(top.subtract(axis.scale(.62)), top.add(axis.scale(.62))), .032, 0x557470);
            for (int i = -5; i <= 5; i++) {
                Vec3 centre = top.add(axis.scale(.09 * i));
                mesh.tube(List.of(centre.subtract(axis.scale(.013)), centre.add(axis.scale(.013))), .075, 0x83a39d);
            }
            for (int sign : new int[]{-1, 1}) {
                Vec3 out = axis.scale(sign);
                var clamp = collar.add(out.scale(end - .12));
                mesh.tube(List.of(collar.add(out.scale(end - .2)), collar.add(out.scale(end))), clampRadius, BRONZE);
                mesh.tube(List.of(clamp, top.add(out.scale(.62)), top.add(out.scale(.51))), .038, STEEL);
                for (int edge : new int[]{-1, 1}) {
                    Vec3 offset = side.scale(.078 * edge);
                    var tip = runner.add(out.scale(.28)).add(offset);
                    mesh.tube(List.of(clamp, clamp.add(offset), tip, tip.add(up.scale(.09)).subtract(out.scale(.08))),
                            .016, BRONZE);
                }
            }
        }
    }
}
